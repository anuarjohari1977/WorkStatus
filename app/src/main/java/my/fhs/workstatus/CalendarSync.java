package my.fhs.workstatus;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Sync mesyuarat & task Status Kerja ke Kalendar Android (CalendarContract).
 * Sasaran: kalendar khas "Status Kerja" dalam telefon (lalai) atau mana-mana kalendar sedia ada (cth. Google).
 * Pemetaan id rekod -> id acara disimpan dalam prefs "cal_map" supaya acara dikemas kini, bukan digandakan.
 */
public final class CalendarSync {
    private CalendarSync() {}

    static final String ACC = "Status Kerja";
    static final int COLOR = 0xFF00B8D4;

    public static boolean hasPerm(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    private static Uri asSyncAdapter(Uri u) {
        return u.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACC)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build();
    }

    /** Cari atau cipta kalendar tempatan "Status Kerja". */
    static long ensureLocal(Context c) {
        ContentResolver cr = c.getContentResolver();
        try (Cursor q = cr.query(CalendarContract.Calendars.CONTENT_URI, new String[]{CalendarContract.Calendars._ID},
                CalendarContract.Calendars.ACCOUNT_NAME + "=? AND " + CalendarContract.Calendars.ACCOUNT_TYPE + "=?",
                new String[]{ACC, CalendarContract.ACCOUNT_TYPE_LOCAL}, null)) {
            if (q != null && q.moveToNext()) return q.getLong(0);
        }
        ContentValues v = new ContentValues();
        v.put(CalendarContract.Calendars.ACCOUNT_NAME, ACC);
        v.put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL);
        v.put(CalendarContract.Calendars.NAME, "statuskerja");
        v.put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, ACC);
        v.put(CalendarContract.Calendars.CALENDAR_COLOR, COLOR);
        v.put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER);
        v.put(CalendarContract.Calendars.OWNER_ACCOUNT, ACC);
        v.put(CalendarContract.Calendars.VISIBLE, 1);
        v.put(CalendarContract.Calendars.SYNC_EVENTS, 1);
        v.put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().getID());
        Uri u = cr.insert(asSyncAdapter(CalendarContract.Calendars.CONTENT_URI), v);
        return u == null ? -1 : ContentUris.parseId(u);
    }

    /** Senarai kalendar yang boleh ditulis (untuk pilihan dalam Tetapan). */
    public static JSONArray list(Context c) {
        JSONArray out = new JSONArray();
        if (!hasPerm(c)) return out;
        try (Cursor q = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                new String[]{CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                        CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE},
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">=?",
                new String[]{String.valueOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR)}, null)) {
            while (q != null && q.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("id", q.getLong(0));
                o.put("name", q.getString(1));
                o.put("account", q.getString(2));
                o.put("local", CalendarContract.ACCOUNT_TYPE_LOCAL.equals(q.getString(3)) && ACC.equals(q.getString(2)));
                out.put(o);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static boolean calendarExists(Context c, long id) {
        try (Cursor q = c.getContentResolver().query(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, id),
                new String[]{CalendarContract.Calendars._ID}, null, null, null)) {
            return q != null && q.moveToNext();
        } catch (Exception e) {
            return false;
        }
    }

    static long targetId(Context c) {
        String t = Prefs.get(c, "cal_target", "local");
        if (!t.equals("local")) {
            try {
                long id = Long.parseLong(t);
                if (calendarExists(c, id)) return id;
            } catch (Exception ignored) { }
        }
        return ensureLocal(c);
    }

    private static JSONObject map(Context c) {
        try {
            return new JSONObject(Prefs.get(c, "cal_map", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static long dayUtc(String date) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.parse(date).getTime();
    }

    private static ContentValues values(JSONObject it, long cal) throws Exception {
        ContentValues v = new ContentValues();
        v.put(CalendarContract.Events.CALENDAR_ID, cal);
        v.put(CalendarContract.Events.TITLE, it.optString("title"));
        v.put(CalendarContract.Events.DESCRIPTION, it.optString("desc"));
        v.put(CalendarContract.Events.EVENT_LOCATION, it.optString("location"));
        if (it.optBoolean("allDay", false)) {
            long d = dayUtc(it.optString("date"));
            v.put(CalendarContract.Events.ALL_DAY, 1);
            v.put(CalendarContract.Events.DTSTART, d);
            v.put(CalendarContract.Events.DTEND, d + 24L * 3600_000L);
            v.put(CalendarContract.Events.EVENT_TIMEZONE, "UTC");
        } else {
            long s = it.optLong("start"), e = it.optLong("end");
            v.put(CalendarContract.Events.ALL_DAY, 0);
            v.put(CalendarContract.Events.DTSTART, s);
            v.put(CalendarContract.Events.DTEND, e > s ? e : s + 3600_000L);
            v.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
        }
        JSONArray al = it.optJSONArray("alarms");
        v.put(CalendarContract.Events.HAS_ALARM, al != null && al.length() > 0 ? 1 : 0);
        v.put(CalendarContract.Events.CUSTOM_APP_PACKAGE, "my.fhs.workstatus");
        v.put(CalendarContract.Events.CUSTOM_APP_URI, "statuskerja://item/" + it.optString("key"));
        return v;
    }

    private static void setAlarms(ContentResolver cr, long ev, JSONArray al) {
        cr.delete(CalendarContract.Reminders.CONTENT_URI, CalendarContract.Reminders.EVENT_ID + "=?", new String[]{String.valueOf(ev)});
        for (int i = 0; al != null && i < al.length(); i++) {
            ContentValues r = new ContentValues();
            r.put(CalendarContract.Reminders.EVENT_ID, ev);
            r.put(CalendarContract.Reminders.MINUTES, al.optInt(i));
            r.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
            cr.insert(CalendarContract.Reminders.CONTENT_URI, r);
        }
    }

    /** Tambah/kemas kini item. full=true: buang acara lain yang tiada lagi dalam senarai. */
    public static synchronized JSONObject sync(Context c, JSONArray items, boolean full) {
        JSONObject res = new JSONObject();
        try {
            if (!hasPerm(c)) throw new Exception("Kebenaran kalendar belum diberi");
            long cal = targetId(c);
            if (cal < 0) throw new Exception("Gagal cipta kalendar Status Kerja");
            ContentResolver cr = c.getContentResolver();
            JSONObject m = map(c);
            int added = 0, updated = 0, removed = 0, same = 0;
            Set<String> keep = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String key = it.optString("key");
                if (key.isEmpty()) continue;
                keep.add(key);
                String hash = Integer.toHexString((it.toString() + "|" + cal).hashCode());
                JSONObject cur = m.optJSONObject(key);
                long ev = -1;
                if (cur != null) {
                    ev = cur.optLong("ev", -1);
                    if (cur.optLong("cal", -1) != cal) { // kalendar sasaran bertukar
                        cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ev), null, null);
                        ev = -1;
                    } else if (hash.equals(cur.optString("h")) && eventAlive(cr, ev)) {
                        same++;
                        continue;
                    }
                }
                ContentValues v = values(it, cal);
                if (ev > 0 && cr.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ev), v, null, null) > 0 && eventAlive(cr, ev)) {
                    updated++;
                } else {
                    Uri u = cr.insert(CalendarContract.Events.CONTENT_URI, v);
                    if (u == null) continue;
                    ev = ContentUris.parseId(u);
                    added++;
                }
                setAlarms(cr, ev, it.optJSONArray("alarms"));
                JSONObject n = new JSONObject();
                n.put("ev", ev);
                n.put("cal", cal);
                n.put("h", hash);
                m.put(key, n);
            }
            if (full) {
                List<String> drop = new ArrayList<>();
                Iterator<String> ks = m.keys();
                while (ks.hasNext()) {
                    String k = ks.next();
                    if (!keep.contains(k)) drop.add(k);
                }
                for (String k : drop) {
                    JSONObject cur = m.optJSONObject(k);
                    if (cur != null) cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, cur.optLong("ev")), null, null);
                    m.remove(k);
                    removed++;
                }
            }
            Prefs.putNow(c, "cal_map", m.toString());
            Prefs.put(c, "cal_last", String.valueOf(System.currentTimeMillis()));
            Prefs.put(c, "cal_err", "");
            res.put("ok", true);
            res.put("added", added);
            res.put("updated", updated);
            res.put("removed", removed);
            res.put("same", same);
            res.put("calendar", cal);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            Prefs.put(c, "cal_err", msg);
            try {
                res.put("ok", false);
                res.put("error", msg);
            } catch (Exception ignored) { }
        }
        return res;
    }

    private static boolean eventAlive(ContentResolver cr, long ev) {
        if (ev <= 0) return false;
        try (Cursor q = cr.query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ev),
                new String[]{CalendarContract.Events._ID, CalendarContract.Events.DELETED}, null, null, null)) {
            return q != null && q.moveToNext() && q.getInt(1) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Buang semua acara Status Kerja dari kalendar (bila dimatikan). */
    public static synchronized JSONObject clear(Context c) {
        JSONObject res = new JSONObject();
        try {
            if (hasPerm(c)) {
                ContentResolver cr = c.getContentResolver();
                JSONObject m = map(c);
                Iterator<String> ks = m.keys();
                int n = 0;
                while (ks.hasNext()) {
                    JSONObject cur = m.optJSONObject(ks.next());
                    if (cur != null) n += cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, cur.optLong("ev")), null, null);
                }
                res.put("removed", n);
            }
            Prefs.putNow(c, "cal_map", "{}");
            res.put("ok", true);
        } catch (Exception e) {
            try { res.put("ok", false); res.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) { }
        }
        return res;
    }

    /** Dipanggil oleh imbasan emel latar: masukkan mesyuarat baru terus ke kalendar. */
    public static void addFromEmail(Context c, JSONArray found) {
        if (!Prefs.bool(c, "cal_on", false) || !hasPerm(c)) return;
        try {
            JSONArray items = new JSONArray();
            JSONObject m = map(c);
            ContentResolver cr = c.getContentResolver();
            Set<String> skip = ReminderScheduler.skipIds(c);
            for (int i = 0; i < found.length(); i++) {
                JSONObject f = found.getJSONObject(i);
                String key = f.optString("id");
                if (skip.contains(key)) continue; // "Tidak Terlibat"
                if (f.optBoolean("cancelled", false)) {
                    JSONObject cur = m.optJSONObject(key);
                    if (cur != null) {
                        cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, cur.optLong("ev")), null, null);
                        m.remove(key);
                    }
                    continue;
                }
                long s = ReminderScheduler.meetingAt(f.optString("date"), f.optString("start_time"));
                if (s <= 0) continue;
                long e = ReminderScheduler.meetingAt(f.optString("date"), f.optString("end_time"));
                JSONObject it = new JSONObject();
                it.put("key", key);
                it.put("title", f.optString("title"));
                it.put("start", s);
                it.put("end", f.optString("end_time").isEmpty() || e <= s ? s + 3600_000L : e);
                it.put("location", f.optString("location"));
                it.put("desc", f.optString("notes") + "\n\n— Status Kerja (dari emel)");
                if (Prefs.bool(c, "cal_alarm", false)) it.put("alarms", new JSONArray().put(1440).put(300));
                items.put(it);
            }
            Prefs.putNow(c, "cal_map", m.toString());
            if (items.length() > 0) sync(c, items, false);
        } catch (Exception ignored) { }
    }
}
