package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Imbas peti masuk melalui IMAP (SSL), tapis emel berkaitan mesyuarat dan guna Claude API
 * untuk ekstrak tarikh/masa. Hasil disimpan dalam "pending_meetings" dan peringatan terus dijadualkan.
 */
public final class EmailScanner {
    private EmailScanner() {}

    private static final Pattern KEYWORDS = Pattern.compile(
            "mesyuarat|meeting|perbincangan|taklimat|bengkel|workshop|perjumpaan|jemputan|invitation|invite|"
                    + "teams\\.microsoft|zoom\\.us|webex|meet\\.google|BEGIN:VCALENDAR|agenda|minit|sesi|discussion|kick.?off|"
                    + "dijadualkan|scheduled|ditangguhkan|dibatalkan|cancelled|postponed|reschedul",
            Pattern.CASE_INSENSITIVE);

    public static boolean configured(Context c) {
        return !Prefs.get(c, "imap_host", "").trim().isEmpty()
                && !Prefs.get(c, "imap_user", "").trim().isEmpty()
                && !Prefs.get(c, "imap_pass", "").isEmpty();
    }

    public static synchronized JSONObject scan(Context c) {
        JSONObject res = new JSONObject();
        try {
            if (!configured(c)) throw new Exception("Tetapan emel (IMAP) belum lengkap");
            boolean useClaude = ClaudeClient.configured(c);
            String claudeErr = null;
            String host = Prefs.get(c, "imap_host", "").trim();
            int port = Prefs.integer(c, "imap_port", 993);
            String user = Prefs.get(c, "imap_user", "").trim();
            String pass = Prefs.get(c, "imap_pass", "");
            String folderSetting = Prefs.get(c, "imap_folder", "*").trim(); // "*" = semua folder emel masuk
            int days = Math.max(1, Prefs.integer(c, "imap_days", 180)); // tab Emel: semua emel masuk 6 bulan
            int maxPerRun = 2500; // imbasan pertama 6 bulan: ribuan emel (kemajuan dipapar)

            JSONArray seenArr = Prefs.arr(c, "imap_seen");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < seenArr.length(); i++) seen.add(seenArr.optString(i));

            Imap imap = new Imap(host, port);
            JSONArray found = new JSONArray();
            int scanned = 0, candidates = 0, invites = 0, newMails = 0;
            try {
                imap.cmd("LOGIN " + q(user) + " " + q(pass));
                Calendar cal = Calendar.getInstance();
                cal.add(Calendar.DAY_OF_YEAR, -days);
                String since = new SimpleDateFormat("d-MMM-yyyy", Locale.ENGLISH).format(cal.getTime());
                long oldLimit = System.currentTimeMillis() - 21L * 24 * 3600_000L; // Claude cari mesyuarat hanya 21 hari terkini
                Calendar cal30 = Calendar.getInstance();
                cal30.add(Calendar.DAY_OF_YEAR, -30);
                String since30 = new SimpleDateFormat("d-MMM-yyyy", Locale.ENGLISH).format(cal30.getTime());
                long recentFrom = cal30.getTimeInMillis();
                JSONArray fstats = new JSONArray();
                MailStore.beginBatch(c);
                // rancang: semua folder emel masuk, emel terbaru yang belum diimbas dahulu
                List<Plan> plan = new ArrayList<>();
                int budget = maxPerRun;
                for (String fo : resolveFolders(imap, folderSetting)) {
                    if (budget <= 0) break;
                    Resp sel;
                    try { sel = imap.cmd("SELECT " + q(fo)); } catch (Exception e) { continue; }
                    Plan pl = new Plan();
                    pl.folder = fo;
                    for (String l : sel.lines) {
                        Matcher mv = Pattern.compile("UIDVALIDITY (\\d+)").matcher(l);
                        if (mv.find()) pl.uv = mv.group(1);
                    }
                    Resp sr;
                    try { sr = imap.cmd("UID SEARCH SINCE " + since); } catch (Exception e) { continue; }
                    List<String> uids = new ArrayList<>();
                    for (String l : sr.lines) {
                        if (l.startsWith("* SEARCH")) {
                            for (String t : l.substring(8).trim().split("\\s+")) if (!t.isEmpty()) uids.add(t);
                        }
                    }
                    // emel 30 hari terkini: muat turun penuh; lebih lama: lebih ringan
                    if (days > 30) {
                        try {
                            Resp r30 = imap.cmd("UID SEARCH SINCE " + since30);
                            for (String l : r30.lines) if (l.startsWith("* SEARCH"))
                                for (String t : l.substring(8).trim().split("\\s+")) if (!t.isEmpty()) pl.recent.add(t);
                        } catch (Exception ignored) { }
                    }
                    try {
                        JSONObject fs = new JSONObject();
                        fs.put("f", fo);
                        fs.put("n", uids.size());
                        fstats.put(fs);
                    } catch (Exception ignored) { }
                    // proses dari LAMA ke BARU supaya pindaan jemputan (SEQUENCE lebih tinggi) menimpa versi lama
                    for (int i = uids.size() - 1; i >= 0 && budget > 0; i--) {
                        String key = fo + ":" + pl.uv + ":" + uids.get(i);
                        if (!seen.contains(key)) { pl.uids.add(0, uids.get(i)); budget--; }
                    }
                    if (!pl.uids.isEmpty()) plan.add(pl);
                }
                int totalTodo = 0;
                for (Plan pl : plan) totalTodo += pl.uids.size();
                for (Plan pl : plan) {
                String folder = pl.folder, uidValidity = pl.uv;
                try { imap.cmd("SELECT " + q(folder)); } catch (Exception e) { continue; }
                List<String> todo = pl.uids;
                for (String uid : todo) {
                    String key = folder + ":" + uidValidity + ":" + uid;
                    boolean recent = days <= 30 || pl.recent.contains(uid);
                    Resp fr = imap.cmd("UID FETCH " + uid + " (FLAGS BODY.PEEK[]<0." + (recent ? 250000 : 80000) + ">)");
                    scanned++;
                    Prefs.put(c, "scan_prog", scanned + "/" + totalTodo);
                    String raw = fr.literals.isEmpty() ? "" : new String(fr.literals.get(0), StandardCharsets.ISO_8859_1);
                    MimeUtil.Msg msg = MimeUtil.parse(raw);
                    if (!recent && MailStore.parseDate(msg.date) < recentFrom) msg.images.clear(); // jimat storan untuk emel lama
                    String ref = msg.messageId.isEmpty() ? key : msg.messageId;
                    String preview = EmailStore.buildHtml(msg); // salinan emel (tab Emel & paparan mesyuarat)
                    seen.add(key);
                    // peti masuk tab Emel (semua emel, bukan hanya mesyuarat)
                    boolean isRead = false;
                    for (String l : fr.lines) if (l.contains("\\Seen")) isRead = true;
                    MailStore.add(c, key, folder, uid, isRead, msg, msg.text(), preview);
                    newMails++;
                    if (newMails % 100 == 0) { // simpan kemajuan (jika imbasan latar dihentikan sistem)
                        MailStore.checkpoint(c);
                        JSONArray ck = new JSONArray();
                        for (String sk : seen) ck.put(sk);
                        Prefs.putNow(c, "imap_seen", ck.toString());
                    }

                    // 1) Jemputan kalendar (.ics) — tepat, tidak perlu teka tarikh
                    List<IcsParser.Event> evs = IcsParser.parse(msg.calendar.toString());
                    boolean anyEvent = false;
                    for (IcsParser.Event ev : evs) {
                        if ("REPLY".equalsIgnoreCase(ev.method) || "COUNTER".equalsIgnoreCase(ev.method)) continue; // balasan peserta
                        anyEvent = true;
                        JSONObject mt = IcsParser.toMeeting(ev);
                        if (!ev.cancelled() && useClaude && claudeErr == null) {
                            try {
                                String body = MimeUtil.htmlToText(msg.plain.length() > 0 ? msg.plain.toString() : msg.html.toString());
                                mt.put("notes", ClaudeClient.summarizeAgenda(c, ev.summary, ev.description, body));
                            } catch (Exception e) {
                                claudeErr = e.getMessage(); // simpan tarikh/masa walaupun agenda gagal
                            }
                        }
                        mt.put("email_ref", ref);
                        mt.put("email_subject", msg.subject);
                        mt.put("email_from", msg.from);
                        mt.put("invite", true);
                        mt.put("id", ev.uid.isEmpty() ? ReminderScheduler.emailMeetingId(mt) : IcsParser.stableId(ev.uid));
                        if (preview == null) preview = EmailStore.buildHtml(msg);
                        EmailStore.save(c, mt.optString("id"), "html", preview);
                        found.put(mt);
                    }
                    if (anyEvent) { candidates++; invites++; continue; }
                    if (!evs.isEmpty()) continue; // hanya balasan RSVP

                    // 2) Emel biasa yang menyebut mesyuarat — Claude baca teks
                    String text = msg.text();
                    if (!KEYWORDS.matcher(msg.subject + "\n" + text).find()) continue;
                    if (MailStore.parseDate(msg.date) < oldLimit) continue; // emel lama: masuk peti masuk sahaja
                    candidates++;
                    if (!useClaude || claudeErr != null) { seen.remove(key); continue; } // cuba lagi bila Claude tersedia
                    JSONArray ms;
                    try {
                        ms = ClaudeClient.extractMeetings(c, msg.subject, msg.from, msg.date, text);
                    } catch (Exception e) {
                        seen.remove(key);
                        claudeErr = e.getMessage();
                        continue;
                    }
                    for (int i = 0; i < ms.length(); i++) {
                        JSONObject mt = ms.getJSONObject(i);
                        mt.put("email_ref", ref);
                        mt.put("email_subject", msg.subject);
                        mt.put("email_from", msg.from);
                        mt.put("id", ReminderScheduler.emailMeetingId(mt));
                        if (preview == null) preview = EmailStore.buildHtml(msg);
                        EmailStore.save(c, mt.optString("id"), "html", preview);
                        found.put(mt);
                    }
                }
                } // folder
                Prefs.put(c, "scan_folders", fstats.toString());
                try { imap.cmd("LOGOUT"); } catch (Exception ignored) { }
            } finally {
                MailStore.endBatch(c);
                imap.close();
                JSONArray keep = new JSONArray();
                List<String> all = new ArrayList<>(seen);
                for (int i = Math.max(0, all.size() - 30000); i < all.size(); i++) keep.put(all.get(i));
                Prefs.putNow(c, "imap_seen", keep.toString());
            }

            MailDb.saveNow(c);
            final Context app = c.getApplicationContext();
            new Thread(() -> {
                try {
                    JSONObject sg = ScamGuard.run(app); // emel scam -> padam kekal
                    if (sg.optInt("deleted") > 0) Prefs.put(app, "scam_new", String.valueOf(Prefs.integer(app, "scam_new", 0) + sg.optInt("deleted")));
                } catch (Throwable ignored) { }
                MailDb.syncBox(app); MailDb.cleanupBox(app); if ("1".equals(Prefs.get(app, "maildb_dirty", ""))) MailDb.syncBox(app);
            }).start(); // CSV -> Box
            EmailStore.cleanup(c, (Math.max(30, days) + 14L) * 24 * 3600_000L);
            addPending(c, found);
            CalendarSync.addFromEmail(c, found);
            ReminderScheduler.addMeetings(c, found);
            Prefs.put(c, "imap_last_scan", String.valueOf(System.currentTimeMillis()));
            Prefs.put(c, "scan_prog", "");
            String warn = !useClaude ? "Tiada kunci Claude — hanya jemputan kalendar (.ics) diproses"
                    : claudeErr != null ? "Claude API: " + claudeErr : "";
            Prefs.put(c, "imap_last_error", warn);
            res.put("ok", true);
            res.put("invites", invites);
            res.put("mails", newMails);
            if (newMails > 0) {
                try { res.put("grouped", MailStore.classify(c, false)); } catch (Exception ignored) { }
            }
            res.put("warning", warn);
            res.put("scanned", scanned);
            res.put("candidates", candidates);
            res.put("found", found.length());
            res.put("meetings", found);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            Prefs.put(c, "imap_last_error", msg);
            Prefs.put(c, "scan_prog", "");
            try {
                res.put("ok", false);
                res.put("error", msg);
            } catch (Exception ignored) { }
        }
        return res;
    }

    /**
     * Ambil SATU lampiran terus dari pelayan emel (tidak disimpan dalam tablet).
     * mailId = "folder:uidvalidity:uid", idx = kedudukan dalam senarai lampiran. meta[0]=nama, meta[1]=jenis.
     */
    public static byte[] fetchAttachment(Context c, String mailId, int idx, String[] meta) throws Exception {
        int b = mailId.lastIndexOf(':'), a = b > 0 ? mailId.lastIndexOf(':', b - 1) : -1;
        if (a <= 0) throw new Exception("ID emel tidak sah");
        String folder = mailId.substring(0, a), uid = mailId.substring(b + 1);
        Imap imap = new Imap(Prefs.get(c, "imap_host", "").trim(), Prefs.integer(c, "imap_port", 993));
        try {
            imap.cmd("LOGIN " + q(Prefs.get(c, "imap_user", "").trim()) + " " + q(Prefs.get(c, "imap_pass", "")));
            imap.cmd("EXAMINE " + q(folder));
            Resp fr = imap.cmd("UID FETCH " + uid + " (BODY.PEEK[])");
            if (fr.literals.isEmpty()) throw new Exception("Emel tidak dijumpai di pelayan (mungkin telah dipindah/dipadam)");
            MimeUtil.Msg m = new MimeUtil.Msg();
            m.wantAtt = idx;
            MimeUtil.parseInto(new String(fr.literals.get(0), StandardCharsets.ISO_8859_1), m);
            try { imap.cmd("LOGOUT"); } catch (Exception ignored) { }
            if (m.attBytes == null || idx >= m.attachments.size()) throw new Exception("Lampiran tidak dijumpai dalam emel");
            meta[0] = m.attachments.get(idx)[0];
            meta[1] = m.attachments.get(idx)[1];
            return m.attBytes;
        } finally {
            imap.close();
        }
    }

    /**
     * PADAM KEKAL emel dari pelayan (\\Deleted + EXPUNGE). id = "folder:uidvalidity:uid".
     * Keselamatan: emel hanya dipadam jika UIDVALIDITY folder masih sama (UID merujuk emel yang sama).
     * Pulangkan id yang berjaya dipadam (atau sudah tiada di pelayan).
     */
    public static synchronized Set<String> deletePermanently(Context c, List<String> ids) {
        Set<String> gone = new HashSet<>();
        Map<String, List<String[]>> byFolder = new java.util.LinkedHashMap<>();
        for (String id : ids) {
            int b = id.lastIndexOf(':'), a = b > 0 ? id.lastIndexOf(':', b - 1) : -1;
            if (a <= 0) continue;
            byFolder.computeIfAbsent(id.substring(0, a), k -> new ArrayList<>()).add(new String[]{id, id.substring(a + 1, b), id.substring(b + 1)});
        }
        if (byFolder.isEmpty()) return gone;
        Imap imap = null;
        try {
            imap = new Imap(Prefs.get(c, "imap_host", "").trim(), Prefs.integer(c, "imap_port", 993));
            imap.cmd("LOGIN " + q(Prefs.get(c, "imap_user", "").trim()) + " " + q(Prefs.get(c, "imap_pass", "")));
            boolean uidplus = false;
            try {
                for (String l : imap.cmd("CAPABILITY").lines) if (l.toUpperCase(Locale.ROOT).contains("UIDPLUS")) uidplus = true;
            } catch (Exception ignored) { }
            for (Map.Entry<String, List<String[]>> f : byFolder.entrySet()) {
                String uv = "";
                try {
                    Resp sel = imap.cmd("SELECT " + q(f.getKey()));
                    for (String l : sel.lines) {
                        Matcher mv = Pattern.compile("UIDVALIDITY (\\d+)").matcher(l);
                        if (mv.find()) uv = mv.group(1);
                    }
                } catch (Exception e) { Prefs.put(c, "scam_imap_err", "SELECT " + f.getKey() + ": " + e.getMessage()); continue; }
                if (uv.isEmpty()) { Prefs.put(c, "scam_imap_err", "Tiada UIDVALIDITY untuk " + f.getKey()); continue; }
                StringBuilder set = new StringBuilder();
                List<String> these = new ArrayList<>();
                for (String[] x : f.getValue()) {
                    if (!x[1].equals(uv)) continue; // UID sudah tidak sah: jangan sentuh
                    set.append(set.length() > 0 ? "," : "").append(x[2]);
                    these.add(x[0]);
                }
                if (set.length() == 0) continue;
                try {
                    imap.cmd("UID STORE " + set + " +FLAGS.SILENT (\\Deleted)");
                    try {
                        if (uidplus) imap.cmd("UID EXPUNGE " + set);
                        else imap.cmd("EXPUNGE");
                    } catch (Exception ex) {
                        imap.cmd("EXPUNGE"); // pelayan tanpa UID EXPUNGE
                    }
                    gone.addAll(these);
                } catch (Exception ex) {
                    Prefs.put(c, "scam_imap_err", String.valueOf(ex.getMessage()));
                }
            }
            try { imap.cmd("LOGOUT"); } catch (Exception ignored) { }
        } catch (Exception ex) {
            Prefs.put(c, "scam_imap_err", String.valueOf(ex.getMessage()));
        } finally {
            if (imap != null) try { imap.close(); } catch (Exception ignored) { }
        }
        return gone;
    }

    /** Simpan emel yang dihantar ke folder Sent (cari folder \\Sent / "Sent" / "INBOX.Sent"). */
    public static String appendToSent(Context c, String mime) throws Exception {
        String host = Prefs.get(c, "imap_host", "").trim();
        int port = Prefs.integer(c, "imap_port", 993);
        Imap imap = new Imap(host, port);
        try {
            imap.cmd("LOGIN " + q(Prefs.get(c, "imap_user", "").trim()) + " " + q(Prefs.get(c, "imap_pass", "")));
            String folder = Prefs.get(c, "imap_sent", "");
            if (folder.isEmpty()) {
                Resp lr = imap.cmd("LIST \"\" \"*\"");
                String byName = null;
                for (String l : lr.lines) {
                    Matcher m = Pattern.compile("^\\* LIST \\(([^)]*)\\) (\"[^\"]*\"|NIL) (.+)$").matcher(l);
                    if (!m.find()) continue;
                    String name = m.group(3).trim();
                    if (name.startsWith("\"") && name.endsWith("\"")) name = name.substring(1, name.length() - 1);
                    if (m.group(1).toLowerCase(Locale.ROOT).contains("\\sent")) { folder = name; break; }
                    if (byName == null && name.matches("(?i)(INBOX[./])?Sent( Items| Messages| Mail)?")) byName = name;
                }
                if (folder.isEmpty()) folder = byName != null ? byName : "Sent";
                Prefs.put(c, "imap_sent", folder);
            }
            imap.append(folder, mime.getBytes(StandardCharsets.UTF_8));
            try { imap.cmd("LOGOUT"); } catch (Exception ignored) { }
            return folder;
        } finally {
            imap.close();
        }
    }

    static void addPending(Context c, JSONArray found) throws Exception {
        if (found.length() == 0) return;
        synchronized (Prefs.LOCK) {
            JSONArray p = Prefs.arr(c, "pending_meetings");
            for (int i = 0; i < found.length(); i++) p.put(found.get(i));
            Prefs.putNow(c, "pending_meetings", p.toString());
        }
    }

    private static String q(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    static final class Plan {
        String folder, uv = "0";
        final List<String> uids = new ArrayList<>();
        final Set<String> recent = new HashSet<>();
    }

    private static final Pattern LIST_RE = Pattern.compile("^\\* LIST \\(([^)]*)\\) (\"[^\"]*\"|NIL) (.+)$");
    private static final Pattern SKIP_LEAF = Pattern.compile(
            "(sent|sent items|sent messages|sent mail|draft|drafts|trash|deleted|deleted items|deleted messages|junk|junk e-?mail|spam|bulk mail|outbox|bin|notes|calendar|contacts|tasks|journal|conversation history|sync issues.*)",
            Pattern.CASE_INSENSITIVE);

    /** "*" = INBOX + semua folder emel masuk (kecuali Sent/Drafts/Trash/Junk/Spam/Archive). Atau senarai dipisah koma. */
    static List<String> resolveFolders(Imap imap, String setting) throws IOException {
        List<String> out = new ArrayList<>();
        String st = setting == null ? "" : setting.trim();
        if (!st.isEmpty() && !st.equals("*") && !st.equalsIgnoreCase("semua") && !st.equalsIgnoreCase("all")) {
            for (String f : st.split(",")) if (!f.trim().isEmpty()) out.add(f.trim());
            return out;
        }
        out.add("INBOX");
        Resp lr;
        try { lr = imap.cmd("LIST \"\" \"*\""); } catch (Exception e) { return out; }
        for (String l : lr.lines) {
            Matcher m = LIST_RE.matcher(l);
            if (!m.find()) continue;
            String flags = m.group(1).toLowerCase(Locale.ROOT);
            String name = m.group(3).trim();
            if (name.startsWith("\"") && name.endsWith("\"")) name = name.substring(1, name.length() - 1);
            if (name.equalsIgnoreCase("INBOX") || name.contains("<lit>")) continue;
            if (flags.contains("\\noselect") || flags.contains("\\nonexistent") || flags.contains("\\sent") || flags.contains("\\drafts")
                    || flags.contains("\\trash") || flags.contains("\\junk") || flags.contains("\\all") || flags.contains("\\flagged")) continue;
            String delim = m.group(2).replace("\"", "");
            String leaf = delim.isEmpty() || delim.equals("NIL") ? name : name.substring(name.lastIndexOf(delim) + 1);
            if (SKIP_LEAF.matcher(leaf.trim()).matches()) continue;
            out.add(name);
        }
        return out;
    }

    static final class Resp {
        final List<String> lines = new ArrayList<>();
        final List<byte[]> literals = new ArrayList<>();
    }

    /** Klien IMAP4rev1 minimum dengan sokongan literal {n}. */
    static final class Imap {
        private final Socket sock;
        private final BufferedInputStream in;
        private final OutputStream out;
        private int tag = 0;

        Imap(String host, int port) throws IOException {
            if (port == 143) {
                throw new IOException("Port 143 (tanpa SSL) tidak disokong. Guna port 993 (SSL).");
            }
            SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
            s.connect(new InetSocketAddress(host, port), 20000);
            s.setSoTimeout(60000);
            s.startHandshake();
            sock = s;
            in = new BufferedInputStream(s.getInputStream());
            out = s.getOutputStream();
            String greet = readLine();
            if (greet == null || !greet.startsWith("* OK")) throw new IOException("Server IMAP tidak sedia: " + greet);
        }

        Resp cmd(String command) throws IOException {
            String t = "A" + (++tag);
            out.write((t + " " + command + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            Resp r = new Resp();
            while (true) {
                String line = readLine();
                if (line == null) throw new IOException("Sambungan IMAP terputus");
                // literal {n}
                Matcher lm = Pattern.compile("\\{(\\d+)\\}$").matcher(line);
                while (lm.find()) {
                    int n = Integer.parseInt(lm.group(1));
                    byte[] lit = readN(n);
                    r.literals.add(lit);
                    String rest = readLine();
                    line = line + " <lit> " + (rest == null ? "" : rest);
                    lm = Pattern.compile("\\{(\\d+)\\}$").matcher(rest == null ? "" : rest);
                }
                if (line.startsWith(t + " ")) {
                    String st = line.substring(t.length() + 1);
                    if (st.startsWith("OK")) return r;
                    String safe = command.startsWith("LOGIN") ? "LOGIN" : command;
                    throw new IOException("IMAP " + safe + " gagal: " + st);
                }
                r.lines.add(line);
            }
        }

        private String readLine() throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int prev = -1;
            while (true) {
                int x = in.read();
                if (x < 0) return b.size() == 0 ? null : b.toString("ISO-8859-1");
                if (x == '\n' && prev == '\r') {
                    byte[] a = b.toByteArray();
                    return new String(a, 0, a.length - 1, StandardCharsets.ISO_8859_1);
                }
                b.write(x);
                prev = x;
            }
        }

        private byte[] readN(int n) throws IOException {
            byte[] buf = new byte[n];
            int off = 0;
            while (off < n) {
                int r = in.read(buf, off, n - off);
                if (r < 0) throw new IOException("EOF semasa baca literal");
                off += r;
            }
            return buf;
        }

        /** APPEND dengan literal {n}: tunggu "+" sebelum hantar bait. */
        void append(String folder, byte[] msg) throws IOException {
            String t = "A" + (++tag);
            out.write((t + " APPEND " + q(folder) + " (\\Seen) {" + msg.length + "}\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            String l = readLine();
            if (l == null || !l.startsWith("+")) throw new IOException("IMAP APPEND ditolak: " + l);
            out.write(msg);
            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            while (true) {
                l = readLine();
                if (l == null) throw new IOException("Sambungan IMAP terputus");
                if (l.startsWith(t + " ")) {
                    if (l.substring(t.length() + 1).startsWith("OK")) return;
                    throw new IOException("IMAP APPEND gagal: " + l);
                }
            }
        }

        void close() {
            try { sock.close(); } catch (Exception ignored) { }
        }
    }
}
