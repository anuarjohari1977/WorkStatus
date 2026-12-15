package my.fhs.workstatus;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kemas kini automatik dari GitHub Releases (anuarjohari1977/WorkStatus).
 * APK dinamakan StatusKerja-<versionCode>.apk oleh CI. Pemasangan guna PackageInstaller (kemas kini atas
 * versi sedia ada — tiada uninstall, data kekal). Semua binaan ditandatangan dengan kunci yang sama.
 */
public final class Updater {
    private Updater() {}

    public static final String REPO = "anuarjohari1977/WorkStatus";
    private static final Pattern ASSET = Pattern.compile("StatusKerja-(\\d+)\\.apk");

    public interface Progress { void on(int pct); }

    public static long currentCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String currentName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Semak release terkini. {ok, available, current, currentName, code, name, notes, url, size} */
    public static JSONObject check(Context c) {
        JSONObject r = new JSONObject();
        try {
            JSONObject h = new JSONObject();
            h.put("Accept", "application/vnd.github+json");
            JSONObject res = Http.request("GET", "https://api.github.com/repos/" + REPO + "/releases/latest", h, null, 20000);
            int st = res.optInt("status");
            if (st != 200) throw new Exception(st == 0 ? "Tiada sambungan internet" : "GitHub HTTP " + st);
            JSONObject rel = new JSONObject(res.optString("body"));
            JSONArray as = rel.optJSONArray("assets");
            long best = 0;
            JSONObject asset = null;
            for (int i = 0; as != null && i < as.length(); i++) {
                JSONObject a = as.getJSONObject(i);
                Matcher m = ASSET.matcher(a.optString("name"));
                if (m.matches() && Long.parseLong(m.group(1)) > best) {
                    best = Long.parseLong(m.group(1));
                    asset = a;
                }
            }
            long cur = currentCode(c);
            r.put("ok", true);
            r.put("current", cur);
            r.put("currentName", currentName(c));
            r.put("available", asset != null && best > cur);
            if (asset != null) {
                r.put("code", best);
                r.put("name", rel.optString("name", rel.optString("tag_name")));
                r.put("notes", rel.optString("body", ""));
                r.put("url", asset.optString("browser_download_url"));
                r.put("size", asset.optLong("size"));
            }
            Prefs.put(c, "upd_last_check", String.valueOf(System.currentTimeMillis()));
            Prefs.put(c, "upd_err", "");
        } catch (Exception e) {
            try {
                r.put("ok", false);
                r.put("error", e.getMessage() == null ? e.toString() : e.getMessage());
            } catch (Exception ignored) { }
        }
        return r;
    }

    public static boolean canInstall(Context c) {
        return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls();
    }

    /** Muat turun APK, sahkan pakej & versi, kemudian pasang sebagai kemas kini. */
    public static synchronized JSONObject downloadAndInstall(Context c, String url, long expectCode, Progress prog) {
        JSONObject r = new JSONObject();
        File f = new File(c.getCacheDir(), "update.apk");
        try {
            if (!url.startsWith("https://github.com/" + REPO + "/releases/download/")
                    && !url.startsWith("https://github.com/" + REPO.toLowerCase() + "/releases/download/")) {
                throw new Exception("Pautan kemas kini tidak sah");
            }
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setInstanceFollowRedirects(true);
            con.setConnectTimeout(20000);
            con.setReadTimeout(60000);
            con.setRequestProperty("User-Agent", "StatusKerja-Updater");
            int code = con.getResponseCode();
            if (code != 200) throw new Exception("Muat turun gagal (HTTP " + code + ")");
            long len = con.getContentLengthLong();
            try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[65536];
                long done = 0;
                int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (len > 0 && prog != null) {
                        int p = (int) (done * 100 / len);
                        if (p != last) { prog.on(p); last = p; }
                    }
                }
            } finally {
                con.disconnect();
            }
            // pastikan fail ialah Status Kerja dan lebih baharu
            PackageInfo pi = c.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi == null || !c.getPackageName().equals(pi.packageName)) throw new Exception("Fail APK tidak sah");
            long newCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            if (newCode <= currentCode(c)) throw new Exception("Versi dimuat turun tidak lebih baharu");
            install(c, f, newCode);
            r.put("ok", true);
            r.put("code", newCode);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            Prefs.put(c, "upd_err", msg);
            try {
                r.put("ok", false);
                r.put("error", msg);
            } catch (Exception ignored) { }
        }
        return r;
    }

    private static void install(Context c, File apk, long code) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            // app mengemas kini dirinya sendiri: Android boleh pasang tanpa tanya selepas kali pertama
            p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sid = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(sid)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent i = new Intent(c, InstallReceiver.class);
            i.setAction("my.fhs.workstatus.INSTALL_STATUS");
            i.putExtra("code", code);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent cb = PendingIntent.getBroadcast(c, sid, i, flags);
            s.commit(cb.getIntentSender());
        }
        Prefs.put(c, "upd_installing", String.valueOf(code));
    }
}
