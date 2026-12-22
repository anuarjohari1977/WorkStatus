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
    public static final String DEFAULT_GROUPS = "[" +
            "{\"name\":\"KPM\",\"hint\":\"Kementerian Pendidikan Malaysia, moe.gov.my, moe-dl, sekolah, PPD, JPN, SLA aduan sekolah\"}," +
            "{\"name\":\"JPS-IFOS 2\",\"hint\":\"Jabatan Pengairan dan Saliran, water.gov.my, JPS, IFOS 2.0, PRABN, ramalan banjir, PDSA, DRC\"}," +
            "{\"name\":\"FHSB.COM.MY\",\"hint\":\"emel dari domain fhsb.com.my / Faradisse High Sdn Bhd termasuk dari Shinjuru (rakan sekerja, PMO, pengurusan)\"}," +
            "{\"name\":\"Lain-lain\",\"hint\":\"semua emel lain: vendor, sebut harga, newsletter, notifikasi sistem\"}]";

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
            e.put("group", "");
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
        try {
            JSONArray g = new JSONArray(Prefs.get(c, "mail_groups", DEFAULT_GROUPS));
            return g.length() == 0 ? new JSONArray(DEFAULT_GROUPS) : g;
        } catch (Exception e) {
            try { return new JSONArray(DEFAULT_GROUPS); } catch (Exception x) { return new JSONArray(); }
        }
    }

    /** Kelaskan emel ke kumpulan menggunakan Claude (berkumpulan, 25 emel setiap panggilan). all=true: kelas semula semua. */
    public static int classify(Context c, boolean all) {
        JSONArray groups = groups(c);
        String last = groups.optJSONObject(groups.length() - 1) != null ? groups.optJSONObject(groups.length() - 1).optString("name") : "Lain-lain";
        JSONArray a = list(c);
        List<JSONObject> todo = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e != null && (all || e.optString("group").isEmpty()) && !e.optBoolean("manualGroup")) todo.add(e);
        }
        if (todo.isEmpty()) return 0;
        int done = 0;
        StringBuilder gdesc = new StringBuilder();
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            gdesc.append("- ").append(g.optString("name")).append(": ").append(g.optString("hint")).append('\n');
        }
        for (int s = 0; s < todo.size(); s += 25) {
            List<JSONObject> batch = todo.subList(s, Math.min(todo.size(), s + 25));
            JSONObject result = null;
            if (ClaudeClient.configured(c)) {
                try {
                    StringBuilder u = new StringBuilder("Kelaskan setiap emel ke SATU kumpulan berikut (guna nama tepat):\n")
                            .append(gdesc).append("\nBalas HANYA JSON: {\"<id>\": \"<nama kumpulan>\", ...}\n\nEMEL:\n");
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
                if (g.isEmpty()) g = ruleGroup(e, groups, last);
                update(c, e.optString("id"), "group", g);
                done++;
            }
        }
        return done;
    }

    /** Sandaran tanpa Claude: padanan kata kunci petunjuk kumpulan. */
    static String ruleGroup(JSONObject e, JSONArray groups, String fallback) {
        String hay = (e.optString("from") + " " + e.optString("subject") + " " + e.optString("snippet")).toLowerCase(Locale.ROOT);
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            // token kuat: domain (ada titik) atau akronim huruf besar (KPM, JPS, IFOS, PRABN)
            for (String w : (g.optString("name") + " " + g.optString("hint")).split("[,/\\s()]+")) {
                String t = w.trim();
                boolean strong = t.contains(".") || (t.length() >= 3 && t.equals(t.toUpperCase(Locale.ROOT)) && t.matches(".*[A-Z].*"));
                if (strong && hay.contains(t.toLowerCase(Locale.ROOT))) return g.optString("name");
            }
        }
        return fallback;
    }
}
