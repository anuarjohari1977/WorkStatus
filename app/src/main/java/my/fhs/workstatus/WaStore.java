package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mesej WhatsApp daripada GROUP YANG DIPILIH sahaja (diterima melalui notifikasi, atau import
 * "Eksport sembang"), untuk mengesan mesyuarat. Mesej group lain tidak disimpan.
 *   wa_msgs.json = [{g, s, t, ts, a}]  (g=group, s=pengirim, t=teks, a=sudah dianalisis)
 *   prefs wa_groups = ["Nama group", ...]   (dipilih pengguna)
 *   prefs wa_seen   = {"Nama group": tsTerakhir}  (group yang pernah muncul dalam notifikasi — untuk dipilih)
 */
public final class WaStore {
    private WaStore() {}

    private static final int MAX = 12000;
    private static final long KEEP_MS = 75L * 24 * 3600_000L;
    static final Pattern MEETING_HINT = Pattern.compile(
            "(?i)\\b(mesyuarat|meeting|mtg|peringatan|reminder|review|pelarasan|taklimat|bengkel|workshop|perbincangan|perjumpaan|jumpa|sesi|briefing|discussion|"
                    + "teams|zoom|webex|google meet|meet\\.google|pautan|link|jemputan|invite|agenda|minit|esok|lusa|pagi|petang|"
                    + "jam|pukul|pkl|\\d{1,2}[.:]\\d{2}|\\d{1,2}\\s?(am|pm|pg|ptg)|isnin|selasa|rabu|khamis|jumaat|sabtu|ahad|"
                    + "monday|tuesday|wednesday|thursday|friday|tarikh|ditunda|dibatalkan|postpone|cancel)\\b");

    private static File file(Context c) { return new File(c.getFilesDir(), "wa_msgs.json"); }

    static synchronized JSONArray load(Context c) {
        try (FileInputStream in = new FileInputStream(file(c))) {
            byte[] b = new byte[(int) file(c).length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new JSONArray(new String(b, 0, off, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static synchronized void save(Context c, JSONArray a) {
        try (FileOutputStream o = new FileOutputStream(file(c))) {
            o.write(a.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    public static Set<String> selected(Context c) {
        Set<String> s = new HashSet<>();
        JSONArray a = Prefs.arr(c, "wa_groups");
        for (int i = 0; i < a.length(); i++) s.add(norm(a.optString(i)));
        return s;
    }

    static String norm(String g) {
        return String.valueOf(g).replaceAll("\\s*\\(\\d+ (mesej|messages?)\\)\\s*$", "").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /** Rekod nama group yang muncul (supaya boleh dipilih dalam Tetapan). */
    public static synchronized void seen(Context c, String group) {
        try {
            JSONObject o = new JSONObject(Prefs.get(c, "wa_seen", "{}"));
            String g = group.replaceAll("\\s*\\(\\d+ (mesej|messages?)\\)\\s*$", "").trim();
            if (g.isEmpty()) return;
            o.put(g, System.currentTimeMillis());
            Prefs.put(c, "wa_seen", o.toString());
            autoSelect(c, g);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ pilih group secara automatik

    /** Kata kunci lalai bagi group kerja (ditambah dengan nama projek dalam app & kata kunci pengguna). */
    static final String DEFAULT_KW = "ifos, jps, fhsb, faradisse, kpm, moe, pmo, management, projek, project, team, internal, "
            + "drc, rtu, infra, deployment, mesyuarat, meeting, teknikal, technical, operasi, ops, helpdesk, isd, eco-i, ecoi";

    private static Set<String> normSet(JSONArray a) {
        Set<String> s = new HashSet<>();
        for (int i = 0; i < a.length(); i++) s.add(norm(a.optString(i)));
        return s;
    }

    /** Senarai kata kunci aktif: lalai + pengguna (wa_auto_kw) + nama projek dalam app (wa_proj_kw). */
    static List<String> keywords(Context c) {
        List<String> out = new ArrayList<>();
        String user = Prefs.get(c, "wa_auto_kw", "");
        String base = user.trim().isEmpty() ? DEFAULT_KW : user;
        for (String k : base.split("[,;\\n]")) { k = k.trim().toLowerCase(Locale.ROOT); if (!k.isEmpty()) out.add(k); }
        JSONArray pk = Prefs.arr(c, "wa_proj_kw");
        for (int i = 0; i < pk.length(); i++) {
            String k = pk.optString(i).trim().toLowerCase(Locale.ROOT);
            if (k.length() >= 3 && !k.startsWith("(")) out.add(k);
        }
        return out;
    }

    static boolean matchesWork(Context c, String group) {
        String g = norm(group);
        for (String k : keywords(c)) {
            if (k.length() <= 3) {
                if (java.util.regex.Pattern.compile("(^|[^\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(k) + "($|[^\\p{L}\\p{N}])").matcher(g).find()) return true;
            } else if (g.contains(k)) return true;
        }
        return false;
    }

    /**
     * Mod wa_auto_mode: "kerja" (lalai) = pilih group yang namanya padan kata kunci kerja / nama projek,
     * "semua" = pilih semua group, "manual" = tidak memilih sendiri.
     * Group yang pengguna nyahtanda (wa_blocked) tidak dipilih semula.
     */
    public static synchronized boolean autoSelect(Context c, String group) {
        try {
            String mode = Prefs.get(c, "wa_auto_mode", "kerja");
            if ("manual".equals(mode)) return false;
            String ng = norm(group);
            if (ng.isEmpty() || selected(c).contains(ng)) return false;
            if (normSet(Prefs.arr(c, "wa_blocked")).contains(ng)) return false;
            if (!"semua".equals(mode) && !matchesWork(c, group)) return false;
            JSONArray sel = Prefs.arr(c, "wa_groups");
            sel.put(group.trim());
            Prefs.putNow(c, "wa_groups", sel.toString());
            JSONArray news = Prefs.arr(c, "wa_auto_new");
            news.put(group.trim());
            Prefs.put(c, "wa_auto_new", news.toString());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Pilih semula semua group yang pernah dilihat ikut mod semasa. Pulangkan bilangan group baharu dipilih. */
    public static synchronized int autoSelectSeen(Context c) {
        int n = 0;
        try {
            JSONObject o = new JSONObject(Prefs.get(c, "wa_seen", "{}"));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) if (autoSelect(c, it.next())) n++;
        } catch (Exception ignored) { }
        return n;
    }

    /** Tambah mesej (jika group dipilih). Pulangkan true jika mesej baharu. */
    public static synchronized boolean add(Context c, String group, String sender, String text, long ts) {
        List<String[]> one = new ArrayList<>();
        one.add(new String[]{sender == null ? "" : sender, text, String.valueOf(ts)});
        return addAll(c, group, one) > 0;
    }

    /** Tambah banyak mesej sekaligus (fail dibaca & ditulis sekali). Pulangkan bilangan mesej baharu. */
    public static synchronized int addAll(Context c, String group, List<String[]> items) {
        if (items.isEmpty() || !selected(c).contains(norm(group))) return 0;
        JSONArray a = load(c);
        String g = group.replaceAll("\\s*\\(\\d+ (mesej|messages?)\\)\\s*$", "").trim();
        String ng = norm(g);
        Set<String> have = new HashSet<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && norm(x.optString("g")).equals(ng)) have.add(x.optString("s") + "\u0001" + x.optString("t") + "\u0001" + (x.optLong("ts") / 180000));
        }
        int added = 0;
        for (String[] it : items) {
            String text = it[1];
            if (text == null || text.trim().isEmpty()) continue;
            long ts = Long.parseLong(it[2]);
            long slot = ts / 180000;
            String k0 = it[0] + "\u0001" + text + "\u0001";
            if (have.contains(k0 + slot) || have.contains(k0 + (slot - 1)) || have.contains(k0 + (slot + 1))) continue;
            have.add(k0 + slot);
            try {
                JSONObject m = new JSONObject();
                m.put("g", g);
                m.put("s", it[0]);
                m.put("t", text);
                m.put("ts", ts);
                a.put(m);
                added++;
            } catch (Exception ignored) { }
        }
        if (added == 0) return 0;
        long keep = System.currentTimeMillis() - KEEP_MS;
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, a.length() - MAX); i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && x.optLong("ts") >= keep) out.put(x);
        }
        save(c, out);
        return added;
    }

    // ------------------------------------------------------------------ analisis mesyuarat (Claude)

    private static final Map<String, Long> scheduled = new HashMap<>();

    /** Tunggu 45 saat (mesej berturut-turut), kemudian analisis group itu. */
    public static void schedule(Context c, String group) {
        final Context app = c.getApplicationContext();
        final String g = norm(group);
        synchronized (scheduled) {
            if (scheduled.containsKey(g)) return;
            scheduled.put(g, System.currentTimeMillis());
        }
        new Thread(() -> {
            try { Thread.sleep(45000); } catch (InterruptedException ignored) { }
            synchronized (scheduled) { scheduled.remove(g); }
            try { analyze(app, g); } catch (Throwable ignored) { }
        }).start();
    }

    /** Analisis semua group dipilih yang ada mesej baharu. Pulangkan bilangan mesyuarat dikesan. */
    /** Senarai mesyuarat dalam app (dihantar oleh UI dalam prefs wa_known) supaya Claude boleh kesan pindaan/pembatalan. */
    static String knownMeetings(Context c) {
        JSONArray k = Prefs.arr(c, "wa_known");
        if (k.length() == 0) return "SENARAI MESYUARAT SEDIA ADA: (tiada)\n";
        StringBuilder sb = new StringBuilder("SENARAI MESYUARAT SEDIA ADA (id | tarikh | masa | tajuk | tempat):\n");
        for (int i = 0; i < k.length() && i < 60; i++) {
            JSONObject m = k.optJSONObject(i);
            if (m == null) continue;
            sb.append("- ").append(m.optString("id")).append(" | ").append(m.optString("date")).append(" | ")
                    .append(m.optString("time")).append(" | ").append(m.optString("title")).append(" | ")
                    .append(m.optString("location")).append('\n');
        }
        return sb.toString();
    }

    static Set<String> knownIds(Context c) {
        Set<String> s = new HashSet<>();
        JSONArray k = Prefs.arr(c, "wa_known");
        for (int i = 0; i < k.length(); i++) { JSONObject m = k.optJSONObject(i); if (m != null) s.add(m.optString("id")); }
        return s;
    }

    /** Tandakan semua mesej disimpan sebagai belum dianalisis (untuk analisis semula dengan arahan baharu). */
    public static synchronized int markAllFresh(Context c) {
        JSONArray a = load(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null) try { x.put("a", 0); } catch (Exception ignored) { }
        }
        save(c, a);
        return a.length();
    }

    public static int analyzeAll(Context c) {
        Set<String> gs = new HashSet<>();
        JSONArray a = load(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && x.optInt("a") == 0) gs.add(norm(x.optString("g")));
        }
        int n = 0;
        for (String g : gs) n += analyze(c, g);
        return n;
    }

    /** Hantar perbualan group (mesej baharu + konteks) kepada Claude untuk ekstrak mesyuarat. */
    public static synchronized int analyze(Context c, String gnorm) {
        if (!ClaudeClient.configured(c)) { Prefs.put(c, "wa_err", "Kunci Claude API belum diisi"); return 0; }
        JSONArray a = load(c);
        List<JSONObject> msgs = new ArrayList<>();
        boolean fresh = false, hint = false;
        String gname = gnorm;
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null || !norm(x.optString("g")).equals(gnorm)) continue;
            msgs.add(x);
            gname = x.optString("g");
            if (x.optInt("a") == 0) {
                fresh = true;
                if (MEETING_HINT.matcher(x.optString("t")).find()) hint = true;
            }
        }
        if (!fresh) return 0;
        int found = 0;
        if (hint) {
            // konteks: mesej baharu + sehingga 25 mesej sebelumnya dalam 5 hari
            int firstNew = msgs.size();
            for (int i = 0; i < msgs.size(); i++) if (msgs.get(i).optInt("a") == 0) { firstNew = i; break; }
            int from = Math.max(0, firstNew - 25);
            long since = msgs.get(firstNew).optLong("ts") - 5L * 24 * 3600_000L;
            SimpleDateFormat f = new SimpleDateFormat("EEE d/M/yyyy HH:mm", new Locale("ms", "MY"));
            StringBuilder tr = new StringBuilder();
            for (int i = from; i < msgs.size(); i++) {
                JSONObject x = msgs.get(i);
                if (i < firstNew && x.optLong("ts") < since) continue;
                tr.append('[').append(f.format(new java.util.Date(x.optLong("ts")))).append("] ")
                        .append(x.optString("s").isEmpty() ? "" : x.optString("s") + ": ").append(x.optString("t")).append('\n');
            }
            // perbualan panjang (cth. import 60 hari): pecah kepada bahagian ~10 ribu aksara,
            // hanya bahagian yang menyebut mesyuarat/masa dihantar ke Claude (terkini dahulu, maks 12)
            List<String> chunks = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (String line : tr.toString().split("\n")) {
                if (cur.length() + line.length() > 10000 && cur.length() > 0) { chunks.add(cur.toString()); cur.setLength(0); }
                cur.append(line).append('\n');
            }
            if (cur.length() > 0) chunks.add(cur.toString());
            List<String> todo = new ArrayList<>();
            for (int k = chunks.size() - 1; k >= 0 && todo.size() < 12; k--)
                if (MEETING_HINT.matcher(chunks.get(k)).find()) todo.add(chunks.get(k));
            try {
                JSONArray outFound = new JSONArray();
                Set<String> ids = new HashSet<>();
                for (String chunk : todo) {
                    String body = "Ini perbualan GROUP WHATSAPP (bukan emel). Masa setiap mesej dalam kurungan [ ]. "
                            + "Tarikh relatif (esok, lusa, petang ni, pagi ni, Khamis ini) dikira daripada masa mesej itu dihantar, bukan hari ini. "
                            + "Ekstrak SEMUA mesyuarat/taklimat/perjumpaan/bengkel/sesi/review kerja yang disebut (termasuk yang sudah lepas, pindaan & pembatalan); "
                            + "abaikan perbualan biasa.\n"
                            + "PERATURAN:\n"
                            + "- Satu mesej boleh ada BEBERAPA mesyuarat (cth. 'PERINGATAN ESOK – 17 DIS' diikuti 1️⃣ ... 2️⃣ ...): pulangkan setiap satu berasingan; "
                            + "tarikh dalam tajuk peringatan (cth. 17 DIS) terpakai kepada semua item di bawahnya.\n"
                            + "- Masa '10.00 pg – 12.00 tgh' = 10:00–12:00; '2.00 ptg – 5.00 ptg' = 14:00–17:00. Tempat selepas 📍. Senarai ▪ = agenda (masukkan dalam notes).\n"
                            + "- Jika mesej MEMBATALKAN mesyuarat (dibatalkan, cancel, tak jadi, ditunda tanpa tarikh baharu): cancelled=true.\n"
                            + "- Jika mesej MEMINDA (tarikh/masa/tempat baharu) atau membatalkan mesyuarat yang ada dalam SENARAI MESYUARAT SEDIA ADA di bawah, "
                            + "isi \"update_of\" dengan id mesyuarat itu dan berikan butiran TERKINI (tarikh/masa baharu). Jika mesyuarat baharu, update_of=\"\".\n"
                            + "- Setiap objek mesyuarat MESTI ada medan tambahan \"update_of\".\n"
                            + knownMeetings(c) + "\n" + chunk;
                    JSONArray ms = ClaudeClient.extractMeetings(c, "Group WhatsApp: " + gname, "WhatsApp", "", body);
                    String preview = chatHtml(gname, chunk);
                    for (int i = 0; i < ms.length(); i++) {
                        JSONObject mt = ms.getJSONObject(i);
                        String upd = mt.optString("update_of", "").trim();
                        mt.put("email_ref", "wa:" + gnorm);
                        mt.put("email_subject", "WhatsApp: " + gname);
                        mt.put("email_from", "WhatsApp");
                        mt.put("wa_group", gname);
                        mt.put("id", !upd.isEmpty() && knownIds(c).contains(upd) ? upd : ReminderScheduler.emailMeetingId(mt));
                        if (!ids.add(mt.optString("id"))) continue;
                        EmailStore.save(c, mt.optString("id"), "html", preview);
                        outFound.put(mt);
                    }
                }
                if (outFound.length() > 0) {
                    EmailScanner.addPending(c, outFound);
                    CalendarSync.addFromEmail(c, outFound);
                    ReminderScheduler.addMeetings(c, outFound);
                    found = outFound.length();
                    Notifs.waMeeting(c, gname, outFound);
                }
                Prefs.put(c, "wa_err", "");
            } catch (Exception e) {
                Prefs.put(c, "wa_err", String.valueOf(e.getMessage()));
                return 0; // cuba lagi kemudian (mesej kekal belum dianalisis)
            }
        }
        // tanda dianalisis
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && norm(x.optString("g")).equals(gnorm)) try { x.put("a", 1); } catch (Exception ignored) { }
        }
        save(c, a);
        Prefs.put(c, "wa_last", String.valueOf(System.currentTimeMillis()));
        if (found > 0) Prefs.put(c, "wa_found", String.valueOf(Prefs.integer(c, "wa_found", 0) + found));
        return found;
    }

    /** Salinan perbualan (gaya WhatsApp) untuk panel kanan paparan mesyuarat. */
    static String chatHtml(String group, String transcript) {
        StringBuilder sb = new StringBuilder("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>"
                + "body{margin:0;background:#ECE5DD;font-family:Roboto,Arial,sans-serif;font-size:14px;color:#111}"
                + ".hd{background:#075E54;color:#fff;padding:12px 14px;font-weight:600}.hd small{display:block;font-weight:400;opacity:.8}"
                + ".m{background:#fff;margin:8px 12px;padding:6px 10px 8px;border-radius:8px;max-width:88%;box-shadow:0 1px 1px rgba(0,0,0,.12);white-space:pre-wrap}"
                + ".m b{color:#128C7E;font-size:12.5px;display:block}.m i{display:block;text-align:right;color:#999;font-size:11px;font-style:normal}"
                + "</style></head><body><div class=\"hd\">" + esc(group) + "<small>Group WhatsApp</small></div>");
        Pattern p = Pattern.compile("^\\[([^\\]]+)\\] (?:([^:]{1,60}): )?(.*)$");
        for (String line : transcript.split("\n")) {
            Matcher m = p.matcher(line);
            if (!m.find()) continue;
            sb.append("<div class=\"m\">").append(m.group(2) == null ? "" : "<b>" + esc(m.group(2)) + "</b>")
                    .append(esc(m.group(3))).append("<i>").append(esc(m.group(1))).append("</i></div>");
        }
        return sb.append("</body></html>").toString();
    }

    private static String esc(String s) {
        return String.valueOf(s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ------------------------------------------------------------------ import "Eksport sembang"

    private static final Pattern EXPORT_LINE = Pattern.compile(
            "^\\u200E?\\[?(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{2,4}),?\\s+(\\d{1,2})[:.](\\d{2})(?:[:.]\\d{2})?\\s*([AaPp]\\.?\\s?[Mm]\\.?)?\\]?\\s*(?:-|–)?\\s*([^:]{1,80}?):\\s(.*)$");

    /**
     * Import fail .txt "Eksport sembang" WhatsApp (group ditambah ke senarai dipilih).
     * Hanya mesej 60 hari terakhir. Pulangkan {group, imported}.
     */
    public static synchronized JSONObject importExport(Context c, String group, String text) {
        JSONObject r = new JSONObject();
        try {
            String g = group == null ? "" : group.replaceAll("(?i)^(whatsapp chat (with|-)|sembang whatsapp dengan)\\s*", "").replaceAll("(?i)\\.(txt|zip)$", "").trim();
            if (g.isEmpty()) g = "WhatsApp";
            JSONArray sel = Prefs.arr(c, "wa_groups");
            if (!selected(c).contains(norm(g))) { sel.put(g); Prefs.put(c, "wa_groups", sel.toString()); }
            seen(c, g);
            String[] lines = text.replace("\r", "").split("\n");
            // dd/mm atau mm/dd?
            boolean dayFirst = true;
            for (String l : lines) {
                Matcher m = EXPORT_LINE.matcher(l);
                if (m.find()) {
                    if (Integer.parseInt(m.group(2)) > 12) { dayFirst = false; break; }
                    if (Integer.parseInt(m.group(1)) > 12) { dayFirst = true; break; }
                }
            }
            long since = System.currentTimeMillis() - 60L * 24 * 3600_000L;
            List<String[]> items = new ArrayList<>();
            String curS = null, curT = null;
            long curTs = 0;
            for (String l : lines) {
                Matcher m = EXPORT_LINE.matcher(l);
                if (m.find()) {
                    if (curT != null && curTs >= since) items.add(new String[]{curS, curT, String.valueOf(curTs)});
                    int d = Integer.parseInt(dayFirst ? m.group(1) : m.group(2)), mo = Integer.parseInt(dayFirst ? m.group(2) : m.group(1));
                    int y = Integer.parseInt(m.group(3));
                    if (y < 100) y += 2000;
                    int h = Integer.parseInt(m.group(4)), mi = Integer.parseInt(m.group(5));
                    String ap = m.group(6) == null ? "" : m.group(6).toLowerCase(Locale.ROOT).replace(".", "").replace(" ", "");
                    if (ap.equals("pm") && h < 12) h += 12;
                    if (ap.equals("am") && h == 12) h = 0;
                    Calendar cal = Calendar.getInstance();
                    cal.set(y, mo - 1, d, h, mi, 0);
                    curTs = cal.getTimeInMillis();
                    curS = m.group(7).trim();
                    curT = m.group(8);
                } else if (curT != null && !l.trim().isEmpty()) {
                    curT += "\n" + l;
                }
            }
            if (curT != null && curTs >= since) items.add(new String[]{curS, curT, String.valueOf(curTs)});
            int n = addAll(c, g, items);
            r.put("group", g);
            r.put("imported", n);
        } catch (Exception e) {
            try { r.put("error", e.getMessage()); } catch (Exception ignored) { }
        }
        return r;
    }

    /** Import fail eksport (bait .txt atau .zip berisi .txt). */
    public static JSONObject importBytes(Context c, String name, byte[] data) throws Exception {
        String text = null, nm = name == null ? "" : name;
        if (data.length > 1 && data[0] == 'P' && data[1] == 'K') {
            try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
                java.util.zip.ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    if (!e.getName().toLowerCase(Locale.ROOT).endsWith(".txt")) continue;
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = z.read(buf)) > 0) bo.write(buf, 0, n);
                    text = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                    if (nm.isEmpty() || nm.toLowerCase(Locale.ROOT).endsWith(".zip")) nm = e.getName();
                    break;
                }
            }
        } else text = new String(data, StandardCharsets.UTF_8);
        if (text == null) throw new Exception("Fail tidak mengandungi sembang WhatsApp (.txt)");
        return importExport(c, nm, text);
    }
}
