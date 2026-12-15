package my.fhs.workstatus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Jadual peringatan mesyuarat: 1 hari sebelum dan 5 jam sebelum.
 * Senarai alarm disimpan dalam prefs "alarms" supaya boleh dijadual semula selepas reboot.
 */
public final class ReminderScheduler {
    private ReminderScheduler() {}

    public static final long DAY = 24L * 3600_000L;
    public static final long FIVE_H = 5L * 3600_000L;

    public static String emailMeetingId(JSONObject m) {
        String k = m.optString("email_ref") + "|" + m.optString("date") + "|" + m.optString("start_time") + "|"
                + m.optString("title").toLowerCase(Locale.ROOT).trim();
        long h = 1125899906842597L;
        for (int i = 0; i < k.length(); i++) h = 31 * h + k.charAt(i);
        return "em" + Long.toHexString(h);
    }

    /** Masa mesyuarat dalam ms (zon waktu peranti). Tiada masa -> 09:00. */
    public static long meetingAt(String date, String time) {
        try {
            if (date == null || date.length() < 10) return 0;
            String t = (time == null || !time.matches("\\d{1,2}:\\d{2}.*")) ? "09:00" : time.substring(0, time.indexOf(':') + 3);
            Date d = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).parse(date.substring(0, 10) + " " + t);
            return d == null ? 0 : d.getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static void addFor(JSONArray out, String id, String title, String location, long at) throws Exception {
        if (at <= 0) return;
        boolean d1 = true, h5 = true;
        long now = System.currentTimeMillis();
        String[] kinds = {"1D", "5H"};
        long[] offs = {DAY, FIVE_H};
        boolean[] on = {d1, h5};
        for (int i = 0; i < kinds.length; i++) {
            if (!on[i]) continue;
            long trig = at - offs[i];
            if (trig < now - 60_000L) continue;
            JSONObject a = new JSONObject();
            a.put("key", id + "|" + kinds[i]);
            a.put("id", id);
            a.put("kind", kinds[i]);
            a.put("at", trig);
            a.put("meetingAt", at);
            a.put("title", title);
            a.put("location", location);
            out.put(a);
        }
    }

    /** Ganti semua alarm berdasarkan senarai penuh mesyuarat dari UI. */
    public static void sync(Context c, JSONArray meetings) {
        try {
            JSONArray want = new JSONArray();
            for (int i = 0; i < meetings.length(); i++) {
                JSONObject m = meetings.getJSONObject(i);
                if (m.optInt("deleted", 0) == 1) continue;
                long at = meetingAt(m.optString("date"), m.optString("time"));
                addFor(want, m.optString("id"), m.optString("title"), m.optString("location"), at);
            }
            apply(c, want);
        } catch (Exception ignored) { }
    }

    /** Tambah alarm untuk mesyuarat baru dari emel (sebelum UI dibuka). */
    public static void addMeetings(Context c, JSONArray found) {
        try {
            JSONArray old = Prefs.arr(c, "alarms");
            Set<String> drop = new HashSet<>();
            for (int i = 0; i < found.length(); i++) drop.add(found.getJSONObject(i).optString("id")); // dibatal / dipinda
            JSONArray cur = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject a = old.getJSONObject(i);
                if (!drop.contains(a.optString("id"))) cur.put(a);
            }
            Set<String> skip = skipIds(c);
            for (int i = 0; i < found.length(); i++) {
                JSONObject m = found.getJSONObject(i);
                if (m.optBoolean("cancelled", false) || skip.contains(m.optString("id"))) continue; // "Tidak Terlibat"
                long at = meetingAt(m.optString("date"), m.optString("start_time"));
                addFor(cur, m.optString("id"), m.optString("title"), m.optString("location"), at);
            }
            apply(c, dedupe(cur));
        } catch (Exception ignored) { }
    }

    private static JSONArray dedupe(JSONArray a) throws Exception {
        Map<String, JSONObject> m = new HashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            m.put(o.optString("key"), o);
        }
        JSONArray r = new JSONArray();
        for (JSONObject o : m.values()) r.put(o);
        return r;
    }

    /** Mesyuarat yang ditanda "Tidak Terlibat" dalam app (tiada peringatan/kalendar). */
    static Set<String> skipIds(Context c) {
        Set<String> s = new HashSet<>();
        JSONArray a = Prefs.arr(c, "skip_ids");
        for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return s;
    }

    public static void rescheduleAll(Context c) {
        try {
            apply(c, Prefs.arr(c, "alarms"));
        } catch (Exception ignored) { }
    }

    private static synchronized void apply(Context c, JSONArray want) throws Exception {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        JSONArray old = Prefs.arr(c, "alarms");
        Set<String> keep = new HashSet<>();
        for (int i = 0; i < want.length(); i++) keep.add(want.getJSONObject(i).optString("key"));
        for (int i = 0; i < old.length(); i++) {
            JSONObject o = old.getJSONObject(i);
            if (!keep.contains(o.optString("key"))) am.cancel(pi(c, o));
        }
        long now = System.currentTimeMillis();
        JSONArray stored = new JSONArray();
        for (int i = 0; i < want.length(); i++) {
            JSONObject a = want.getJSONObject(i);
            long at = a.optLong("at");
            if (at < now - 60_000L) continue;
            PendingIntent p = pi(c, a);
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(at, now + 1000), p);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Math.max(at, now + 1000), p);
            }
            stored.put(a);
        }
        Prefs.putNow(c, "alarms", stored.toString());
    }

    private static PendingIntent pi(Context c, JSONObject a) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction("my.fhs.workstatus.REMIND." + a.optString("key"));
        i.putExtra("key", a.optString("key"));
        i.putExtra("id", a.optString("id"));
        i.putExtra("kind", a.optString("kind"));
        i.putExtra("title", a.optString("title"));
        i.putExtra("location", a.optString("location"));
        i.putExtra("meetingAt", a.optLong("meetingAt"));
        return PendingIntent.getBroadcast(c, a.optString("key").hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Teks peringatan seperti: "Esok, Isnin 01/12/2026 · 10:00" */
    public static String describe(String kind, long meetingAt) {
        Locale ms = new Locale("ms", "MY");
        String when = new SimpleDateFormat("EEEE, dd/MM/yyyy · HH:mm", ms).format(new Date(meetingAt));
        String pre = "1D".equals(kind) ? "Esok" : "5 jam lagi";
        return pre + " — " + when;
    }
}
