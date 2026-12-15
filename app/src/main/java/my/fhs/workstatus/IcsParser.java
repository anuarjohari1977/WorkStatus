package my.fhs.workstatus;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Penghurai jemputan kalendar iCalendar (.ics) — Outlook/Teams/Gmail/Zoom.
 * Menghasilkan mesyuarat dengan UID tetap supaya pindaan (reschedule) mengemas kini rekod sama
 * dan METHOD:CANCEL / STATUS:CANCELLED membatalkannya.
 */
public final class IcsParser {
    private IcsParser() {}

    public static final class Event {
        public String uid = "", summary = "", location = "", description = "", organizer = "", method = "", status = "", rrule = "";
        public int sequence = 0;
        public long start = 0, end = 0;
        public boolean allDay = false;

        public boolean cancelled() {
            return "CANCEL".equalsIgnoreCase(method) || "CANCELLED".equalsIgnoreCase(status);
        }
    }

    /** Pemetaan nama zon waktu Windows (Outlook) yang biasa di rantau ini. */
    private static final Map<String, String> WIN_TZ = new HashMap<>();
    static {
        WIN_TZ.put("singapore standard time", "Asia/Singapore");
        WIN_TZ.put("malay peninsula standard time", "Asia/Kuala_Lumpur");
        WIN_TZ.put("china standard time", "Asia/Shanghai");
        WIN_TZ.put("w. australia standard time", "Australia/Perth");
        WIN_TZ.put("taipei standard time", "Asia/Taipei");
        WIN_TZ.put("se asia standard time", "Asia/Bangkok");
        WIN_TZ.put("tokyo standard time", "Asia/Tokyo");
        WIN_TZ.put("korea standard time", "Asia/Seoul");
        WIN_TZ.put("india standard time", "Asia/Kolkata");
        WIN_TZ.put("arabian standard time", "Asia/Dubai");
        WIN_TZ.put("gmt standard time", "Europe/London");
        WIN_TZ.put("utc", "UTC");
        WIN_TZ.put("coordinated universal time", "UTC");
        WIN_TZ.put("pacific standard time", "America/Los_Angeles");
        WIN_TZ.put("eastern standard time", "America/New_York");
    }

    public static List<Event> parse(String ics) {
        List<Event> out = new ArrayList<>();
        if (ics == null || !ics.contains("BEGIN:VCALENDAR")) return out;
        // buka baris berlipat (RFC 5545: baris sambungan bermula dengan ruang/tab)
        String unfolded = ics.replace("\r\n", "\n").replaceAll("\n[ \t]", "");
        String[] lines = unfolded.split("\n");

        String method = "";
        Map<String, Integer> tzOffsets = new HashMap<>(); // TZID -> offset ms (dari VTIMEZONE)
        String curTzid = null;
        boolean inStandard = false;
        Event ev = null;
        Map<String, String> evParams = new HashMap<>();

        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            int colon = indexOfValueColon(line);
            if (colon < 0) continue;
            String left = line.substring(0, colon);
            String value = line.substring(colon + 1);
            String name = left.contains(";") ? left.substring(0, left.indexOf(';')) : left;
            String params = left.contains(";") ? left.substring(left.indexOf(';') + 1) : "";
            name = name.toUpperCase(Locale.ROOT);

            if (name.equals("BEGIN")) {
                String v = value.toUpperCase(Locale.ROOT);
                if (v.equals("VEVENT")) { ev = new Event(); ev.method = method; evParams.clear(); }
                else if (v.equals("STANDARD")) inStandard = true;
                continue;
            }
            if (name.equals("END")) {
                String v = value.toUpperCase(Locale.ROOT);
                if (v.equals("VEVENT") && ev != null) {
                    ev.start = toMillis(evParams.get("DTSTART"), evParams.get("DTSTART_P"), tzOffsets);
                    ev.end = toMillis(evParams.get("DTEND"), evParams.get("DTEND_P"), tzOffsets);
                    ev.allDay = String.valueOf(evParams.get("DTSTART_P")).toUpperCase(Locale.ROOT).contains("VALUE=DATE")
                            || String.valueOf(evParams.get("DTSTART")).matches("\\d{8}");
                    if (!ev.rrule.isEmpty() && ev.start > 0) nextOccurrence(ev);
                    if (ev.start > 0) out.add(ev);
                    ev = null;
                } else if (v.equals("STANDARD")) inStandard = false;
                else if (v.equals("VTIMEZONE")) curTzid = null;
                continue;
            }
            if (ev == null) {
                if (name.equals("METHOD")) method = value.trim();
                else if (name.equals("TZID")) curTzid = value.trim();
                else if (name.equals("TZOFFSETTO") && inStandard && curTzid != null) {
                    Integer off = parseOffset(value.trim());
                    if (off != null) tzOffsets.put(curTzid.toLowerCase(Locale.ROOT), off);
                }
                continue;
            }
            switch (name) {
                case "UID": ev.uid = value.trim(); break;
                case "SUMMARY": ev.summary = unescape(value); break;
                case "LOCATION": ev.location = unescape(value); break;
                case "DESCRIPTION": ev.description = unescape(value); break;
                case "STATUS": ev.status = value.trim(); break;
                case "RRULE": ev.rrule = value.trim(); break;
                case "SEQUENCE":
                    try { ev.sequence = Integer.parseInt(value.trim()); } catch (Exception ignored) { }
                    break;
                case "ORGANIZER": {
                    Matcher cn = Pattern.compile("CN=\"?([^\";:]+)\"?", Pattern.CASE_INSENSITIVE).matcher(params);
                    ev.organizer = cn.find() ? cn.group(1).trim() : value.replaceFirst("(?i)^mailto:", "").trim();
                    break;
                }
                case "DTSTART": evParams.put("DTSTART", value.trim()); evParams.put("DTSTART_P", params); break;
                case "DTEND": evParams.put("DTEND", value.trim()); evParams.put("DTEND_P", params); break;
                case "X-MICROSOFT-SKYPETEAMSMEETINGURL":
                    if (ev.location.isEmpty()) ev.location = value.trim();
                    break;
                default: break;
            }
        }
        return out;
    }

    /** Titik bertindih pertama yang bukan dalam parameter berpetik (cth. CN="A:B"). */
    private static int indexOfValueColon(String line) {
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') q = !q;
            else if (ch == ':' && !q) return i;
        }
        return -1;
    }

    private static String unescape(String v) {
        return v.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\").trim();
    }

    private static Integer parseOffset(String s) {
        Matcher m = Pattern.compile("([+-])(\\d{2})(\\d{2})").matcher(s);
        if (!m.find()) return null;
        int ms = (Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3))) * 60_000;
        return m.group(1).equals("-") ? -ms : ms;
    }

    private static long toMillis(String v, String params, Map<String, Integer> tzOffsets) {
        if (v == null || v.isEmpty()) return 0;
        try {
            if (v.matches("\\d{8}")) { // seharian
                SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
                f.setTimeZone(TimeZone.getDefault());
                Date d = f.parse(v);
                return d == null ? 0 : d.getTime() + 9 * 3600_000L; // anggap 09:00
            }
            String base = v.replace("Z", "");
            if (base.length() == 13) base = base + "00"; // tanpa saat
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT);
            if (v.endsWith("Z")) {
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(base);
                return d == null ? 0 : d.getTime();
            }
            String tzid = null;
            Matcher m = Pattern.compile("TZID=\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE).matcher(params == null ? "" : params);
            if (m.find()) tzid = m.group(1).trim();
            TimeZone tz = resolveTz(tzid);
            if (tz != null) {
                f.setTimeZone(tz);
                Date d = f.parse(base);
                return d == null ? 0 : d.getTime();
            }
            Integer off = tzid == null ? null : tzOffsets.get(tzid.toLowerCase(Locale.ROOT));
            if (off != null) {
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(base);
                return d == null ? 0 : d.getTime() - off;
            }
            f.setTimeZone(TimeZone.getDefault()); // masa terapung -> zon peranti
            Date d = f.parse(base);
            return d == null ? 0 : d.getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static TimeZone resolveTz(String tzid) {
        if (tzid == null || tzid.isEmpty()) return null;
        String win = WIN_TZ.get(tzid.toLowerCase(Locale.ROOT));
        if (win != null) return TimeZone.getTimeZone(win);
        if (tzid.contains("/")) {
            TimeZone tz = TimeZone.getTimeZone(tzid);
            if (!tz.getID().equals("GMT") || tzid.equalsIgnoreCase("GMT")) return tz;
        }
        String lc = tzid.toLowerCase(Locale.ROOT);
        if (lc.contains("kuala") || lc.contains("malay") || lc.contains("+08") || lc.contains("singapore")) return TimeZone.getTimeZone("Asia/Kuala_Lumpur");
        return null;
    }

    /** Mesyuarat berulang (DAILY/WEEKLY/MONTHLY): pilih kejadian seterusnya yang belum berlalu. */
    private static void nextOccurrence(Event ev) {
        Matcher fm = Pattern.compile("FREQ=(DAILY|WEEKLY|MONTHLY)", Pattern.CASE_INSENSITIVE).matcher(ev.rrule);
        if (!fm.find()) return;
        int iv = 1;
        Matcher im = Pattern.compile("INTERVAL=(\\d+)").matcher(ev.rrule);
        if (im.find()) iv = Math.max(1, Integer.parseInt(im.group(1)));
        long dur = ev.end > ev.start ? ev.end - ev.start : 3600_000L;
        long until = Long.MAX_VALUE;
        Matcher um = Pattern.compile("UNTIL=(\\d{8})").matcher(ev.rrule);
        if (um.find()) {
            try {
                Date d = new SimpleDateFormat("yyyyMMdd", Locale.ROOT).parse(um.group(1));
                if (d != null) until = d.getTime() + 24 * 3600_000L;
            } catch (Exception ignored) { }
        }
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ev.start);
        long now = System.currentTimeMillis();
        int field = fm.group(1).equalsIgnoreCase("DAILY") ? Calendar.DAY_OF_YEAR
                : fm.group(1).equalsIgnoreCase("WEEKLY") ? Calendar.WEEK_OF_YEAR : Calendar.MONTH;
        int guard = 0;
        while (c.getTimeInMillis() + dur < now && guard++ < 1000) c.add(field, iv);
        if (c.getTimeInMillis() <= until) {
            ev.start = c.getTimeInMillis();
            ev.end = ev.start + dur;
        }
    }

    /** Tukar kepada format mesyuarat app. */
    public static JSONObject toMeeting(Event e) throws Exception {
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.ROOT);
        JSONObject m = new JSONObject();
        m.put("ics_uid", e.uid);
        m.put("ics_seq", e.sequence);
        m.put("title", e.summary.isEmpty() ? "Mesyuarat" : e.summary);
        m.put("date", d.format(new Date(e.start)));
        m.put("start_time", e.allDay ? "" : t.format(new Date(e.start)));
        m.put("end_time", e.allDay || e.end <= e.start ? "" : t.format(new Date(e.end)));
        m.put("location", e.location);
        m.put("organizer", e.organizer);
        m.put("notes", e.description.length() > 1500 ? e.description.substring(0, 1500) + "…" : e.description);
        m.put("cancelled", e.cancelled());
        m.put("recurring", !e.rrule.isEmpty());
        m.put("project", "");
        return m;
    }

    public static String stableId(String uid) {
        long h = 1125899906842597L;
        for (int i = 0; i < uid.length(); i++) h = 31 * h + uid.charAt(i);
        return "ics" + Long.toHexString(h);
    }
}
