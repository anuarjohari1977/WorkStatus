package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kesan emel SCAM / phishing / mencurigakan dan PADAM KEKAL dari pelayan emel (tanpa bertanya).
 *
 * 1) Skor heuristik: pengesahan SPF/DKIM/DMARC gagal, Reply-To lain domain, nama syarikat tidak padan domain,
 *    pautan menipu (teks pautan lain domain dari alamat sebenar, alamat IP, pemendek URL), butang "PDF" palsu
 *    tanpa lampiran sebenar, kata kunci phishing (bayaran, pengesahan akaun, kata laluan, penerima wang),
 *    sapaan umum ("Hello ,"), tiada tarikh, pengirim tidak dikenali.
 * 2) Calon (skor >= 6) disahkan oleh Claude. Padam jika Claude kata scam/mencurigakan dengan keyakinan >= 0.8.
 *    Tanpa kunci Claude: padam hanya jika skor >= 10.
 * Perlindungan (TIDAK dipadam): domain sendiri (kecuali DMARC gagal), domain yang pernah anda emel / balas,
 * domain kumpulan wajib (Bank, HP, Canon, KPM, JPS), emel yang anda pindah kumpulan secara manual atau balas.
 * Setiap emel yang dipadam direkod (pengirim, subjek, sebab) dalam Tetapan.
 */
public final class ScamGuard {
    private ScamGuard() {}

    private static final Pattern A_TAG = Pattern.compile("(?is)<a\\s[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>");
    private static final Pattern HOST = Pattern.compile("(?i)^[a-z][a-z0-9+.-]*://([^/:?#]+)");
    private static final Pattern DOMAINISH = Pattern.compile("(?i)\\b((?:[a-z0-9-]+\\.)+[a-z]{2,})\\b");
    private static final String[] KEYWORDS = {
            "payment confirmation", "payment details", "beneficiary", "wire transfer", "remittance", "transfer is completed",
            "verify your account", "verify your email", "confirm your identity", "account suspended", "account will be",
            "unusual sign-in", "unusual activity", "password expire", "password will expire", "reset your password",
            "mailbox is full", "mailbox quota", "storage is full", "secure review", "secure message", "document review required",
            "shared a document", "shared a file", "view document", "review document", "docusign", "e-signature",
            "invoice attached", "outstanding invoice", "overdue invoice", "voicemail", "missed call", "delivery failed",
            "parcel", "customs fee", "you have won", "lottery", "inheritance", "crypto", "bitcoin", "gift card",
            "action required", "urgent", "immediately", "final notice", "within 24 hours",
            "pengesahan akaun", "kata laluan anda", "akaun anda akan", "sila sahkan", "bayaran tertunggak", "hadiah", "tahniah anda"};
    private static final String[] SHORTENERS = {"bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "cutt.ly", "rb.gy", "rebrand.ly", "shorturl.at", "s.id"};
    private static final Set<String> COMMON_WORDS = new HashSet<>(java.util.Arrays.asList(
            "corp", "corporation", "inc", "ltd", "sdn", "bhd", "berhad", "group", "the", "team", "support", "service", "services",
            "admin", "no", "reply", "noreply", "notification", "notifications", "customer", "care", "dept", "department", "and", "of"));

    static String domainOf(String email) {
        String e = String.valueOf(email).toLowerCase(Locale.ROOT).trim();
        int at = e.lastIndexOf('@');
        return at < 0 ? "" : e.substring(at + 1).replaceAll("[>\\s]", "");
    }

    /** Domain asas (cth. mail.crowley.com -> crowley.com, x.com.my -> x.com.my). */
    static String base(String d) {
        String[] p = d.split("\\.");
        if (p.length <= 2) return d;
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        if (last2.matches("(com|net|org|gov|edu|co|ac|mil)\\.[a-z]{2}")) return p[p.length - 3] + "." + last2;
        return last2;
    }

    /** Domain yang dikenali / dilindungi. */
    static Set<String> knownDomains(Context c) {
        Set<String> k = new HashSet<>();
        String own = domainOf(Prefs.get(c, "imap_user", ""));
        if (!own.isEmpty()) k.add(base(own));
        // penerima emel yang anda hantar dari app
        JSONArray sent = Prefs.arr(c, "mail_sent_all").length() > 0 ? Prefs.arr(c, "mail_sent_all") : Prefs.arr(c, "mail_sent");
        for (int i = 0; i < sent.length(); i++) {
            JSONObject s = sent.optJSONObject(i);
            if (s == null) continue;
            Matcher m = Pattern.compile("[A-Za-z0-9._%+'-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})").matcher(s.optString("to") + " " + s.optString("cc"));
            while (m.find()) k.add(base(m.group(1).toLowerCase(Locale.ROOT)));
        }
        // domain dalam peraturan kumpulan (Bank, HP, Canon, KPM, JPS …)
        JSONArray g = MailStore.groups(c);
        for (int i = 0; i < g.length(); i++) {
            JSONObject x = g.optJSONObject(i);
            if (x == null) continue;
            for (String r : x.optString("rules").split("[,;\\n]+")) {
                String t = r.trim().toLowerCase(Locale.ROOT).replace("!", "");
                if (t.startsWith("@") && t.length() > 3) k.add(base(t.substring(1)));
            }
        }
        // senarai putih tambahan dari Tetapan
        for (String w : Prefs.get(c, "scam_whitelist", "").split("[,;\\s]+")) {
            String t = w.trim().toLowerCase(Locale.ROOT).replace("@", "");
            if (t.contains(".")) k.add(base(t));
        }
        return k;
    }

    static final class Verdict {
        int score;
        final List<String> why = new ArrayList<>();
        void add(int s, String w) { score += s; why.add(w); }
    }

    static Verdict score(JSONObject e, String html, Set<String> known, Map<String, Integer> domainReplies) {
        Verdict v = new Verdict();
        String from = e.optString("fromEmail"), dom = domainOf(from), bdom = base(dom);
        String auth = e.optString("auth").toLowerCase(Locale.ROOT);
        if (auth.contains("dmarc=fail")) v.add(4, "DMARC gagal (alamat pengirim dipalsukan)");
        if (auth.matches("(?s).*spf=(fail|softfail).*")) v.add(2, "SPF gagal");
        if (auth.contains("dkim=fail")) v.add(2, "DKIM gagal");
        String rt = domainOf(e.optString("replyTo"));
        if (!rt.isEmpty() && !base(rt).equals(bdom)) v.add(2, "Reply-To ke domain lain (" + rt + ")");
        // nama syarikat tidak padan domain
        String name = e.optString("fromName").toLowerCase(Locale.ROOT);
        if (!name.contains("@") && !dom.isEmpty()) {
            boolean match = false, anyWord = false;
            for (String w : name.split("[^a-z0-9]+")) {
                if (w.length() < 4 || COMMON_WORDS.contains(w)) continue;
                anyWord = true;
                if (dom.contains(w)) match = true;
            }
            if (anyWord && !match && name.matches(".*\\b(microsoft|office|outlook|google|apple|paypal|dhl|fedex|bank|maybank|cimb|docusign|adobe|amazon|netflix|admin|it support|helpdesk|webmail)\\b.*"))
                v.add(3, "Nama pengirim (" + e.optString("fromName") + ") tidak padan domain " + dom);
        }
        String text = (e.optString("subject") + " " + e.optString("snippet") + " " + BoxStore.text(html)).toLowerCase(Locale.ROOT);
        int kw = 0;
        List<String> hits = new ArrayList<>();
        for (String k : KEYWORDS) if (text.contains(k)) { kw++; if (hits.size() < 4) hits.add(k); }
        if (kw > 0) v.add(Math.min(4, kw), "Kata kunci phishing: " + String.join(", ", hits));
        // pautan
        Matcher a = A_TAG.matcher(html == null ? "" : html);
        Set<String> linkDomains = new HashSet<>();
        int deceptive = 0, ip = 0, shortener = 0;
        boolean fakeDoc = false;
        while (a.find()) {
            String href = a.group(1).trim(), label = a.group(2).replaceAll("(?s)<[^>]+>", " ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
            Matcher hm = HOST.matcher(href);
            if (!hm.find()) continue;
            String host = hm.group(1).toLowerCase(Locale.ROOT);
            linkDomains.add(base(host));
            if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) ip++;
            for (String s : SHORTENERS) if (host.equals(s)) shortener++;
            Matcher lm = DOMAINISH.matcher(label);
            if (lm.find() && !label.contains("@")) {
                String shown = base(lm.group(1).toLowerCase(Locale.ROOT));
                if (shown.contains(".") && !shown.equals(base(host)) && !host.endsWith(shown)) deceptive++;
            }
            if (label.matches(".*\\b(pdf|view document|open document|review document|download|view file|lihat dokumen|view invoice|view payment|access document)\\b.*")) fakeDoc = true;
        }
        if (deceptive > 0) v.add(3, "Teks pautan menunjukkan alamat lain daripada pautan sebenar");
        if (ip > 0) v.add(3, "Pautan ke alamat IP");
        if (shortener > 0) v.add(1, "Pemendek URL");
        boolean hasAtt = e.optJSONArray("att") != null && e.optJSONArray("att").length() > 0;
        if (fakeDoc && !hasAtt) v.add(2, "Butang dokumen/PDF palsu (tiada lampiran sebenar)");
        if (text.matches("(?s).*\\b(hello|hi|dear)\\s*,.*") || text.contains("dear customer") || text.contains("dear user") || text.contains("dear valued customer"))
            v.add(1, "Sapaan umum tanpa nama");
        if (e.optString("date").trim().isEmpty()) v.add(1, "Tiada tarikh emel");
        if (!known.contains(bdom) && domainReplies.getOrDefault(bdom, 0) == 0) v.add(1, "Pengirim tidak dikenali (" + dom + ")");
        return v;
    }

    /** Dilindungi: tidak sekali-kali dipadam automatik. */
    static boolean isProtected(JSONObject e, Set<String> known) {
        if (e.optBoolean("manualGroup") || e.has("replied")) return true;
        String bdom = base(domainOf(e.optString("fromEmail")));
        boolean dmarcFail = e.optString("auth").toLowerCase(Locale.ROOT).contains("dmarc=fail");
        return known.contains(bdom) && !dmarcFail;
    }

    /**
     * Semak emel yang belum disemak; padam kekal yang scam. Pulangkan {checked, deleted, items:[...]}.
     */
    public static synchronized JSONObject run(Context c) {
        JSONObject res = new JSONObject();
        int checked = 0, deleted = 0;
        JSONArray items = new JSONArray();
        try {
            if (Prefs.get(c, "scam_auto", "1").equals("0")) { res.put("off", true); return res; }
            Set<String> known = knownDomains(c);
            JSONArray rows = MailStore.list(c);
            // domain yang anda pernah balas
            Map<String, Integer> replied = new LinkedHashMap<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject e = rows.optJSONObject(i);
                if (e != null && e.has("replied")) replied.merge(base(domainOf(e.optString("fromEmail"))), 1, Integer::sum);
            }
            boolean ai = ClaudeClient.configured(c);
            int aiCalls = 0;
            List<JSONObject> kill = new ArrayList<>();
            List<String> done = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject e = rows.optJSONObject(i);
                if (e == null || e.optInt("scanV") >= 1) continue;
                String id = e.optString("id");
                done.add(id);
                checked++;
                if (isProtected(e, known)) continue;
                String html = MailDb.body(c, id);
                Verdict v = score(e, html, known, replied);
                if (v.score < 6) continue;
                boolean del;
                String reason = String.join("; ", v.why);
                if (ai && aiCalls < 40) {
                    aiCalls++;
                    JSONObject j = askClaude(c, e, html, v);
                    String verdict = j.optString("verdict");
                    double conf = j.optDouble("confidence", 0);
                    del = (verdict.equals("scam") || verdict.equals("suspicious")) && conf >= 0.8;
                    if (!j.optString("reason").isEmpty()) reason = j.optString("reason") + " — " + reason;
                } else {
                    del = v.score >= 10;
                }
                if (del) {
                    JSONObject k = new JSONObject();
                    k.put("id", id);
                    k.put("from", e.optString("from"));
                    k.put("subject", e.optString("subject"));
                    k.put("date", e.optString("date"));
                    k.put("score", v.score);
                    k.put("reason", reason);
                    kill.add(k);
                }
            }
            if (!kill.isEmpty()) {
                List<String> ids = new ArrayList<>();
                for (JSONObject k : kill) ids.add(k.optString("id"));
                Set<String> gone = EmailScanner.deletePermanently(c, ids);
                // rekod
                JSONArray log = Prefs.arr(c, "scam_log");
                JSONArray nlog = new JSONArray();
                for (JSONObject k : kill) {
                    if (!gone.contains(k.optString("id"))) continue;
                    k.put("ts", System.currentTimeMillis());
                    nlog.put(k);
                    items.put(k);
                    deleted++;
                }
                for (int i = 0; i < log.length() && nlog.length() < 300; i++) nlog.put(log.opt(i));
                Prefs.put(c, "scam_log", nlog.toString());
                MailStore.removeIds(c, gone);
            }
            MailStore.markField(c, done, "scanV", 1);
            res.put("checked", checked);
            res.put("deleted", deleted);
            res.put("items", items);
        } catch (Throwable t) {
            try { res.put("error", String.valueOf(t.getMessage())); } catch (Exception ignored) { }
        }
        return res;
    }

    private static JSONObject askClaude(Context c, JSONObject e, String html, Verdict v) {
        try {
            StringBuilder links = new StringBuilder();
            Matcher a = A_TAG.matcher(html == null ? "" : html);
            int n = 0;
            while (a.find() && n < 12) {
                n++;
                links.append("- [").append(a.group(2).replaceAll("(?s)<[^>]+>", " ").replaceAll("\\s+", " ").trim()).append("] -> ")
                        .append(a.group(1).length() > 160 ? a.group(1).substring(0, 160) : a.group(1)).append('\n');
            }
            String body = BoxStore.text(html);
            if (body.length() > 3000) body = body.substring(0, 3000);
            String user = "Nilai emel ini untuk peti masuk syarikat Faradisse High Sdn Bhd (fhsb.com.my).\n"
                    + "Daripada: " + e.optString("from") + "\nReply-To: " + e.optString("replyTo") + "\nKepada: " + e.optString("to")
                    + "\nTarikh: " + e.optString("date") + "\nSubjek: " + e.optString("subject")
                    + "\nPengesahan: " + e.optString("auth") + "\nLampiran: " + e.optJSONArray("att")
                    + "\nTanda amaran automatik: " + String.join("; ", v.why)
                    + "\nPautan:\n" + links + "\nKandungan:\n" + body
                    + "\n\nBalas JSON sahaja: {\"verdict\":\"scam|suspicious|safe\",\"confidence\":0.0-1.0,\"reason\":\"sebab ringkas dalam Bahasa Melayu\"}."
                    + " scam = phishing/penipuan/pancingan data/malware; suspicious = sangat berkemungkinan penipuan;"
                    + " safe = emel sah (termasuk newsletter, notifikasi sebenar, invois vendor sebenar). Jika ragu, pilih safe.";
            String out = ClaudeClient.complete(c, "Anda penganalisis keselamatan emel. Tepat dan berhati-hati: emel sah tidak boleh dipadam.", user, 300);
            int x = out.indexOf('{'), y = out.lastIndexOf('}');
            return x >= 0 && y > x ? new JSONObject(out.substring(x, y + 1)) : new JSONObject();
        } catch (Exception ex) {
            return new JSONObject();
        }
    }
}
