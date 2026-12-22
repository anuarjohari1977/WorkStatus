package my.fhs.workstatus;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Simpan salinan emel asal bagi setiap mesyuarat (dalam storan peribadi app) supaya boleh
 * dipaparkan di sebelah kanan skrin mesyuarat seperti screenshot.
 *   <id>.html = emel dibina semula (header + kandungan + imej sebaris)
 *   <id>.img  = screenshot sebenar yang dipilih pengguna (data URI)
 */
public final class EmailStore {
    private EmailStore() {}

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "emails");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File file(Context c, String id, String kind) {
        String safe = String.valueOf(id).replaceAll("[^A-Za-z0-9_-]", "_");
        String ext = "img".equals(kind) ? "img" : "txt".equals(kind) ? "txt" : "html";
        return new File(dir(c), safe + "." + ext);
    }

    public static void save(Context c, String id, String kind, String content) {
        if (id == null || id.isEmpty()) return;
        File f = file(c, id, kind);
        if (content == null || content.isEmpty()) {
            f.delete();
            return;
        }
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    public static String load(Context c, String id, String kind) {
        File f = file(c, id, kind);
        if (!f.exists()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void copy(Context c, String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        for (String k : new String[]{"html", "img"}) {
            String v = load(c, from, k);
            if (!v.isEmpty() && load(c, to, k).isEmpty()) save(c, to, k, v);
        }
    }

    /** Buang salinan emel yang lebih lama daripada tempoh tertentu. */
    public static void cleanup(Context c, long maxAgeMs) {
        File[] fs = dir(c).listFiles();
        if (fs == null) return;
        long now = System.currentTimeMillis();
        for (File f : fs) if (now - f.lastModified() > maxAgeMs) f.delete();
    }

    private static String esc(String s) {
        return String.valueOf(s == null ? "" : s).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Bina semula emel sebagai dokumen HTML statik (tiada skrip) untuk paparan "screenshot". */
    public static String buildHtml(MimeUtil.Msg m) {
        StringBuilder styles = new StringBuilder();
        String body;
        if (m.html.length() > 0) {
            String h = m.html.toString();
            Matcher sm = Pattern.compile("(?is)<style[^>]*>.*?</style>").matcher(h);
            while (sm.find()) styles.append(sm.group());
            Matcher bm = Pattern.compile("(?is)<body[^>]*>(.*)</body>").matcher(h);
            body = bm.find() ? bm.group(1) : h.replaceAll("(?is)<head[^>]*>.*?</head>", "");
            body = sanitize(body);
            for (Map.Entry<String, String> e : m.images.entrySet()) {
                body = body.replace("cid:" + e.getKey(), e.getValue());
            }
            body = body.replaceAll("(?i)src=[\"']cid:[^\"']*[\"']", "src=\"\" alt=\"[imej]\"");
        } else {
            body = "<pre class=\"pl\">" + esc(m.plain.toString().trim()) + "</pre>";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data: https: http:; style-src 'unsafe-inline'; font-src data: https:\">")
                .append("<base target=\"_blank\">")
                .append("<style>")
                .append("html,body{margin:0;background:#fff;color:#202124;font-family:Roboto,Arial,sans-serif;font-size:14px}")
                .append(".hd{padding:14px 16px 12px;border-bottom:1px solid #e3e6ea;background:#f6f8fb}")
                .append(".sj{font-size:17px;font-weight:600;line-height:1.35;margin-bottom:8px;color:#111}")
                .append(".mt{font-size:12.5px;color:#5f6368;line-height:1.55}.mt b{color:#3c4043;font-weight:600}")
                .append(".cal{margin:10px 16px 0;padding:8px 12px;border-radius:8px;background:#fff7e0;border:1px solid #f2c94c;font-size:12.5px;color:#6b4e00}")
                .append(".bd{padding:14px 16px;overflow-wrap:anywhere}.bd img{max-width:100%;height:auto}.bd table{max-width:100%}")
                .append(".pl{white-space:pre-wrap;font-family:inherit;margin:0}")
                .append(".att{margin:0 16px 16px;padding:10px 12px;border:1px solid #e3e6ea;border-radius:8px;background:#f6f8fb;font-size:13px;line-height:1.7}.att span{color:#80868b}")
                .append("</style>").append(styles).append("</head><body>")
                .append("<div class=\"hd\"><div class=\"sj\">").append(esc(m.subject.isEmpty() ? "(tiada subjek)" : m.subject)).append("</div>")
                .append("<div class=\"mt\"><b>Daripada:</b> ").append(esc(m.from)).append("<br>");
        if (!m.to.isEmpty()) sb.append("<b>Kepada:</b> ").append(esc(m.to)).append("<br>");
        if (!m.cc.isEmpty()) sb.append("<b>Sk:</b> ").append(esc(m.cc)).append("<br>");
        sb.append("<b>Tarikh:</b> ").append(esc(m.date)).append("</div></div>");
        if (m.calendar.length() > 0) sb.append("<div class=\"cal\">📅 Emel ini mengandungi jemputan kalendar (.ics)</div>");
        sb.append("<div class=\"bd\">").append(body).append("</div>");
        if (!m.attachments.isEmpty()) {
            sb.append("<div class=\"att\"><b>📎 Lampiran (").append(m.attachments.size()).append(")</b>");
            for (String[] a : m.attachments) {
                long kb = Math.max(1, Long.parseLong(a[2]) / 1024);
                sb.append("<div>• ").append(esc(a[0])).append(" <span>(").append(kb >= 1024 ? (kb / 1024) + " MB" : kb + " KB").append(")</span></div>");
            }
            sb.append("</div>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    private static String sanitize(String h) {
        return h.replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<(iframe|object|embed|form|base|meta|link)[^>]*>(.*?</\\1>)?", "")
                .replaceAll("(?i)\\son\\w+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
                .replaceAll("(?i)javascript:", "");
    }
}
