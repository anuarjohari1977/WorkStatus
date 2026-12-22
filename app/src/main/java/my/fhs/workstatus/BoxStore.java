package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kandungan emel disimpan dalam Box (Nextcloud public share), BUKAN dalam tablet.
 *   <share>/emel_<id>.html  = salinan penuh emel (header, kandungan, imej sebaris, senarai lampiran)
 * Tablet hanya menyimpan indeks ringan (subjek, pengirim, tarikh, kumpulan) untuk senarai.
 * Jika Box tidak dapat dicapai semasa imbasan, emel disimpan sementara dan dimuat naik
 * kemudian (flush) lalu dipadam dari tablet.
 */
public final class BoxStore {
    private BoxStore() {}

    public static final String DEFAULT_URL = "https://box.fhsbatwork.com.my/s/HiXY77DpDdANeke";

    /** Cache memori kecil (tiada fail) untuk emel yang baru dibuka. */
    private static final Map<String, String> MEM = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 12; }
    };

    static final class Share {
        String base, token, pass;
    }

    static Share share(Context c) {
        String url = Prefs.get(c, "mailbox_url", "").trim();
        if (url.isEmpty()) url = DEFAULT_URL;
        Matcher m = Pattern.compile("^(https?://[^/\\s]+)(/[^\\s]*?)?/(?:index\\.php/)?s/([A-Za-z0-9]+)").matcher(url);
        if (!m.find()) return null;
        Share s = new Share();
        s.base = m.group(1) + (m.group(2) == null ? "" : m.group(2));
        s.token = m.group(3);
        s.pass = Prefs.get(c, "mailbox_pass", "");
        return s;
    }

    public static String fileName(String id) {
        return "emel_" + String.valueOf(id).replaceAll("[^A-Za-z0-9_-]", "_") + ".html";
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    /** Dua cara capaian WebDAV share: public.php/webdav (token:kata laluan) atau public.php/dav/files/TOKEN. */
    private static String url(Share s, int mode, String path) {
        return mode == 0 ? s.base + "/public.php/webdav/" + path : s.base + "/public.php/dav/files/" + s.token + "/" + path;
    }

    private static JSONObject headers(Share s, int mode, String type) {
        JSONObject h = new JSONObject();
        try {
            h.put("X-Requested-With", "XMLHttpRequest");
            String user = mode == 0 ? s.token : "anonymous";
            if (mode == 0 || !s.pass.isEmpty())
                h.put("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString((user + ":" + s.pass).getBytes("UTF-8")));
            if (type != null) h.put("Content-Type", type);
        } catch (Exception ignored) { }
        return h;
    }

    private static boolean ok(JSONObject r) {
        int st = r.optInt("status");
        return st >= 200 && st < 300;
    }

    /** Muat naik satu emel ke Box. true = berjaya. */
    public static boolean put(Context c, String id, String html) {
        Share s = share(c);
        if (s == null || html == null) return false;
        String path = enc(fileName(id));
        int pref = Prefs.integer(c, "box_mode", 0);
        for (int k = 0; k < 2; k++) {
            int mode = k == 0 ? pref : 1 - pref;
            JSONObject r = Http.request("PUT", url(s, mode, path), headers(s, mode, "text/html; charset=utf-8"), html, 30000);
            int st = r.optInt("status");
            if (st == 0) return false; // tiada rangkaian
            if (ok(r)) {
                if (mode != pref) Prefs.put(c, "box_mode", String.valueOf(mode));
                Prefs.put(c, "box_err", "");
                return true;
            }
            Prefs.put(c, "box_err", "HTTP " + r.optInt("status"));
        }
        return false;
    }

    /** Ambil salinan emel dari Box (tidak disimpan dalam tablet). */
    public static String get(Context c, String id) {
        synchronized (MEM) {
            String v = MEM.get(id);
            if (v != null) return v;
        }
        Share s = share(c);
        if (s == null) return "";
        String path = enc(fileName(id));
        int pref = Prefs.integer(c, "box_mode", 0);
        for (int k = 0; k < 2; k++) {
            int mode = k == 0 ? pref : 1 - pref;
            JSONObject r = Http.request("GET", url(s, mode, path), headers(s, mode, null), null, 30000);
            if (r.optInt("status") == 0) return "";
            if (ok(r)) {
                String body = r.optString("body");
                synchronized (MEM) { MEM.put(id, body); }
                return body;
            }
        }
        return "";
    }

    /**
     * Pindahkan semua salinan emel yang masih ada dalam tablet ke Box, kemudian padam dari tablet.
     * Dipanggil selepas imbasan dan semasa app dibuka.
     */
    public static synchronized int flush(Context c) {
        int moved = 0;
        JSONArray a = MailStore.list(c);
        java.util.List<String> done = new java.util.ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e == null || e.optInt("box") == 1) continue;
            String id = e.optString("id");
            String k = MailStore.key(id);
            String html = EmailStore.load(c, k, "html");
            if (html.isEmpty()) {
                String txt = EmailStore.load(c, k, "txt");
                if (txt.isEmpty()) { done.add(id); continue; } // tiada kandungan (emel lama dari versi dahulu)
                html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><pre style=\"white-space:pre-wrap;font-family:Arial,sans-serif\">"
                        + txt.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</pre></body></html>";
            }
            if (!put(c, id, html)) break; // Box tidak dapat dicapai: cuba lagi kemudian
            EmailStore.save(c, k, "html", "");
            EmailStore.save(c, k, "txt", "");
            done.add(id);
            moved++;
            Prefs.put(c, "box_prog", moved + "");
        }
        if (!done.isEmpty()) MailStore.markBox(c, done);
        return moved;
    }

    /** Teks biasa daripada HTML emel (untuk konteks balasan Claude). */
    public static String text(String html) {
        if (html == null) return "";
        String b = html.replaceAll("(?is)<head[^>]*>.*?</head>", "")
                .replaceAll("(?is)<(style|script)[^>]*>.*?</\\1>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?i)</(p|div|tr|li|h\\d)>", "\n")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
        b = b.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n\\s*\\n+", "\n\n").trim();
        return b.length() > 12000 ? b.substring(0, 12000) : b;
    }
}
