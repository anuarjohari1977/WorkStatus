package my.fhs.workstatus;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Penghurai MIME minimum: header, multipart, base64, quoted-printable, charset, HTML -> teks. */
public final class MimeUtil {
    private MimeUtil() {}

    public static final class Msg {
        public String subject = "", from = "", to = "", cc = "", date = "", messageId = "", replyTo = "", references = "", inReplyTo = "";
        /** Ringkasan pengesahan pengirim: "spf=pass dkim=fail dmarc=fail" (dari Authentication-Results). */
        public String auth = "";
        /** Imej dalam emel: Content-ID -> data URI (untuk paparan emel asal) */
        public final Map<String, String> images = new LinkedHashMap<>();
        public int imageBytes = 0;
        /** Lampiran: {nama, jenis, saiz bait (anggaran)} */
        public final java.util.List<String[]> attachments = new java.util.ArrayList<>();
        public final StringBuilder plain = new StringBuilder();
        public final StringBuilder html = new StringBuilder();
        public final StringBuilder calendar = new StringBuilder();
        /** Jika >= 0: simpan bait lampiran ke-n (urutan sama seperti attachments) dalam attBytes. */
        public int wantAtt = -1;
        public byte[] attBytes = null;

        public String text() {
            StringBuilder sb = new StringBuilder();
            if (plain.length() > 0) sb.append(plain);
            else if (html.length() > 0) sb.append(htmlToText(html.toString()));
            if (calendar.length() > 0) sb.append("\n\n[KALENDAR .ics]\n").append(calendar);
            return sb.toString().replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
        }
    }

    /** raw = bait mesej sebagai ISO-8859-1 (1 bait = 1 char) */
    public static Msg parse(String raw) {
        return parseInto(raw, new Msg());
    }

    public static Msg parseInto(String raw, Msg m) {
        Part p = splitPart(raw);
        m.subject = decodeWords(p.headers.getOrDefault("subject", ""));
        m.from = decodeWords(p.headers.getOrDefault("from", ""));
        m.to = decodeWords(p.headers.getOrDefault("to", ""));
        m.cc = decodeWords(p.headers.getOrDefault("cc", ""));
        m.replyTo = decodeWords(p.headers.getOrDefault("reply-to", ""));
        m.references = p.headers.getOrDefault("references", "").trim();
        m.inReplyTo = p.headers.getOrDefault("in-reply-to", "").trim();
        m.date = p.headers.getOrDefault("date", "");
        m.messageId = p.headers.getOrDefault("message-id", "").trim();
        String ar = (p.headers.getOrDefault("authentication-results", "") + " " + p.headers.getOrDefault("arc-authentication-results", "")
                + " spf=" + p.headers.getOrDefault("received-spf", "").trim().split("\\s+")[0]).toLowerCase(Locale.ROOT);
        StringBuilder au = new StringBuilder();
        for (String k : new String[]{"spf", "dkim", "dmarc"}) {
            Matcher am = Pattern.compile("\\b" + k + "=([a-z]+)").matcher(ar);
            if (am.find() && !am.group(1).isEmpty()) au.append(au.length() > 0 ? " " : "").append(k).append('=').append(am.group(1));
        }
        m.auth = au.toString();
        walk(p, m, 0);
        return m;
    }

    private static final class Part {
        Map<String, String> headers = new LinkedHashMap<>();
        String body = "";
    }

    private static Part splitPart(String raw) {
        Part p = new Part();
        int idx = raw.indexOf("\r\n\r\n");
        int skip = 4;
        if (idx < 0) { idx = raw.indexOf("\n\n"); skip = 2; }
        String head = idx < 0 ? raw : raw.substring(0, idx);
        p.body = idx < 0 ? "" : raw.substring(idx + skip);
        String[] lines = head.split("\r?\n");
        String cur = null;
        StringBuilder val = new StringBuilder();
        for (String l : lines) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && cur != null) {
                val.append(' ').append(l.trim());
                continue;
            }
            if (cur != null) p.headers.put(cur, val.toString().trim());
            int c = l.indexOf(':');
            if (c > 0) {
                cur = l.substring(0, c).trim().toLowerCase(Locale.ROOT);
                val = new StringBuilder(l.substring(c + 1));
            } else cur = null;
        }
        if (cur != null) p.headers.put(cur, val.toString().trim());
        return p;
    }

    private static String param(String header, String name) {
        Matcher mt = Pattern.compile(name + "\\*?=\\s*(\"([^\"]*)\"|([^;\\s]+))", Pattern.CASE_INSENSITIVE).matcher(header);
        if (mt.find()) return mt.group(2) != null ? mt.group(2) : mt.group(3);
        return null;
    }

    private static void walk(Part p, Msg m, int depth) {
        if (depth > 8) return;
        String ct = p.headers.getOrDefault("content-type", "text/plain");
        String ctl = ct.toLowerCase(Locale.ROOT);
        String cte = p.headers.getOrDefault("content-transfer-encoding", "7bit").toLowerCase(Locale.ROOT).trim();
        String disp = p.headers.getOrDefault("content-disposition", "").toLowerCase(Locale.ROOT);
        if (ctl.startsWith("multipart/")) {
            String boundary = param(ct, "boundary");
            if (boundary == null) return;
            String delim = "--" + boundary;
            String[] chunks = p.body.split(Pattern.quote(delim));
            for (int i = 1; i < chunks.length; i++) {
                String ch = chunks[i];
                if (ch.startsWith("--")) break;
                if (ch.startsWith("\r\n")) ch = ch.substring(2);
                else if (ch.startsWith("\n")) ch = ch.substring(1);
                walk(splitPart(ch), m, depth + 1);
            }
            return;
        }
        if (ctl.startsWith("message/rfc822")) {
            walk(splitPart(p.body), m, depth + 1);
            return;
        }
        String disp0 = p.headers.getOrDefault("content-disposition", "");
        String fname = param(ct, "name");
        if (fname == null) fname = param(disp0, "filename");
        boolean isCal = ctl.startsWith("text/calendar") || ctl.startsWith("application/ics")
                || (fname != null && fname.toLowerCase(Locale.ROOT).endsWith(".ics"));
        // lampiran (semua jenis fail): rekod nama & saiz
        String fn0 = param(p.headers.getOrDefault("content-disposition", ""), "filename");
        if (fn0 == null) fn0 = param(ct, "name");
        if (fn0 != null || disp.startsWith("attachment")) {
            String fname0 = fn0 == null ? "lampiran" : fileName(fn0);
            boolean inlineImg = ctl.startsWith("image/") && !p.headers.getOrDefault("content-id", "").isEmpty() && !disp.startsWith("attachment");
            if (!inlineImg && !isCalPart(ctl, fname0)) {
                long size = cte.contains("base64") ? p.body.replaceAll("[^A-Za-z0-9+/=]", "").length() * 3L / 4 : p.body.length();
                m.attachments.add(new String[]{fname0, ctl.split(";")[0].trim(), String.valueOf(size)});
                if (m.wantAtt == m.attachments.size() - 1) {
                    m.attBytes = cte.contains("base64") ? b64(p.body) : cte.contains("quoted-printable") ? qp(p.body, false)
                            : p.body.getBytes(StandardCharsets.ISO_8859_1);
                }
            }
        }
        // imej sebaris (logo, tandatangan, screenshot dalam emel)
        if (ctl.startsWith("image/") && cte.contains("base64")) {
            String cid = p.headers.getOrDefault("content-id", "").replaceAll("[<>\\s]", "");
            String b64 = p.body.replaceAll("[^A-Za-z0-9+/=]", "");
            if (!cid.isEmpty() && b64.length() < 1_500_000 && m.imageBytes + b64.length() < 4_000_000) {
                String mime = ctl.split(";")[0].trim();
                m.images.put(cid, "data:" + mime + ";base64," + b64);
                m.imageBytes += b64.length();
            }
            return;
        }
        if (disp.startsWith("attachment") && !isCal) return;
        if (!ctl.startsWith("text/") && !isCal) return;
        String cs = param(ct, "charset");
        byte[] bytes;
        if (cte.contains("base64")) bytes = b64(p.body);
        else if (cte.contains("quoted-printable")) bytes = qp(p.body, false);
        else bytes = p.body.getBytes(StandardCharsets.ISO_8859_1);
        String text = new String(bytes, charset(cs));
        if (isCal) m.calendar.append(text).append('\n');
        else if (ctl.startsWith("text/html")) m.html.append(text).append('\n');
        else m.plain.append(text).append('\n');
    }

    private static boolean isCalPart(String ctl, String name) {
        return ctl.startsWith("text/calendar") || ctl.startsWith("application/ics") || name.toLowerCase(Locale.ROOT).endsWith(".ics");
    }

    /** Nama fail: RFC 2047 (=?UTF-8?B?..?=) atau RFC 2231 (UTF-8''nama%20fail). */
    static String fileName(String raw) {
        String v = raw.trim();
        int i = v.indexOf("''");
        if (i > 0 && i < 20) {
            try { return java.net.URLDecoder.decode(v.substring(i + 2).replace("+", "%2B"), v.substring(0, i)); } catch (Exception ignored) { }
        }
        return decodeWords(v);
    }

    private static Charset charset(String cs) {
        if (cs == null) return StandardCharsets.UTF_8;
        try {
            return Charset.forName(cs.trim());
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    private static byte[] b64(String s) {
        try {
            return Base64.getMimeDecoder().decode(s.replaceAll("[^A-Za-z0-9+/=]", ""));
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static byte[] qp(String s, boolean underscoreSpace) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '=' && i + 1 < n) {
                if (s.charAt(i + 1) == '\r' && i + 2 < n && s.charAt(i + 2) == '\n') { i += 2; continue; }
                if (s.charAt(i + 1) == '\n') { i += 1; continue; }
                if (i + 2 < n) {
                    try {
                        out.write(Integer.parseInt(s.substring(i + 1, i + 3), 16));
                        i += 2;
                        continue;
                    } catch (Exception ignored) { }
                }
                out.write(c);
            } else if (c == '_' && underscoreSpace) {
                out.write(' ');
            } else {
                out.write(c & 0xff);
            }
        }
        return out.toByteArray();
    }

    /** RFC 2047 encoded-words: =?UTF-8?B?...?= / =?UTF-8?Q?...?= */
    public static String decodeWords(String s) {
        if (s == null) return "";
        Matcher mt = Pattern.compile("=\\?([^?]+)\\?([BbQq])\\?([^?]*)\\?=").matcher(s);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (mt.find()) {
            String between = s.substring(last, mt.start());
            if (!between.trim().isEmpty() || last == 0) sb.append(between);
            byte[] b = mt.group(2).equalsIgnoreCase("B") ? b64(mt.group(3)) : qp(mt.group(3), true);
            sb.append(new String(b, charset(mt.group(1))));
            last = mt.end();
        }
        sb.append(s.substring(last));
        // header mentah ialah ISO-8859-1; cuba betulkan UTF-8 tanpa encoded-word
        String r = sb.toString();
        if (last == 0) {
            byte[] raw = r.getBytes(StandardCharsets.ISO_8859_1);
            String u = new String(raw, StandardCharsets.UTF_8);
            if (!u.contains("\uFFFD")) r = u;
        }
        return r.trim();
    }

    public static String htmlToText(String h) {
        String t = h.replaceAll("(?is)<(script|style|head)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|tr|li|h[1-6])>", "\n")
                .replaceAll("(?i)<td[^>]*>", " | ")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        return t.replaceAll("[ \\t\\u00A0]{2,}", " ").replaceAll("\\n\\s*\\n\\s*\\n+", "\n\n").trim();
    }
}
