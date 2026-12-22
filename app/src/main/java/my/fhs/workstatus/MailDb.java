package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * PANGKALAN DATA EMEL UTAMA: satu fail CSV termampat (gzip) dalam Box
 *     statuskerja_emel.csv.gz
 * Satu baris = satu emel (maklumat + kumpulan + status + kandungan HTML ringkas).
 * Baris kind=sent = emel yang dihantar dari app.
 * Tablet hanya memegang salinan kerja termampat yang sama (emel.csv.gz) supaya emel boleh
 * dibuka dengan pantas; Box ialah salinan induk dan disegerakkan dua hala.
 */
public final class MailDb {
    private MailDb() {}

    public static final String BOX_FILE = "statuskerja_emel.csv.gz";
    private static final String LOCAL_FILE = "emel.csv.gz";

    /** Lajur CSV (urutan tetap). "extra" = JSON untuk medan lain, "html" = kandungan emel. */
    static final String[] COLS = {"kind", "id", "ts", "date", "folder", "uid", "group", "groupBy", "manualGroup", "read", "replied",
            "ics", "fromName", "fromEmail", "from", "replyTo", "to", "cc", "subject", "msgid", "refs", "qaddr", "att", "snippet", "extra", "html"};
    private static final Set<String> BOOLS = new HashSet<>(java.util.Arrays.asList("manualGroup", "read", "ics"));
    private static final Set<String> LONGS = new HashSet<>(java.util.Arrays.asList("ts"));

    private static JSONArray rows = null;              // indeks (tanpa html)
    /** Kandungan setiap emel disimpan TERMAMPAT dalam memori (Deflater) — elak kehabisan memori. */
    private static final Map<String, byte[]> bodies = new HashMap<>();
    private static JSONArray sent = new JSONArray();
    private static volatile boolean saveQueued = false;

    // ------------------------------------------------------------------ akses

    static File local(Context c) { return new File(c.getFilesDir(), LOCAL_FILE); }

    private static synchronized void ensure(Context c) {
        if (rows != null) return;
        rows = new JSONArray();
        bodies.clear();
        File f = local(c);
        try {
            if (f.exists()) {
                try (InputStream in = new FileInputStream(f)) { decodeStream(in, rows, bodies, null); }
                loadSentFromPrefs(c);
            } else {
                migrateLegacy(c);
            }
        } catch (Throwable t) {
            // jangan biar app gagal dibuka: mula dengan senarai kosong, imbasan/segerak akan isi semula
            rows = new JSONArray();
            bodies.clear();
            Prefs.put(c, "maildb_err", String.valueOf(t));
        }
        loadedFlag = true;
    }

    /** Salinan indeks (pemanggil boleh ubah & tulis semula dengan setRows). */
    public static synchronized JSONArray rows(Context c) {
        ensure(c);
        try { return new JSONArray(rows.toString()); } catch (Exception e) { return new JSONArray(); }
    }

    public static synchronized void setRows(Context c, JSONArray a) {
        ensure(c);
        rows = a;
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < a.length(); i++) { JSONObject e = a.optJSONObject(i); if (e != null) ids.add(e.optString("id")); }
        bodies.keySet().retainAll(ids);
        scheduleSave(c);
    }

    public static synchronized String body(Context c, String id) {
        ensure(c);
        return inflate(bodies.get(id));
    }

    public static synchronized void putBody(Context c, String id, String html) {
        ensure(c);
        String h = slim(html);
        if (h.isEmpty()) bodies.remove(id); else bodies.put(id, deflate(h));
    }

    static byte[] deflate(String s) {
        java.util.zip.Deflater d = new java.util.zip.Deflater(6);
        try {
            d.setInput(s.getBytes(StandardCharsets.UTF_8));
            d.finish();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(64, s.length() / 4));
            byte[] buf = new byte[16384];
            while (!d.finished()) { int n = d.deflate(buf); bo.write(buf, 0, n); }
            return bo.toByteArray();
        } finally { d.end(); }
    }

    static String inflate(byte[] b) {
        if (b == null || b.length == 0) return "";
        java.util.zip.Inflater f = new java.util.zip.Inflater();
        try {
            f.setInput(b);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(b.length * 4);
            byte[] buf = new byte[16384];
            while (!f.finished()) {
                int n = f.inflate(buf);
                if (n == 0 && (f.needsInput() || f.needsDictionary())) break;
                bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        } finally { f.end(); }
    }

    public static synchronized int size(Context c) { ensure(c); return rows.length(); }

    /** true bila pangkalan data emel sudah dimuat (tanpa menunggu). */
    public static boolean loaded() { return rows != null && loadedFlag; }
    private static volatile boolean loadedFlag = false;

    // ------------------------------------------------------------------ simpan tempatan

    private static void scheduleSave(Context c) {
        Prefs.put(c, "maildb_dirty", "1");
        if (saveQueued) return;
        saveQueued = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            saveQueued = false;
            saveNow(app);
        }).start();
    }

    public static void saveNow(Context c) {
        File f = local(c), tmp = new File(f.getPath() + ".tmp");
        synchronized (MailDb.class) {
            if (rows == null) return;
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                encodeTo(c, o);
            } catch (Throwable t) {
                tmp.delete();
                return;
            }
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
    }

    /** Tulis CSV termampat terus ke aliran (satu emel pada satu masa — jimat memori). */
    private static synchronized void encodeTo(Context c, java.io.OutputStream out) throws Exception {
        Writer w = new java.io.BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(out, 65536), StandardCharsets.UTF_8), 65536);
        w.write('\uFEFF');
        line(w, COLS);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject e = rows.optJSONObject(i);
            if (e != null) line(w, toCells(e, "mail", inflate(bodies.get(e.optString("id")))));
        }
        JSONArray s = sentFromPrefs(c);
        for (int i = 0; i < s.length(); i++) {
            JSONObject x = s.optJSONObject(i);
            if (x == null) continue;
            JSONObject e = new JSONObject();
            Iterator<String> it = x.keys();
            while (it.hasNext()) { String k = it.next(); if (!k.equals("body")) e.put(k, x.opt(k)); }
            line(w, toCells(e, "sent", x.optString("body")));
        }
        w.close();
    }

    private static String[] toCells(JSONObject e, String kind, String html) {
        String[] r = new String[COLS.length];
        JSONObject extra = new JSONObject();
        Set<String> known = new HashSet<>(java.util.Arrays.asList(COLS));
        Iterator<String> it = e.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (!known.contains(k)) try { extra.put(k, e.opt(k)); } catch (Exception ignored) { }
        }
        for (int i = 0; i < COLS.length; i++) {
            String k = COLS[i];
            Object v;
            if (k.equals("kind")) v = kind;
            else if (k.equals("extra")) v = extra.length() == 0 ? "" : extra.toString();
            else if (k.equals("html")) v = html == null ? "" : html;
            else v = e.opt(k);
            if (v == null || v == JSONObject.NULL) r[i] = "";
            else if (v instanceof Boolean) r[i] = ((Boolean) v) ? "1" : "0";
            else r[i] = String.valueOf(v);
        }
        return r;
    }

    private static void line(Writer w, String[] cells) throws Exception {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) w.write(',');
            String v = cells[i] == null ? "" : cells[i];
            if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
                w.write('"');
                w.write(v.replace("\"", "\"\""));
                w.write('"');
            } else w.write(v);
        }
        w.write("\r\n");
    }

    // ------------------------------------------------------------------ baca CSV

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    /** Pembaca CSV berstrim (RFC 4180): satu rekod pada satu masa. */
    static final class CsvReader {
        private final Reader r;
        private int peek = -2;
        CsvReader(Reader r) { this.r = r; }
        private int read() throws java.io.IOException {
            if (peek != -2) { int p = peek; peek = -2; return p; }
            return r.read();
        }
        String[] next() throws java.io.IOException {
            List<String> row = new ArrayList<>();
            StringBuilder f = new StringBuilder();
            boolean q = false, any = false;
            while (true) {
                int ch = read();
                if (ch == -1) {
                    if (!any && row.isEmpty() && f.length() == 0) return null;
                    row.add(f.toString());
                    return row.toArray(new String[0]);
                }
                any = true;
                if (q) {
                    if (ch == '"') {
                        int nx = read();
                        if (nx == '"') f.append('"'); else { q = false; peek = nx; }
                    } else f.append((char) ch);
                } else if (ch == '"') q = true;
                else if (ch == ',') { row.add(f.toString()); f.setLength(0); }
                else if (ch == '\r') { /* abaikan */ }
                else if (ch == '\n') { row.add(f.toString()); return row.toArray(new String[0]); }
                else f.append((char) ch);
            }
        }
    }

    /** Baca CSV (gzip atau biasa) berstrim -> baris emel, kandungan (dimampat), emel dihantar. */
    static void decodeStream(InputStream raw, JSONArray outRows, Map<String, byte[]> outBodies, JSONArray sentOut) throws Exception {
        java.io.BufferedInputStream bin = new java.io.BufferedInputStream(raw, 65536);
        bin.mark(4);
        int b0 = bin.read(), b1 = bin.read();
        bin.reset();
        InputStream in = b0 == 0x1f && b1 == 0x8b ? new GZIPInputStream(bin, 65536) : bin;
        CsvReader cr = new CsvReader(new java.io.BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 65536));
        String[] head = cr.next();
        if (head == null) return;
        if (head.length > 0 && head[0].startsWith("\uFEFF")) head[0] = head[0].substring(1);
        Map<String, Integer> ix = new HashMap<>();
        for (int i = 0; i < head.length; i++) ix.put(head[i].trim(), i);
        String[] cells;
        while ((cells = cr.next()) != null) {
            String id = cell(cells, ix, "id");
            if (id.isEmpty()) continue;
            String kind = cell(cells, ix, "kind");
            JSONObject e = new JSONObject();
            for (String k : COLS) {
                if (k.equals("kind") || k.equals("html") || k.equals("extra")) continue;
                String v = cell(cells, ix, k);
                if (v.isEmpty() && !k.equals("group")) continue;
                if (BOOLS.contains(k)) e.put(k, v.equals("1") || v.equalsIgnoreCase("true"));
                else if (LONGS.contains(k)) { try { e.put(k, Long.parseLong(v)); } catch (Exception x) { e.put(k, 0L); } }
                else if (k.equals("replied")) { try { e.put(k, Long.parseLong(v)); } catch (Exception x) { e.put(k, v); } }
                else if (k.equals("att")) { try { e.put(k, new JSONArray(v)); } catch (Exception x) { e.put(k, new JSONArray()); } }
                else e.put(k, v);
            }
            String extra = cell(cells, ix, "extra");
            if (!extra.isEmpty()) {
                try {
                    JSONObject x = new JSONObject(extra);
                    Iterator<String> it = x.keys();
                    while (it.hasNext()) { String k = it.next(); e.put(k, x.opt(k)); }
                } catch (Exception ignored) { }
            }
            String html = cell(cells, ix, "html");
            if ("sent".equals(kind)) {
                if (sentOut != null) { e.put("body", html); sentOut.put(e); }
                continue;
            }
            outRows.put(e);
            if (!html.isEmpty()) outBodies.put(id, deflate(html));
        }
    }

    private static String cell(String[] c, Map<String, Integer> ix, String k) {
        Integer i = ix.get(k);
        return i == null || i >= c.length || c[i] == null ? "" : c[i];
    }

    // ------------------------------------------------------------------ emel dihantar (prefs mail_sent)

    private static JSONArray sentFromPrefs(Context c) { return Prefs.arr(c, "mail_sent_all").length() > 0 ? mergeSent(Prefs.arr(c, "mail_sent_all"), Prefs.arr(c, "mail_sent")) : Prefs.arr(c, "mail_sent"); }

    private static void loadSentFromPrefs(Context c) { sent = sentFromPrefs(c); }

    private static JSONArray mergeSent(JSONArray a, JSONArray b) {
        Map<String, JSONObject> m = new java.util.LinkedHashMap<>();
        for (JSONArray x : new JSONArray[]{a, b})
            for (int i = 0; i < x.length(); i++) { JSONObject o = x.optJSONObject(i); if (o != null) m.put(o.optString("id"), o); }
        List<JSONObject> l = new ArrayList<>(m.values());
        java.util.Collections.sort(l, (p, q) -> Long.compare(q.optLong("ts"), p.optLong("ts")));
        JSONArray out = new JSONArray();
        for (int i = 0; i < l.size() && i < 1000; i++) out.put(l.get(i));
        return out;
    }

    // ------------------------------------------------------------------ kandungan ringkas

    private static final Pattern DATA_IMG = Pattern.compile("(?i)src=([\"'])data:image/[^\"']*\\1");

    /** Kecilkan HTML emel: buang imej sebaris besar (> 15 KB) & had 100 KB setiap emel. */
    static String slim(String html) {
        if (html == null) return "";
        Matcher m = DATA_IMG.matcher(html);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String rep = m.group().length() > 15000 ? "src=\"\" alt=\"[imej]\"" : m.group();
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        String h = sb.toString().replaceAll("[ \\t]{2,}", " ").replaceAll("\\n\\s*\\n+", "\n");
        if (h.length() > 100000) {
            String t = BoxStore.text(h);
            h = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><pre style=\"white-space:pre-wrap;font-family:Arial,sans-serif\">"
                    + t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</pre></body></html>";
        }
        return h;
    }

    // ------------------------------------------------------------------ migrasi dari inbox.json (v5.4–5.6)

    private static void migrateLegacy(Context c) {
        File old = new File(c.getFilesDir(), "inbox.json");
        if (!old.exists()) return;
        try (FileInputStream in = new FileInputStream(old)) {
            rows = new JSONArray(new String(readAll(in), StandardCharsets.UTF_8));
        } catch (Exception e) { rows = new JSONArray(); }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject e = rows.optJSONObject(i);
            if (e == null) continue;
            String k = MailStore.key(e.optString("id"));
            String h = EmailStore.load(c, k, "html");
            if (!h.isEmpty()) bodies.put(e.optString("id"), deflate(slim(h)));
        }
        loadSentFromPrefs(c);
        try (FileOutputStream o = new FileOutputStream(local(c))) { encodeTo(c, o); } catch (Exception e) { return; }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject e = rows.optJSONObject(i);
            if (e == null) continue;
            String k = MailStore.key(e.optString("id"));
            EmailStore.save(c, k, "html", "");
            EmailStore.save(c, k, "txt", "");
        }
        old.delete();
        Prefs.put(c, "maildb_dirty", "1");
    }

    // ------------------------------------------------------------------ segerak dengan Box

    private static String url(BoxStore.Share s, int mode, String name) {
        return mode == 0 ? s.base + "/public.php/webdav/" + name : s.base + "/public.php/dav/files/" + s.token + "/" + name;
    }

    private static JSONObject hdr(BoxStore.Share s, int mode, String type) {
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

    /**
     * Segerak dua hala dengan Box: muat turun jika fail Box berubah, gabung, muat naik jika ada perubahan.
     * Pulangkan JSON {ok, count, bytes, error}.
     */
    private static final Object SYNC = new Object();

    public static JSONObject syncBox(Context c) {
        synchronized (SYNC) { return syncBoxLocked(c); }
    }

    /** Rangkaian dijalankan TANPA kunci data supaya UI tidak tergantung semasa muat naik/turun. */
    private static JSONObject syncBoxLocked(Context c) {
        JSONObject res = new JSONObject();
        try {
            rows(c); // pastikan dimuat
            // emel dihantar baharu dari app -> perlu muat naik
            JSONArray allSent = sentFromPrefs(c);
            if (allSent.length() != Prefs.arr(c, "mail_sent_all").length()) {
                Prefs.put(c, "mail_sent_all", allSent.toString());
                Prefs.put(c, "maildb_dirty", "1");
            }
            BoxStore.Share s = BoxStore.share(c);
            if (s == null) throw new Exception("Link share Box untuk emel tidak sah");
            int mode = Prefs.integer(c, "box_mode", 0);
            Http.Bin head = Http.bin("HEAD", url(s, mode, BOX_FILE), hdr(s, mode, null), null, 30000);
            if (head.status == 401 || head.status == 403 || (head.status >= 500)) {
                mode = 1 - mode;
                head = Http.bin("HEAD", url(s, mode, BOX_FILE), hdr(s, mode, null), null, 30000);
            }
            if (head.status == 0) throw new Exception("Tiada sambungan ke Box");
            String known = Prefs.get(c, "maildb_etag", "");
            if (head.status == 200 && (known.isEmpty() || !head.etag.equals(known))) {
                Http.Bin g = Http.bin("GET", url(s, mode, BOX_FILE), hdr(s, mode, null), null, 120000);
                if (g.status == 200 && g.body.length > 0) {
                    JSONArray rr = new JSONArray();
                    Map<String, byte[]> rb = new HashMap<>();
                    JSONArray rs = new JSONArray();
                    decodeStream(new ByteArrayInputStream(g.body), rr, rb, rs);
                    g.body = null;
                    synchronized (MailDb.class) { merge(c, rr, rb, rs); }
                    Prefs.put(c, "maildb_etag", g.etag.isEmpty() ? head.etag : g.etag);
                }
            }
            boolean dirty = "1".equals(Prefs.get(c, "maildb_dirty", "")) || head.status == 404;
            saveNow(c);
            byte[] gz = readFile(local(c));
            if (dirty) {
                Http.Bin p = Http.bin("PUT", url(s, mode, BOX_FILE), hdr(s, mode, "application/gzip"), gz, 180000);
                if (p.status < 200 || p.status >= 300) {
                    throw new Exception(p.status == 0 ? "Tiada sambungan ke Box" : p.status == 401 ? "Kata laluan share Box salah"
                            : p.status == 403 ? "Share Box tiada kebenaran edit" : "Gagal simpan ke Box (HTTP " + p.status + ")");
                }
                String et = p.etag;
                if (et.isEmpty()) et = Http.bin("HEAD", url(s, mode, BOX_FILE), hdr(s, mode, null), null, 30000).etag;
                Prefs.put(c, "maildb_etag", et);
                Prefs.put(c, "maildb_dirty", "");
            }
            Prefs.put(c, "box_mode", String.valueOf(mode));
            res.put("ok", true);
            res.put("count", size(c));
            res.put("bytes", gz.length);
            Prefs.put(c, "maildb_bytes", String.valueOf(gz.length));
            Prefs.put(c, "mailbox_last", String.valueOf(System.currentTimeMillis()));
            Prefs.put(c, "mailbox_err", "");
        } catch (Throwable e) {
            String msg = e instanceof OutOfMemoryError ? "Memori tidak mencukupi" : String.valueOf(e.getMessage());
            try { res.put("ok", false); res.put("error", msg); } catch (Exception ignored) { }
            Prefs.put(c, "mailbox_err", msg);
        }
        return res;
    }

    /** Gabung CSV dari Box ke salinan tempatan. */
    private static byte[] readFile(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) { return readAll(in); }
    }

    private static void merge(Context c, JSONArray rr, Map<String, byte[]> rb, JSONArray rs) throws Exception {
        Map<String, JSONObject> local = new HashMap<>();
        for (int i = 0; i < rows.length(); i++) { JSONObject e = rows.optJSONObject(i); if (e != null) local.put(e.optString("id"), e); }
        boolean changed = false;
        for (int i = 0; i < rr.length(); i++) {
            JSONObject r = rr.optJSONObject(i);
            String id = r.optString("id");
            JSONObject l = local.get(id);
            if (l == null) { rows.put(r); local.put(id, r); changed = true; }
            else {
                if (r.optBoolean("manualGroup") && !l.optBoolean("manualGroup")) { l.put("group", r.optString("group")); l.put("manualGroup", true); l.put("groupBy", "manual"); changed = true; }
                if (r.has("replied") && !l.has("replied")) { l.put("replied", r.opt("replied")); changed = true; }
                if (r.optBoolean("read") && !l.optBoolean("read")) { l.put("read", true); changed = true; }
            }
            if (!bodies.containsKey(id) && rb.containsKey(id)) bodies.put(id, rb.get(id));
        }
        // emel tempatan yang belum ada di Box -> perlu muat naik
        if (local.size() != rr.length() || changed) Prefs.put(c, "maildb_dirty", "1");
        JSONArray ms = mergeSent(rs, Prefs.arr(c, "mail_sent"));
        if (ms.length() != rs.length()) Prefs.put(c, "maildb_dirty", "1");
        Prefs.put(c, "mail_sent_all", ms.toString());
        JSONArray recent = new JSONArray();
        for (int i = 0; i < ms.length() && i < 300; i++) recent.put(ms.opt(i));
        Prefs.put(c, "mail_sent", recent.toString());
        // susun terbaru dahulu
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) { JSONObject e = rows.optJSONObject(i); if (e != null) l.add(e); }
        java.util.Collections.sort(l, (p, q) -> Long.compare(q.optLong("ts"), p.optLong("ts")));
        rows = new JSONArray();
        for (JSONObject e : l) rows.put(e);
    }

    /** Muat naik satu fail (cth. lampiran yang dipilih pengguna) ke share Box emel. */
    public static int putFile(Context c, String name, byte[] data, String type) {
        BoxStore.Share s = BoxStore.share(c);
        if (s == null) return -1;
        int mode = Prefs.integer(c, "box_mode", 0);
        Http.Bin p = Http.bin("PUT", url(s, mode, encName(name)), hdr(s, mode, type), data, 300000);
        if (p.status == 401 || p.status == 403 || p.status >= 500) {
            mode = 1 - mode;
            Http.Bin p2 = Http.bin("PUT", url(s, mode, encName(name)), hdr(s, mode, type), data, 300000);
            if (p2.status >= 200 && p2.status < 300) Prefs.put(c, "box_mode", String.valueOf(mode));
            return p2.status;
        }
        return p.status;
    }

    // ------------------------------------------------------------------ buang fail lama dalam Box

    /**
     * Sekali sahaja: pindahkan kandungan emel_<id>.html (v5.4–5.6) ke dalam CSV, kemudian padam
     * fail-fail itu serta statuskerja_emel.json dari Box. Pulangkan bilangan fail dipadam.
     */
    private static volatile boolean cleaning = false;

    public static int cleanupBox(Context c) {
        if ("1".equals(Prefs.get(c, "box_clean_v1", "")) || cleaning) return 0;
        cleaning = true;
        try { return cleanupLocked(c); } finally { cleaning = false; }
    }

    private static int cleanupLocked(Context c) {
        BoxStore.Share s = BoxStore.share(c);
        if (s == null) return 0;
        int mode = Prefs.integer(c, "box_mode", 0);
        Set<String> ids = new java.util.LinkedHashSet<>();
        JSONArray a = rows(c);
        for (int i = 0; i < a.length(); i++) { JSONObject e = a.optJSONObject(i); if (e != null) ids.add(e.optString("id")); }
        try {
            JSONArray up = new JSONArray(Prefs.get(c, "box_mail_up", "[]"));
            for (int i = 0; i < up.length(); i++) ids.add(up.optString(i));
        } catch (Exception ignored) { }
        Set<String> done = new HashSet<>(Prefs.arr(c, "box_clean_done").length() > 0 ? toList(Prefs.arr(c, "box_clean_done")) : new ArrayList<>());
        int deleted = 0, n = 0;
        boolean gotBodies = false;
        for (String id : ids) {
            n++;
            if (done.contains(id)) continue;
            String u = url(s, mode, encName(BoxStore.fileName(id)));
            if (body(c, id).isEmpty()) {
                Http.Bin g = Http.bin("GET", u, hdr(s, mode, null), null, 30000);
                if (g.status == 0) break; // tiada rangkaian: sambung kemudian
                if (g.status == 200 && g.body.length > 0) {
                    putBody(c, id, new String(g.body, StandardCharsets.UTF_8));
                    gotBodies = true;
                }
            }
            Http.Bin d = Http.bin("DELETE", u, hdr(s, mode, null), null, 30000);
            if (d.status == 0) break;
            if (d.status >= 200 && d.status < 300) deleted++;
            done.add(id);
            if (n % 50 == 0) {
                Prefs.put(c, "box_clean_prog", n + "/" + ids.size());
                Prefs.put(c, "box_clean_done", new JSONArray(done).toString());
                if (gotBodies) { Prefs.put(c, "maildb_dirty", "1"); saveNow(c); }
            }
        }
        Prefs.put(c, "box_clean_done", new JSONArray(done).toString());
        if (gotBodies) { Prefs.put(c, "maildb_dirty", "1"); saveNow(c); }
        if (done.size() >= ids.size()) {
            Http.Bin d = Http.bin("DELETE", url(s, mode, "statuskerja_emel.json"), hdr(s, mode, null), null, 30000);
            if (d.status != 0) {
                Prefs.put(c, "box_clean_v1", "1");
                Prefs.put(c, "box_clean_done", "");
                Prefs.put(c, "box_mail_up", "");
            }
        }
        Prefs.put(c, "box_clean_prog", "");
        Prefs.put(c, "box_clean_count", String.valueOf(Prefs.integer(c, "box_clean_count", 0) + deleted));
        return deleted;
    }

    private static List<String> toList(JSONArray a) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.optString(i));
        return l;
    }

    private static String encName(String s) {
        try { return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }
}
