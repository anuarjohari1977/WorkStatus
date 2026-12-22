package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LAMPIRAN FAIL bagi mesyuarat & tugasan: disimpan dalam share Box khas (bukan dalam tablet).
 *   https://box.fhsbatwork.com.my/s/WBt75SnjTG6HZgZ  (boleh ditukar di Tetapan: lamp_url / lamp_pass)
 * Nama fail di Box mengikut bahagian app, cth.
 *   TUGASAN_JPS-IFOS 2.-_DC & DRC CABLING_Pull cable arrangement_2026-12-22_pelan.pdf
 *   MESYUARAT_Mesyuarat Jawatankuasa Teknikal Bil. 5-2026_2026-12-24_minit.pdf
 */
public final class LampStore {
    private LampStore() {}

    public static final String DEFAULT_URL = "https://box.fhsbatwork.com.my/s/WBt75SnjTG6HZgZ";

    /** Cache memori kecil (fail yang baru dimuat naik / dibuka) — tiada salinan dalam storan tablet. */
    private static final Map<String, byte[]> MEM = new LinkedHashMap<String, byte[]>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > 4; }
    };

    static final class Share { String base, token, pass; }

    static Share share(Context c) {
        String url = Prefs.get(c, "lamp_url", "").trim();
        if (url.isEmpty()) url = DEFAULT_URL;
        Matcher m = Pattern.compile("^(https?://[^/\\s]+)(/[^\\s]*?)?/(?:index\\.php/)?s/([A-Za-z0-9]+)").matcher(url);
        if (!m.find()) return null;
        Share s = new Share();
        s.base = m.group(1) + (m.group(2) == null ? "" : m.group(2));
        s.token = m.group(3);
        s.pass = Prefs.get(c, "lamp_pass", "");
        return s;
    }

    private static String enc(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    private static String url(Share s, int mode, String name) {
        return mode == 0 ? s.base + "/public.php/webdav/" + enc(name) : s.base + "/public.php/dav/files/" + s.token + "/" + enc(name);
    }

    private static JSONObject hdr(Share s, int mode, String type) {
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

    private static Http.Bin call(Context c, String method, String name, byte[] body, String type) throws Exception {
        Share s = share(c);
        if (s == null) throw new Exception("Link share Box lampiran tidak sah");
        int pref = Prefs.integer(c, "lamp_mode", 0);
        Http.Bin r = null;
        for (int k = 0; k < 2; k++) {
            int mode = k == 0 ? pref : 1 - pref;
            r = Http.bin(method, url(s, mode, name), hdr(s, mode, type), body, 300000);
            if (r.status == 0) throw new Exception("Tiada sambungan ke Box");
            if (r.status >= 200 && r.status < 300) {
                if (mode != pref) Prefs.put(c, "lamp_mode", String.valueOf(mode));
                return r;
            }
            if (r.status == 404 && !"PUT".equals(method)) return r;
        }
        return r;
    }

    private static String err(int st) {
        return st == 401 ? "Kata laluan share Box salah" : st == 403 ? "Share Box tiada kebenaran edit (Allow upload and editing)"
                : st == 404 ? "Fail tidak dijumpai dalam Box" : "Box HTTP " + st;
    }

    public static void put(Context c, String name, byte[] data, String type) throws Exception {
        Http.Bin r = call(c, "PUT", name, data, type == null || type.isEmpty() ? "application/octet-stream" : type);
        if (r.status < 200 || r.status >= 300) throw new Exception(err(r.status));
        synchronized (MEM) { MEM.put(name, data); }
    }

    public static byte[] get(Context c, String name) throws Exception {
        synchronized (MEM) { byte[] b = MEM.get(name); if (b != null) return b; }
        Http.Bin r = call(c, "GET", name, null, null);
        if (r.status != 200) throw new Exception(err(r.status));
        synchronized (MEM) { MEM.put(name, r.body); }
        return r.body;
    }

    public static void delete(Context c, String name) throws Exception {
        Http.Bin r = call(c, "DELETE", name, null, null);
        if ((r.status < 200 || r.status >= 300) && r.status != 404) throw new Exception(err(r.status));
        synchronized (MEM) { MEM.remove(name); }
    }
}
