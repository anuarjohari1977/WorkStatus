package my.fhs.workstatus;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

/** Storan setempat (SharedPreferences) yang dikongsi antara UI, alarm dan kerja latar. */
public final class Prefs {
    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("statuskerja", Context.MODE_PRIVATE);
    }

    public static String get(Context c, String k, String def) {
        String v = sp(c).getString(k, null);
        return v == null ? def : v;
    }

    public static void put(Context c, String k, String v) {
        if (v == null) sp(c).edit().remove(k).apply();
        else sp(c).edit().putString(k, v).apply();
    }

    public static void putNow(Context c, String k, String v) {
        if (v == null) sp(c).edit().remove(k).commit();
        else sp(c).edit().putString(k, v).commit();
    }

    public static JSONArray arr(Context c, String k) {
        try {
            return new JSONArray(get(c, k, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static boolean bool(Context c, String k, boolean def) {
        String v = get(c, k, null);
        if (v == null || v.isEmpty()) return def;
        return v.equals("1") || v.equalsIgnoreCase("true");
    }

    public static int integer(Context c, String k, int def) {
        try {
            return Integer.parseInt(get(c, k, String.valueOf(def)).trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** Akses kepada fail data secara bersiri untuk elak dua thread menulis serentak. */
    public static final Object LOCK = new Object();
}
