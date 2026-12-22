package my.fhs.workstatus;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Paparan lampiran emel (baca sahaja). Lampiran diambil dari pelayan emel hanya bila dibuka,
 * dipegang dalam memori, dan TIDAK disimpan secara automatik. Pengguna pilih: Simpan di Box atau Padam.
 *   gambar  -> dipapar terus
 *   PDF     -> setiap halaman dilukis (PdfRenderer) menjadi gambar
 *   Word / Excel / PowerPoint (docx/xlsx/pptx) -> teks & jadual
 *   teks / csv / html / eml -> teks
 */
public final class AttachView {
    private AttachView() {}

    /** Lampiran yang sedang dibuka (memori sahaja). */
    static byte[] bytes;
    static String name = "", type = "", mailId = "";
    static int index = -1;
    private static PdfRenderer pdf;
    private static ParcelFileDescriptor pfd;
    private static File pdfTmp;

    public static synchronized JSONObject open(Context c, String id, int idx) throws Exception {
        discard();
        String[] meta = new String[2];
        byte[] b = EmailScanner.fetchAttachment(c, id, idx, meta);
        JSONObject r = render(c, b, meta[0], meta[1]);
        mailId = id;
        index = idx;
        return r;
    }

    /** Papar fail daripada bait (lampiran emel atau lampiran fail dalam Box). */
    public static synchronized JSONObject render(Context c, byte[] b, String fname, String ftype) throws Exception {
        discard();
        bytes = b;
        name = fname == null ? "" : fname;
        type = ftype == null ? "" : ftype.toLowerCase(Locale.ROOT);
        JSONObject r = new JSONObject();
        r.put("ok", true);
        r.put("name", name);
        r.put("type", type);
        r.put("size", b.length);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (type.startsWith("image/") || ext.matches("jpe?g|png|gif|webp|bmp")) {
            String mime = type.startsWith("image/") ? type : "image/" + (ext.equals("jpg") ? "jpeg" : ext);
            r.put("kind", "image");
            r.put("data", "data:" + mime + ";base64," + java.util.Base64.getEncoder().encodeToString(b));
        } else if (type.contains("pdf") || ext.equals("pdf")) {
            r.put("kind", "pdf");
            r.put("pages", openPdf(c));
        } else if (ext.equals("docx")) {
            r.put("kind", "html");
            r.put("html", docx(b));
        } else if (ext.equals("xlsx")) {
            r.put("kind", "html");
            r.put("html", xlsx(b));
        } else if (ext.equals("pptx")) {
            r.put("kind", "html");
            r.put("html", pptx(b));
        } else if (type.startsWith("text/html") || ext.matches("html?")) {
            r.put("kind", "htmldoc");
            r.put("html", new String(b, StandardCharsets.UTF_8));
        } else if (type.startsWith("text/") || type.contains("json") || type.contains("xml") || type.contains("rfc822")
                || ext.matches("txt|csv|log|json|xml|eml|md|ini|cfg|conf")) {
            r.put("kind", "text");
            String t = new String(b, StandardCharsets.UTF_8);
            r.put("text", t.length() > 400000 ? t.substring(0, 400000) + "\n…" : t);
        } else {
            r.put("kind", "none");
        }
        return r;
    }

    /** Buang lampiran dari memori (tiada apa disimpan). */
    public static synchronized void discard() {
        bytes = null;
        name = "";
        type = "";
        mailId = "";
        index = -1;
        try { if (pdf != null) pdf.close(); } catch (Exception ignored) { }
        try { if (pfd != null) pfd.close(); } catch (Exception ignored) { }
        pdf = null;
        pfd = null;
        if (pdfTmp != null) pdfTmp.delete();
        pdfTmp = null;
    }

    // ------------------------------------------------------------------ PDF

    private static int openPdf(Context c) throws Exception {
        // PdfRenderer perlukan fail: salinan sementara dalam cache, dipadam bila lampiran ditutup/dipadam
        pdfTmp = new File(c.getCacheDir(), "lampiran_paparan.pdf");
        try (FileOutputStream o = new FileOutputStream(pdfTmp)) { o.write(bytes); }
        pfd = ParcelFileDescriptor.open(pdfTmp, ParcelFileDescriptor.MODE_READ_ONLY);
        pdf = new PdfRenderer(pfd);
        return pdf.getPageCount();
    }

    /** Lukis satu halaman PDF sebagai JPEG (data URI). */
    public static synchronized String pdfPage(int n, int width) {
        if (pdf == null || n < 0 || n >= pdf.getPageCount()) return "";
        PdfRenderer.Page pg = pdf.openPage(n);
        try {
            int w = Math.max(600, Math.min(width, 1600));
            int h = Math.max(1, (int) ((long) w * pg.getHeight() / Math.max(1, pg.getWidth())));
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bm.eraseColor(Color.WHITE);
            pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 82, bo);
            bm.recycle();
            return "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bo.toByteArray());
        } finally {
            pg.close();
        }
    }

    // ------------------------------------------------------------------ Office (OOXML)

    private static Map<String, String> unzip(byte[] b, String prefix) throws Exception {
        Map<String, String> out = new TreeMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (!e.getName().startsWith(prefix) || !e.getName().endsWith(".xml")) continue;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = z.read(buf)) > 0) bo.write(buf, 0, n);
                out.put(e.getName(), new String(bo.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String unxml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    private static final Pattern W_P = Pattern.compile("(?s)<w:p[ >].*?</w:p>|<w:tbl>.*?</w:tbl>");
    private static final Pattern W_T = Pattern.compile("(?s)<w:t(?: [^>]*)?>(.*?)</w:t>");

    static String docx(byte[] b) throws Exception {
        String xml = unzip(b, "word/document.xml").getOrDefault("word/document.xml", "");
        StringBuilder sb = new StringBuilder();
        Matcher m = W_P.matcher(xml);
        while (m.find()) {
            String blk = m.group();
            if (blk.startsWith("<w:tbl")) {
                sb.append("<table>");
                Matcher tr = Pattern.compile("(?s)<w:tr[ >].*?</w:tr>").matcher(blk);
                while (tr.find()) {
                    sb.append("<tr>");
                    Matcher tc = Pattern.compile("(?s)<w:tc>.*?</w:tc>").matcher(tr.group());
                    while (tc.find()) sb.append("<td>").append(esc(runs(tc.group()))).append("</td>");
                    sb.append("</tr>");
                }
                sb.append("</table>");
            } else {
                String t = runs(blk);
                boolean head = blk.contains("w:val=\"Heading") || blk.contains("w:val=\"Title");
                sb.append(head ? "<h3>" : "<p>").append(t.isEmpty() ? "&nbsp;" : esc(t)).append(head ? "</h3>" : "</p>");
            }
        }
        return sb.length() == 0 ? "<p>(dokumen kosong)</p>" : sb.toString();
    }

    private static String runs(String xml) {
        StringBuilder t = new StringBuilder();
        Matcher r = W_T.matcher(xml.replaceAll("<w:tab/>", "<w:t>\t</w:t>").replaceAll("<w:br/>", "<w:t>\n</w:t>"));
        while (r.find()) t.append(unxml(r.group(1)));
        return t.toString();
    }

    static String xlsx(byte[] b) throws Exception {
        Map<String, String> f = unzip(b, "xl/");
        List<String> shared = new ArrayList<>();
        Matcher si = Pattern.compile("(?s)<si>(.*?)</si>").matcher(f.getOrDefault("xl/sharedStrings.xml", ""));
        while (si.find()) {
            StringBuilder t = new StringBuilder();
            Matcher tt = Pattern.compile("(?s)<t(?: [^>]*)?>(.*?)</t>").matcher(si.group(1));
            while (tt.find()) t.append(unxml(tt.group(1)));
            shared.add(t.toString());
        }
        // nama helaian
        List<String> names = new ArrayList<>();
        Matcher sn = Pattern.compile("<sheet [^>]*name=\"([^\"]*)\"").matcher(f.getOrDefault("xl/workbook.xml", ""));
        while (sn.find()) names.add(unxml(sn.group(1)));
        StringBuilder sb = new StringBuilder();
        int si2 = 0;
        for (Map.Entry<String, String> e : sortedSheets(f).entrySet()) {
            String nm = si2 < names.size() ? names.get(si2) : e.getKey().replaceAll(".*/", "").replace(".xml", "");
            si2++;
            sb.append("<h3>").append(esc(nm)).append("</h3><div class=\"tw\"><table>");
            Matcher row = Pattern.compile("(?s)<row[ >].*?</row>").matcher(e.getValue());
            int rows = 0;
            while (row.find() && rows < 2000) {
                rows++;
                Map<Integer, String> cells = new LinkedHashMap<>();
                int maxCol = -1;
                Matcher cm = Pattern.compile("(?s)<c ([^>]*?)(?:/>|>(.*?)</c>)").matcher(row.group());
                while (cm.find()) {
                    String attrs = cm.group(1), inner = cm.group(2) == null ? "" : cm.group(2);
                    Matcher ref = Pattern.compile("r=\"([A-Z]+)\\d+\"").matcher(attrs);
                    int col = ref.find() ? colIndex(ref.group(1)) : maxCol + 1;
                    Matcher v = Pattern.compile("(?s)<v>(.*?)</v>").matcher(inner);
                    String val = "";
                    if (attrs.contains("t=\"s\"") && v.find()) {
                        try { val = shared.get(Integer.parseInt(v.group(1).trim())); } catch (Exception ignored) { }
                    } else if (attrs.contains("t=\"inlineStr\"")) {
                        Matcher it = Pattern.compile("(?s)<t(?: [^>]*)?>(.*?)</t>").matcher(inner);
                        while (it.find()) val += unxml(it.group(1));
                    } else if (v.find()) val = unxml(v.group(1));
                    cells.put(col, val);
                    maxCol = Math.max(maxCol, col);
                }
                sb.append("<tr>");
                for (int i = 0; i <= Math.min(maxCol, 60); i++) sb.append("<td>").append(esc(cells.getOrDefault(i, ""))).append("</td>");
                sb.append("</tr>");
            }
            sb.append("</table></div>");
        }
        return sb.length() == 0 ? "<p>(tiada data)</p>" : sb.toString();
    }

    private static Map<String, String> sortedSheets(Map<String, String> f) {
        Map<String, String> m = new TreeMap<>((a, b) -> Integer.compare(num(a), num(b)));
        for (Map.Entry<String, String> e : f.entrySet())
            if (e.getKey().matches("xl/worksheets/sheet\\d+\\.xml")) m.put(e.getKey(), e.getValue());
        return m;
    }

    private static int num(String s) {
        Matcher m = Pattern.compile("(\\d+)\\.xml$").matcher(s);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static int colIndex(String letters) {
        int n = 0;
        for (char ch : letters.toCharArray()) n = n * 26 + (ch - 'A' + 1);
        return n - 1;
    }

    static String pptx(byte[] b) throws Exception {
        Map<String, String> f = unzip(b, "ppt/slides/");
        Map<String, String> slides = new TreeMap<>((x, y) -> Integer.compare(num(x), num(y)));
        for (Map.Entry<String, String> e : f.entrySet()) if (e.getKey().matches("ppt/slides/slide\\d+\\.xml")) slides.put(e.getKey(), e.getValue());
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (String xml : slides.values()) {
            i++;
            sb.append("<div class=\"slide\"><div class=\"sn\">Slaid ").append(i).append("</div>");
            Matcher p = Pattern.compile("(?s)<a:p>.*?</a:p>").matcher(xml);
            while (p.find()) {
                StringBuilder t = new StringBuilder();
                Matcher r = Pattern.compile("(?s)<a:t>(.*?)</a:t>").matcher(p.group());
                while (r.find()) t.append(unxml(r.group(1)));
                if (t.length() > 0) sb.append("<p>").append(esc(t.toString())).append("</p>");
            }
            sb.append("</div>");
        }
        return sb.length() == 0 ? "<p>(tiada slaid)</p>" : sb.toString();
    }

    // ------------------------------------------------------------------ simpan di Box

    /** Muat naik lampiran yang sedang dibuka ke Box. Pulangkan nama fail di Box. */
    public static synchronized String saveToBox(Context c) throws Exception {
        if (bytes == null) throw new Exception("Tiada lampiran dibuka");
        JSONObject m = MailStore.get(c, mailId);
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date(m.optLong("ts", System.currentTimeMillis())));
        String safe = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_").trim();
        if (safe.isEmpty()) safe = "lampiran";
        String file = "LAMPIRAN_" + day + "_" + safe;
        int st = MailDb.putFile(c, file, bytes, type.isEmpty() ? "application/octet-stream" : type);
        if (st < 200 || st >= 300) throw new Exception(st == 0 ? "Tiada sambungan ke Box" : st == 401 ? "Kata laluan share Box salah"
                : st == 403 ? "Share Box tiada kebenaran edit" : "Gagal simpan (HTTP " + st + ")");
        // tanda lampiran ini sudah disimpan (dipapar ✓ Box)
        try {
            JSONObject saved = new JSONObject(m.optString("attBox", "{}").isEmpty() ? "{}" : m.optString("attBox", "{}"));
            saved.put(String.valueOf(index), file);
            MailStore.update(c, mailId, "attBox", saved.toString());
        } catch (Exception ignored) { }
        return file;
    }
}
