package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Base64;
import java.util.Iterator;

/**
 * Gambar untuk bahagian Notes/Update (mesyuarat & tugasan).
 * Disimpan dalam storan app (images/) dan dimuat naik / dimuat turun dari folder share Nextcloud.
 */
public final class ImageStore {
    private ImageStore() {}

    private static File file(Context c, String name) {
        File d = new File(c.getFilesDir(), "images");
        if (!d.exists()) d.mkdirs();
        return new File(d, name.replaceAll("[^A-Za-z0-9_.-]", "_"));
    }

    public static boolean has(Context c, String name) {
        return file(c, name).length() > 0;
    }

    /** dataUrl = "data:image/jpeg;base64,...." */
    public static boolean save(Context c, String name, String dataUrl) {
        try {
            int i = dataUrl.indexOf(',');
            byte[] b = Base64.getDecoder().decode(i >= 0 ? dataUrl.substring(i + 1) : dataUrl);
            try (OutputStream o = new FileOutputStream(file(c, name))) {
                o.write(b);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    public static String load(Context c, String name) {
        try {
            File f = file(c, name);
            if (f.length() == 0) return "";
            return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(read(f));
        } catch (Exception e) {
            return "";
        }
    }

    private static HttpURLConnection open(String url, String method, JSONObject headers) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        con.setRequestMethod(method);
        con.setRequestProperty("User-Agent", "StatusKerja/4 (Android)");
        if (headers != null) {
            Iterator<String> it = headers.keys();
            while (it.hasNext()) {
                String k = it.next();
                con.setRequestProperty(k, headers.optString(k));
            }
        }
        return con;
    }

    /** PUT fail gambar ke Nextcloud. Pulangkan status HTTP (0 = ralat rangkaian). */
    public static int upload(Context c, String url, JSONObject headers, String name) {
        HttpURLConnection con = null;
        try {
            byte[] b = read(file(c, name));
            con = open(url, "PUT", headers);
            con.setRequestProperty("Content-Type", "image/jpeg");
            con.setDoOutput(true);
            con.setFixedLengthStreamingMode(b.length);
            try (OutputStream o = con.getOutputStream()) {
                o.write(b);
            }
            return con.getResponseCode();
        } catch (Exception e) {
            return 0;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** GET gambar dari Nextcloud dan simpan setempat. */
    public static int download(Context c, String url, JSONObject headers, String name) {
        HttpURLConnection con = null;
        try {
            con = open(url, "GET", headers);
            int st = con.getResponseCode();
            if (st != 200) return st;
            byte[] b;
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                b = bo.toByteArray();
            }
            // pastikan imej (JPEG/PNG), bukan halaman HTML
            boolean img = b.length > 4 && ((b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 || (b[0] & 0xff) == 0x89 && b[1] == 'P');
            if (!img) return 415;
            try (OutputStream o = new FileOutputStream(file(c, name))) {
                o.write(b);
            }
            return 200;
        } catch (Exception e) {
            return 0;
        } finally {
            if (con != null) con.disconnect();
        }
    }
}
