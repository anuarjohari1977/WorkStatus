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

    private static final int MAX = 12000;
    /** Mod kelompok semasa imbasan: senarai dimuat sekali & ditulis sekali (laju untuk ribuan emel). */
    private static JSONArray batch = null;
    private static java.util.Set<String> batchIds = null;

    public static synchronized void beginBatch(Context c) {
        batch = list(c);
        batchIds = new java.util.HashSet<>();
        for (int i = 0; i < batch.length(); i++) {
            JSONObject e = batch.optJSONObject(i);
            if (e != null) batchIds.add(e.optString("id"));
        }
    }

    public static synchronized void endBatch(Context c) {
        if (batch == null) return;
        JSONArray a = batch;
        batch = null;
        batchIds = null;
        sortTrimWrite(c, a);
    }

    /** Tulis keadaan semasa kelompok ke fail (imbasan masih berjalan). */
    public static synchronized void checkpoint(Context c) {
        if (batch != null) sortTrimWrite(c, batch);
    }

    private static void sortTrimWrite(Context c, JSONArray a) {
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) { JSONObject x = a.optJSONObject(i); if (x != null) l.add(x); }
        Collections.sort(l, (x, y) -> Long.compare(y.optLong("ts"), x.optLong("ts")));
        JSONArray out = new JSONArray();
        long keepFrom = System.currentTimeMillis() - (Math.max(30, Prefs.integer(c, "imap_days", 180)) + 1) * 24L * 3600_000L;
        for (int i = 0; i < l.size() && out.length() < MAX; i++) if (l.get(i).optLong("ts") >= keepFrom) out.put(l.get(i));
        write(c, out);
    }
    /**
     * Kumpulan lalai. "rules" = kata kunci & domain (dipisah koma):
     *   kata biasa  -> dicari dalam SUBJEK (skor 3) dan petikan kandungan (skor 1)
     *   @domain     -> domain pengirim (skor 2), cth. @water.gov.my padan juga pengirim di subdomain
     *   !@domain    -> pengirim ini SENTIASA masuk kumpulan ini (cth. Bank, HP, Canon)
     * Kumpulan terakhir = sandaran (lain-lain).
     */
    public static final String DEFAULT_GROUPS = "[" +
            "{\"name\":\"KPM\",\"rules\":\"sekolah, toner, printer, projector, projektor, notebook, @moe.gov.my\",\"hint\":\"Kementerian Pendidikan Malaysia: sekolah, PPD, JPN, aduan peralatan ICT sekolah\"}," +
            "{\"name\":\"JPS-IFOS 2\",\"rules\":\"ifos, ifos2, jps, @water.gov.my\",\"hint\":\"Jabatan Pengairan dan Saliran, projek IFOS 2.0, PRABN, ramalan banjir\"}," +
            "{\"name\":\"FHSB.COM.MY\",\"rules\":\"@fhsb.com.my, shinjuru\",\"hint\":\"emel dalaman Faradisse High Sdn Bhd termasuk dari Shinjuru\"}," +
            "{\"name\":\"Bank\",\"rules\":\"!@affingroup.com, !@affinbank.com.my, !@affinislamic.com.my, !@maybank.com, !@maybank.com.my, !@maybank2u.com.my, !@cimb.com, !@cimb.com.my, !@cimbclicks.com.my, !@cimbbank.com.my, !@publicbank.com.my, !@pbebank.com, !@rhbgroup.com, !@rhb.com.my, !@hongleong.com.my, !@hlb.com.my, !@bankislam.com.my, !@bankrakyat.com.my, !@bsn.com.my, !@ambankgroup.com, !@ambank.com.my, !@uob.com.my, !@ocbc.com.my, !@hsbc.com.my, !@alliancebank.com.my, !@agrobank.com.my, !@muamalat.com.my, !@bankmuamalat.com.my, !@sc.com, !@citibank.com.my, !@mbsbbank.com, !@alrajhibank.com.my, !@kfh.com.my, !@gxbank.my, !@aeonbank.com.my, !@paynet.my, !maybank, !cimb, !affin, !public bank, !rhb, !hong leong, !bank islam, !bank rakyat, !ambank, !bank muamalat, !agrobank, !alliance bank\",\"hint\":\"emel daripada bank: notifikasi transaksi, DuitNow, FPX, penyata, OTP\"}," +
            "{\"name\":\"HP\",\"rules\":\"!@hp.com, !@hpe.com, !@hpinc.com, !hewlett\",\"hint\":\"emel daripada syarikat HP (Hewlett-Packard): partner, produk, sebut harga HP\"}," +
            "{\"name\":\"Canon\",\"rules\":\"!@canon.com.my, !@canon.com, !@canon-asia.com, !@canon.co.jp, !@canon-europe.com, !canon\",\"hint\":\"emel daripada syarikat Canon\"}," +
            "{\"name\":\"Lain-lain\",\"rules\":\"\",\"hint\":\"semua emel lain: vendor, sebut harga, newsletter, notifikasi sistem\"}]";

    private static File listFile(Context c) {
        return new File(c.getFilesDir(), "inbox.json");
    }

    public static synchronized JSONArray list(Context c) {
        try {
            if (batch != null) return new JSONArray(batch.toString());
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
        String n = i >= 0 ? a.substring(0, i) : a;
        n = n.replace("\"", "").trim();
        return n.isEmpty() || n.startsWith("<") ? emailOf(a) : n;
    }

    /** Tambah satu emel (dari imbasan IMAP) ke peti masuk. */
    public static void add(Context c, String key, String folder, String uid, boolean seen, MimeUtil.Msg m, String text, String previewHtml) {
        try {
            JSONArray a;
            synchronized (MailStore.class) {
                if (batch != null) {
                    if (batchIds.contains(key)) return;
                    a = batch;
                } else {
                    a = list(c);
                    for (int i = 0; i < a.length(); i++) if (key.equals(a.getJSONObject(i).optString("id"))) return;
                }
            }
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
            e.put("qaddr", quotedAddrs(text));
            loadOwn(c);
            String rg = ruleGroup(e, groups(c), null);
            e.put("group", rg == null ? "" : rg);
            if (rg != null) e.put("groupBy", "rule");
            e.put("ics", m.calendar.length() > 0);
            JSONArray att = new JSONArray();
            for (String[] a0 : m.attachments) att.put(a0[0] + "|" + a0[1] + "|" + a0[2]);
            e.put("att", att);
            // kandungan emel terus ke Box; tablet simpan sementara hanya jika Box tidak dapat dicapai
            boolean boxed = BoxStore.put(c, key, previewHtml);
            e.put("box", boxed ? 1 : 0);
            if (!boxed) EmailStore.save(c, key(key), "html", previewHtml);
            synchronized (MailStore.class) {
                if (batch != null && a == batch) {
                    batch.put(e);
                    batchIds.add(key);
                } else {
                    a.put(e);
                    sortTrimWrite(c, a);
                }
            }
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
                    String html = EmailStore.load(c, key(id), "html");
                    String txt = EmailStore.load(c, key(id), "txt");
                    r.put("html", html);
                    r.put("text", txt.isEmpty() ? BoxStore.text(html) : txt);
                    return r;
                } catch (Exception ignored) { }
            }
        }
        return new JSONObject();
    }

    /** Tandakan emel yang kandungannya sudah berada dalam Box. */
    public static synchronized void markBox(Context c, List<String> ids) {
        java.util.Set<String> set = new java.util.HashSet<>(ids);
        JSONArray a = batch != null ? batch : list(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e != null && set.contains(e.optString("id"))) set(e, "box", 1);
        }
        if (batch == null) write(c, a);
    }

    public static JSONArray groups(Context c) {
        JSONArray def;
        try { def = new JSONArray(DEFAULT_GROUPS); } catch (Exception e) { def = new JSONArray(); }
        try {
            JSONArray g = new JSONArray(Prefs.get(c, "mail_groups", DEFAULT_GROUPS));
            if (g.length() == 0) return def;
            // v5.4: tambah kumpulan Bank, HP, Canon (sebelum kumpulan terakhir) jika belum ada
            if (!"1".equals(Prefs.get(c, "mig_grp_bank", ""))) {
                java.util.Set<String> have = new java.util.HashSet<>();
                for (int i = 0; i < g.length(); i++) have.add(g.getJSONObject(i).optString("name").trim().toLowerCase(Locale.ROOT));
                JSONArray out = new JSONArray();
                for (int i = 0; i < g.length() - 1; i++) out.put(g.getJSONObject(i));
                for (int j = 0; j < def.length(); j++) {
                    JSONObject d = def.getJSONObject(j);
                    String n = d.optString("name");
                    if ((n.equals("Bank") || n.equals("HP") || n.equals("Canon")) && !have.contains(n.toLowerCase(Locale.ROOT))) out.put(d);
                }
                out.put(g.getJSONObject(g.length() - 1));
                g = out;
                Prefs.putNow(c, "mail_groups", g.toString());
                Prefs.putNow(c, "mig_grp_bank", "1");
            }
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
        long aiFrom = System.currentTimeMillis() - 30L * 24 * 3600_000L; // kawal kos: Claude hanya untuk emel 30 hari terkini
        loadOwn(c);
        for (JSONObject e : todo) {
            String g = ruleGroup(e, groups, null);
            if (g != null) {
                set(e, "group", g);
                set(e, "groupBy", "rule");
                done++;
            } else if (e.optLong("ts") < aiFrom) {
                set(e, "group", last);
                set(e, "groupBy", "default");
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
                            .append("Semak SELURUH emel: pengirim, penerima (Kepada/Sk), folder, subjek & kandungan — cth. emel kepada @hp.com = HP. Jika tiada yang sesuai, guna \"")
                            .append(last).append("\".\n").append(gdesc).append("\nBalas HANYA JSON: {\"<id>\": \"<nama kumpulan>\", ...}\n\nEMEL:\n");
                    for (JSONObject e : batch) {
                        u.append("id=").append(e.optString("id")).append(" | Daripada: ").append(e.optString("from"))
                                .append(" | Kepada: ").append(e.optString("to")).append(" | Sk: ").append(e.optString("cc"))
                                .append(" | Folder: ").append(e.optString("folder"))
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
            boolean inScan = MailStore.batch != null; // imbasan sedang berjalan: kemas kini kelompok (endBatch akan menulis)
            JSONArray cur = inScan ? MailStore.batch : list(c);
            java.util.Map<String, JSONObject> byId = new java.util.HashMap<>();
            for (JSONObject e : todo) byId.put(e.optString("id"), e);
            for (int i = 0; i < cur.length(); i++) {
                JSONObject ce = cur.optJSONObject(i);
                if (ce == null) continue;
                if (ce.optString("fromName").startsWith("<")) set(ce, "fromName", emailOf(ce.optString("from")));
                JSONObject e = byId.get(ce.optString("id"));
                if (e != null && !ce.optBoolean("manualGroup")) {
                    set(ce, "group", e.optString("group"));
                    set(ce, "groupBy", e.optString("groupBy"));
                }
            }
            if (!inScan) write(c, cur);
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
    /** Domain akaun pengguna sendiri (cth. fhsb.com.my) — tidak dikira bila menyemak penerima. */
    static volatile String ownDomain = "";

    static void loadOwn(Context c) {
        String u = Prefs.get(c, "imap_user", "").trim().toLowerCase(Locale.ROOT);
        int at = u.lastIndexOf('@');
        ownDomain = at > 0 ? u.substring(at + 1) : "";
    }

    private static final Pattern ADDR = Pattern.compile("[a-z0-9._%+'-]+@[a-z0-9.-]+\\.[a-z]{2,}");
    private static final Pattern QHDR = Pattern.compile("(?im)^[ \\t>*]*(from|to|cc|sent by|daripada|kepada|sk|s\\.k\\.)\\s*:(.*)$");

    /** Alamat dalam pengepala emel yang dipetik (From:/To:/Cc: dalam rantaian balasan / majukan). */
    static String quotedAddrs(String text) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        Matcher m = QHDR.matcher(text == null ? "" : text);
        while (m.find() && out.size() < 20) {
            Matcher a = ADDR.matcher(m.group(2).toLowerCase(Locale.ROOT));
            while (a.find() && out.size() < 20) out.add(a.group());
        }
        return String.join(" ", out);
    }

    private static String norm(String s) {
        return String.valueOf(s).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * Semak keseluruhan emel untuk tentukan kumpulan:
     *   folder emel sama nama kumpulan (150) · pengirim !@domain (100) · penerima / rantaian !@domain (60)
     *   subjek kata kunci (3) · domain pengirim (2) · domain penerima / rantaian (2) · nama pengirim (2) · petikan (1)
     * Alamat domain sendiri (akaun IMAP) tidak dikira sebagai penerima.
     */
    static String ruleGroup(JSONObject e, JSONArray groups, String fallback) {
        String subj = e.optString("subject"), snip = e.optString("snippet");
        String dom = (e.optString("fromEmail") + " " + e.optString("replyTo")).toLowerCase(Locale.ROOT);
        String own = ownDomain;
        StringBuilder rc = new StringBuilder();
        Matcher am = ADDR.matcher((e.optString("to") + " " + e.optString("cc") + " " + e.optString("qaddr")).toLowerCase(Locale.ROOT));
        while (am.find()) {
            String a = am.group();
            if (!own.isEmpty() && (a.endsWith("@" + own) || a.endsWith("." + own))) continue;
            if (dom.contains(a)) continue;
            rc.append(' ').append(a);
        }
        String rdom = rc.toString();
        String fold = e.optString("folder");
        String leaf = norm(fold.substring(Math.max(fold.lastIndexOf('/'), fold.lastIndexOf('.')) + 1));
        if (leaf.equals("inbox")) leaf = "";
        String best = null;
        int bestScore = 0;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            int score = 0;
            String gn = norm(g.optString("name"));
            if (leaf.length() >= 2 && gn.length() >= 2 && (gn.equals(leaf) || gn.startsWith(leaf) || leaf.startsWith(gn))) score += 150;
            for (String raw : g.optString("rules").split("[,;\\n]+")) {
                String t = raw.trim().toLowerCase(Locale.ROOT);
                if (t.isEmpty()) continue;
                boolean must = t.startsWith("!");
                if (must) t = t.substring(1).trim();
                if (t.startsWith("@")) {
                    String d = t.substring(1);
                    if (dom.contains("@" + d) || dom.contains("." + d)) score += must ? 100 : 2;
                    else if (rdom.contains("@" + d) || rdom.contains("." + d)) score += must ? 60 : 2;
                } else {
                    if (must) { // nama pengirim sahaja (perkataan penuh)
                        if (Pattern.compile("(?<![a-z0-9])" + Pattern.quote(t) + "(?![a-z])", Pattern.CASE_INSENSITIVE).matcher(e.optString("fromName") + " " + e.optString("from")).find()) score += 100;
                    } else if (hasWord(subj, t)) score += 3;
                    else if (hasWord(snip, t)) score += 1;
                    else if (hasWord(e.optString("fromName") + " " + e.optString("from"), t)) score += 2;
                }
            }
            if (score > bestScore) { bestScore = score; best = g.optString("name"); }
        }
        return best != null ? best : fallback;
    }
}
