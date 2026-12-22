package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Peti masuk setempat untuk tab Emel: senarai ringan (inbox.json) + kandungan penuh setiap emel
 * (EmailStore: html untuk paparan, txt untuk konteks balasan Claude). Kumpulan ditentukan oleh Claude.
 */
public final class MailStore {
    private MailStore() {}

    private static final int MAX = 3000;
    /**
     * Kumpulan lalai. "rules" = kata kunci & domain (dipisah koma):
     *   kata biasa  -> dicari dalam SUBJEK (skor 3) dan petikan kandungan (skor 1)
     *   @domain     -> domain pengirim (skor 2), cth. @water.gov.my padan juga pengirim di subdomain
     * Kumpulan terakhir = sandaran (lain-lain).
     */
    public static final String DEFAULT_GROUPS = "[" +
            "{\"name\":\"KPM\",\"rules\":\"sekolah, toner, printer, projector, projektor, notebook, @moe.gov.my\",\"hint\":\"Kementerian Pendidikan Malaysia: sekolah, PPD, JPN, aduan peralatan ICT sekolah\"}," +
            "{\"name\":\"JPS-IFOS 2\",\"rules\":\"ifos, ifos2, jps, @water.gov.my\",\"hint\":\"Jabatan Pengairan dan Saliran, projek IFOS 2.0, PRABN, ramalan banjir\"}," +
            "{\"name\":\"FHSB.COM.MY\",\"rules\":\"@fhsb.com.my, shinjuru\",\"hint\":\"emel dalaman Faradisse High Sdn Bhd termasuk dari Shinjuru\"}," +
            "{\"name\":\"Lain-lain\",\"rules\":\"\",\"hint\":\"semua emel lain: vendor, sebut harga, newsletter, notifikasi sistem\"}]";

    private static File listFile(Context c) {
        return new File(c.getFilesDir(), "inbox.json");
    }

    public static synchronized JSONArray list(Context c) {
        try {
            File f = listFile(c);
            if (!f.exists()) return new JSONArray();
            try (FileInputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return new JSONArray(new String(b.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static synchronized void write(Context c, JSONArray a) {
        try (FileOutputStream o = new FileOutputStream(listFile(c))) {
            o.write(a.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    public static String key(String k) {
        return "mail_" + k.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    static long parseDate(String d) {
        String[] fmts = {"EEE, d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z", "EEE, d MMM yyyy HH:mm:ss z"};
        String s = d == null ? "" : d.replaceAll("\\s*\\(.*\\)\\s*$", "").trim();
        for (String f : fmts) {
            try {
                Date x = new SimpleDateFormat(f, Locale.ENGLISH).parse(s);
                if (x != null) return x.getTime();
            } catch (Exception ignored) { }
        }
        return System.currentTimeMillis();
    }

    static String emailOf(String addr) {
        Matcher m = Pattern.compile("<([^>]+)>").matcher(addr == null ? "" : addr);
        if (m.find()) return m.group(1).trim();
        Matcher m2 = Pattern.compile("[\\w.+-]+@[\\w.-]+").matcher(addr == null ? "" : addr);
        return m2.find() ? m2.group() : "";
    }

    static String nameOf(String addr) {
        String a = addr == null ? "" : addr.trim();
        int i = a.indexOf('<');
        String n = i > 0 ? a.substring(0, i) : a;
        n = n.replace("\"", "").trim();
        return n.isEmpty() ? emailOf(a) : n;
    }

    /** Tambah satu emel (dari imbasan IMAP) ke peti masuk. */
    public static void add(Context c, String key, String folder, String uid, boolean seen, MimeUtil.Msg m, String text, String previewHtml) {
        try {
            JSONArray a = list(c);
            for (int i = 0; i < a.length(); i++) if (key.equals(a.getJSONObject(i).optString("id"))) return;
            JSONObject e = new JSONObject();
            e.put("id", key);
            e.put("folder", folder);
            e.put("uid", uid);
            e.put("msgid", m.messageId);
            e.put("refs", (m.references + " " + m.messageId).trim());
            e.put("from", m.from);
            e.put("fromName", nameOf(m.from));
            e.put("fromEmail", emailOf(m.from));
            e.put("replyTo", emailOf(m.replyTo));
            e.put("to", m.to);
            e.put("cc", m.cc);
            e.put("subject", m.subject);
            e.put("date", m.date);
            e.put("ts", parseDate(m.date));
            String flat = text.replaceAll("\\s+", " ").trim();
            e.put("snippet", flat.length() > 220 ? flat.substring(0, 220) + "…" : flat);
            e.put("read", seen);
            String rg = ruleGroup(e, groups(c), null);
            e.put("group", rg == null ? "" : rg);
            if (rg != null) e.put("groupBy", "rule");
            e.put("ics", m.calendar.length() > 0);
            JSONArray att = new JSONArray();
            for (String[] a0 : m.attachments) att.put(a0[0] + "|" + a0[1] + "|" + a0[2]);
            e.put("att", att);
            a.put(e);
            // susun terbaru dahulu, hadkan saiz
            List<JSONObject> l = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) l.add(a.getJSONObject(i));
            Collections.sort(l, (x, y) -> Long.compare(y.optLong("ts"), x.optLong("ts")));
            JSONArray out = new JSONArray();
            // simpan emel dalam tempoh imbasan (lalai 30 hari) sahaja
            long keepFrom = System.currentTimeMillis() - (Math.max(30, Prefs.integer(c, "imap_days", 30)) + 1) * 24L * 3600_000L;
            for (int i = 0; i < l.size() && out.length() < MAX; i++) if (l.get(i).optLong("ts") >= keepFrom) out.put(l.get(i));
            write(c, out);
            String k = key(key);
            EmailStore.save(c, k, "html", previewHtml);
            EmailStore.save(c, k, "txt", text.length() > 12000 ? text.substring(0, 12000) : text);
        } catch (Exception ignored) { }
    }

    public static synchronized void update(Context c, String id, String field, Object value) {
        try {
            JSONArray a = list(c);
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.getJSONObject(i);
                if (id.equals(e.optString("id"))) {
                    e.put(field, value);
                    write(c, a);
                    return;
                }
            }
        } catch (Exception ignored) { }
    }

    public static JSONObject get(Context c, String id) {
        JSONArray a = list(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) {
                try {
                    JSONObject r = new JSONObject(e.toString());
                    r.put("text", EmailStore.load(c, key(id), "txt"));
                    r.put("html", EmailStore.load(c, key(id), "html"));
                    return r;
                } catch (Exception ignored) { }
            }
        }
        return new JSONObject();
    }

    public static JSONArray groups(Context c) {
        JSONArray def;
        try { def = new JSONArray(DEFAULT_GROUPS); } catch (Exception e) { def = new JSONArray(); }
        try {
            JSONArray g = new JSONArray(Prefs.get(c, "mail_groups", DEFAULT_GROUPS));
            if (g.length() == 0) return def;
            // kumpulan yang disimpan sebelum ada "rules": guna peraturan lalai mengikut nama
            for (int i = 0; i < g.length(); i++) {
                JSONObject x = g.getJSONObject(i);
                if (x.has("rules")) continue;
                for (int j = 0; j < def.length(); j++) {
                    JSONObject d = def.getJSONObject(j);
                    String a = x.optString("name").replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
                    String b = d.optString("name").replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
                    if (a.equals(b) || (a.startsWith("fhsb") && b.startsWith("fhsb"))) x.put("rules", d.optString("rules"));
                }
            }
            return g;
        } catch (Exception e) {
            return def;
        }
    }

    /** Kelaskan emel: (1) peraturan kata kunci/domain, (2) Claude untuk yang tidak padan, (3) kumpulan terakhir. all=true: kelas semula semua. */
    public static int classify(Context c, boolean all) {
        JSONArray groups = groups(c);
        String last = groups.optJSONObject(groups.length() - 1) != null ? groups.optJSONObject(groups.length() - 1).optString("name") : "Lain-lain";
        JSONArray a = list(c);
        List<JSONObject> todo = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null || e.optBoolean("manualGroup")) continue;
            if (all || e.optString("group").isEmpty() || "ai-pending".equals(e.optString("groupBy"))) todo.add(e);
        }
        if (todo.isEmpty()) return 0;
        int done = 0;
        List<JSONObject> rest = new ArrayList<>();
        for (JSONObject e : todo) {
            String g = ruleGroup(e, groups, null);
            if (g != null) {
                set(e, "group", g);
                set(e, "groupBy", "rule");
                done++;
            } else rest.add(e);
        }
        StringBuilder gdesc = new StringBuilder();
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            gdesc.append("- ").append(g.optString("name")).append(": ").append(g.optString("hint"));
            if (!g.optString("rules").isEmpty()) gdesc.append(" (kata kunci/domain: ").append(g.optString("rules")).append(")");
            gdesc.append('\n');
        }
        for (int st = 0; st < rest.size(); st += 25) {
            List<JSONObject> batch = rest.subList(st, Math.min(rest.size(), st + 25));
            JSONObject result = null;
            if (ClaudeClient.configured(c)) {
                try {
                    StringBuilder u = new StringBuilder("Kelaskan setiap emel ke SATU kumpulan berikut (guna nama tepat). ")
                            .append("Semak kata kunci dalam subjek & kandungan serta domain pengirim. Jika tiada yang sesuai, guna \"")
                            .append(last).append("\".\n").append(gdesc).append("\nBalas HANYA JSON: {\"<id>\": \"<nama kumpulan>\", ...}\n\nEMEL:\n");
                    for (JSONObject e : batch) {
                        u.append("id=").append(e.optString("id")).append(" | Daripada: ").append(e.optString("from"))
                                .append(" | Subjek: ").append(e.optString("subject"))
                                .append(" | Petikan: ").append(e.optString("snippet")).append('\n');
                    }
                    String out = ClaudeClient.complete(c, "Anda pembantu yang menyusun peti masuk emel kerja. Balas JSON sahaja.", u.toString(), 1500);
                    int x = out.indexOf('{'), y = out.lastIndexOf('}');
                    if (x >= 0 && y > x) result = new JSONObject(out.substring(x, y + 1));
                } catch (Exception ignored) { }
            }
            for (JSONObject e : batch) {
                String g = result != null ? result.optString(e.optString("id"), "") : "";
                boolean valid = false;
                for (int i = 0; i < groups.length(); i++) if (groups.optJSONObject(i).optString("name").equals(g)) valid = true;
                set(e, "group", valid ? g : last);
                set(e, "groupBy", valid ? "ai" : (ClaudeClient.configured(c) ? "default" : "ai-pending"));
                done++;
            }
        }
        // tulis sekali (lebih pantas untuk ratusan emel)
        synchronized (MailStore.class) {
            JSONArray cur = list(c);
            for (int i = 0; i < cur.length(); i++) {
                JSONObject ce = cur.optJSONObject(i);
                for (JSONObject e : todo) {
                    if (ce != null && ce.optString("id").equals(e.optString("id")) && !ce.optBoolean("manualGroup")) {
                        try { ce.put("group", e.optString("group")); ce.put("groupBy", e.optString("groupBy")); } catch (Exception ignored) { }
                    }
                }
            }
            write(c, cur);
        }
        return done;
    }

    private static void set(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (Exception ignored) { }
    }

    private static boolean hasWord(String hay, String w) {
        if (w.isEmpty()) return false;
        // padan di awal perkataan: "ifos" padan "IFOS 2.0" & "ifos2"; "jps" tidak padan "mjpsx"
        return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(w), Pattern.CASE_INSENSITIVE).matcher(hay).find();
    }

    /** Skor peraturan: subjek 3, domain pengirim 2, petikan kandungan 1. Pulangkan kumpulan terbaik atau fallback. */
    static String ruleGroup(JSONObject e, JSONArray groups, String fallback) {
        String subj = e.optString("subject"), snip = e.optString("snippet");
        String dom = (e.optString("fromEmail") + " " + e.optString("replyTo")).toLowerCase(Locale.ROOT);
        String best = null;
        int bestScore = 0;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            int score = 0;
            for (String raw : g.optString("rules").split("[,;\\n]+")) {
                String t = raw.trim().toLowerCase(Locale.ROOT);
                if (t.isEmpty()) continue;
                if (t.startsWith("@")) {
                    String d = t.substring(1);
                    if (dom.contains("@" + d) || dom.contains("." + d)) score += 2;
                } else {
                    if (hasWord(subj, t)) score += 3;
                    else if (hasWord(snip, t)) score += 1;
                    else if (hasWord(e.optString("fromName") + " " + e.optString("from"), t)) score += 2;
                }
            }
            if (score > bestScore) { bestScore = score; best = g.optString("name"); }
        }
        return best != null ? best : fallback;
    }
}
