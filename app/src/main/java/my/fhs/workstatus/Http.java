package my.fhs.workstatus;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** Klien HTTP ringkas (tiada CORS kerana dijalankan dari native, bukan WebView). */
public final class Http {
    private Http() {}

    public static JSONObject request(String method, String url, JSONObject headers, String body, int timeoutMs) {
        JSONObject res = new JSONObject();
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(timeoutMs);
            con.setReadTimeout(timeoutMs);
            con.setInstanceFollowRedirects(true);
            con.setUseCaches(false);
            con.setRequestMethod(method);
            con.setRequestProperty("User-Agent", "StatusKerja/3.0 (Android)");
            if (headers != null) {
                Iterator<String> it = headers.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    con.setRequestProperty(k, headers.optString(k));
                }
            }
            if (body != null && !method.equals("GET")) {
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                con.setDoOutput(true);
                con.setFixedLengthStreamingMode(b.length);
                OutputStream os = con.getOutputStream();
                os.write(b);
                os.close();
            }
            int code = con.getResponseCode();
            InputStream is = code >= 400 ? con.getErrorStream() : con.getInputStream();
            String text = "";
            if (is != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                is.close();
                text = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            }
            res.put("status", code);
            res.put("body", text);
            String etag = con.getHeaderField("ETag");
            if (etag != null) res.put("etag", etag);
        } catch (Exception e) {
            try {
                res.put("status", 0);
                res.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } catch (Exception ignored) { }
        } finally {
            if (con != null) con.disconnect();
        }
        return res;
    }

    /** Hasil permintaan binari (fail .csv.gz). */
    public static final class Bin {
        public int status;
        public byte[] body = new byte[0];
        public String etag = "", error = "";
    }

    /** Permintaan HTTP dengan badan binari (GET/PUT/HEAD/DELETE). */
    public static Bin bin(String method, String url, JSONObject headers, byte[] body, int timeoutMs) {
        Bin res = new Bin();
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(timeoutMs);
            con.setReadTimeout(timeoutMs);
            con.setInstanceFollowRedirects(true);
            con.setUseCaches(false);
            con.setRequestMethod(method);
            con.setRequestProperty("User-Agent", "StatusKerja/5 (Android)");
            con.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                Iterator<String> it = headers.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    con.setRequestProperty(k, headers.optString(k));
                }
            }
            if (body != null) {
                con.setDoOutput(true);
                con.setFixedLengthStreamingMode(body.length);
                OutputStream os = con.getOutputStream();
                os.write(body);
                os.close();
            }
            res.status = con.getResponseCode();
            String et = con.getHeaderField("OC-ETag");
            if (et == null) et = con.getHeaderField("ETag");
            res.etag = et == null ? "" : et.replace("\"", "");
            if (!"HEAD".equals(method)) {
                InputStream is = res.status >= 400 ? con.getErrorStream() : con.getInputStream();
                if (is != null) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                    is.close();
                    res.body = bo.toByteArray();
                }
            }
        } catch (Exception e) {
            res.status = 0;
            res.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (con != null) con.disconnect();
        }
        return res;
    }
}
