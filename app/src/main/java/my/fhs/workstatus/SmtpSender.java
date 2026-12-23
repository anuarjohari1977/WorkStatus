package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Hantar emel melalui SMTP (SSL 465 atau STARTTLS 587) dengan akaun emel yang sama seperti IMAP.
 * Kandungan HTML + teks, banner FHSB sebaris (cid:footer) di bawah setiap emel, dan
 * salinan disimpan ke folder Sent melalui IMAP APPEND.
 */
public final class SmtpSender {
    private SmtpSender() {}

    private static String enc(String s) {
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    private static boolean ascii(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 126) return false;
        return true;
    }

    private static String hdr(String s) {
        return ascii(s) ? s : enc(s);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static List<String> addrs(String list) {
        List<String> out = new ArrayList<>();
        if (list == null) return out;
        for (String p : list.split("[,;]")) {
            String e = MailStore.emailOf(p.trim());
            if (!e.isEmpty()) out.add(e);
        }
        return out;
    }

    private static String b64lines(byte[] b) {
        return Base64.getMimeEncoder(76, "\r\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(b);
    }

    /** Tandatangan lalai (boleh diubah di Tetapan → mail_sig). */
    static final String DEFAULT_SIG = "KHAIRUL ANUAR JOHARI\nTECHNICAL DIRECTOR\nDEVOPS AND IT SECURITY\nFARADISSE HIGH SDN BHD\n"
            + "Phone: +6.018.374.6912\nvir.card: https://fhsbatwork.com.my/anuarjohari";

    static String signature(Context c) {
        return Prefs.get(c, "mail_sig", DEFAULT_SIG).replace("\r\n", "\n").trim();
    }

    private static String linkify(String escaped) {
        return escaped.replaceAll("(https?://[^\\s<]+)", "<a href=\"$1\" style=\"color:#1a5fb4\">$1</a>");
    }

    /**
     * Tandatangan HTML di atas banner:
     * baris 1–2 tebal; baris 3–4 tebal & 5% lebih kecil; baris 5 dan seterusnya biasa.
     */
    static String signatureHtml(Context c) {
        String sig = signature(c);
        if (sig.isEmpty()) return "";
        StringBuilder h = new StringBuilder("<div style=\"margin-top:18px;font-family:Arial,Helvetica,sans-serif;color:#222;line-height:1.45\">");
        String[] lines = sig.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i].trim();
            if (ln.isEmpty()) continue;
            String style = i == 0 ? "font-family:Arial,Helvetica,sans-serif;font-weight:bold;font-size:15.4px"
                    : i < 2 ? "font-weight:bold;font-size:14px"
                    : i < 4 ? "font-weight:bold;font-size:13.3px"
                    : "font-weight:normal;font-size:14px";
            h.append("<div style=\"").append(style).append("\">").append(linkify(esc(ln))).append("</div>");
        }
        return h.append("</div>").toString();
    }

    /** Penafian di bawah banner: font kecil, kelabu; "CONFIDENTIAL & PRIVILEGED" dan "Faradisse High Sdn Bhd" tebal. */
    static final String DISC_P2 = "This e-mail and any attachments are CONFIDENTIAL, may contain legally privileged information, and are intended solely for the named recipient(s). If you are not the intended recipient, any use, copying, disclosure, distribution, forwarding or action taken in reliance on its contents is strictly prohibited and may be unlawful. Please notify the sender immediately and permanently delete this e-mail, including all copies, from your system.";
    static final String DISC_P3 = "(FHSB) accepts no liability for any damage, loss or consequence arising from the receipt or use of this e-mail, including any virus or malicious software. Recipients are responsible for carrying out their own security checks. Any views or opinions expressed are those of the sender and do not necessarily represent FHSB's official position unless expressly stated and authorised by the company. This e-mail does not constitute a binding contract or commitment unless confirmed in writing by an authorised representative of FHSB.";

    static String disclaimerHtml() {
        String p = "margin:0 0 8px;font-family:Arial,Helvetica,sans-serif;font-size:11px;line-height:1.4;color:#8a8a8a";
        return "<div style=\"margin-top:14px\">"
                + "<p style=\"" + p + "\"><b>CONFIDENTIAL &amp; PRIVILEGED.</b><br>" + esc(DISC_P2) + "</p>"
                + "<p style=\"" + p + "\"><b>Faradisse High Sdn Bhd</b> " + esc(DISC_P3) + "</p></div>";
    }

    static String disclaimerText() {
        return "CONFIDENTIAL & PRIVILEGED.\n" + DISC_P2 + "\n\nFaradisse High Sdn Bhd " + DISC_P3;
    }

    static byte[] footer(Context c) {
        try (InputStream in = c.getAssets().open("www/footer_fhsb.jpg")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /** Bina mesej MIME lengkap. m: {to, cc, subject, body, inReplyTo, references, quote, quoteHeader} */
    static String buildMime(Context c, String from, JSONObject m) {
        String boundaryRel = "rel_" + UUID.randomUUID().toString().replace("-", "");
        String boundaryAlt = "alt_" + UUID.randomUUID().toString().replace("-", "");
        String body = m.optString("body").replace("\r\n", "\n");
        String quote = m.optString("quote");
        String qh = m.optString("quoteHeader");
        boolean withFooter = Prefs.bool(c, "mail_footer", true);
        byte[] img = withFooter ? footer(c) : null;

        StringBuilder html = new StringBuilder("<html><body style=\"font-family:Arial,Helvetica,sans-serif;font-size:14px;color:#222\">");
        for (String para : body.split("\n\n")) html.append("<p style=\"margin:0 0 12px\">").append(esc(para).replace("\n", "<br>")).append("</p>");
        html.append(signatureHtml(c));
        if (img != null) {
            html.append("<div style=\"margin-top:18px\"><img src=\"cid:footer_fhsb\" alt=\"Faradisse High Sdn Bhd\" width=\"600\" style=\"max-width:100%;height:auto;display:block\"></div>");
        }
        html.append(disclaimerHtml());
        if (!quote.isEmpty()) {
            html.append("<div style=\"margin-top:18px;border-top:1px solid #ccc;padding-top:10px;color:#555\">")
                    .append("<div style=\"font-size:12px;margin-bottom:6px\">").append(esc(qh)).append("</div>")
                    .append("<blockquote style=\"margin:0 0 0 6px;padding-left:10px;border-left:3px solid #ccc;white-space:pre-wrap\">")
                    .append(esc(quote.length() > 20000 ? quote.substring(0, 20000) + "…" : quote)).append("</blockquote></div>");
        }
        html.append("</body></html>");
        String sigTxt = signature(c);
        String plain = body + (sigTxt.isEmpty() ? "" : "\n\n" + sigTxt) + "\n\n" + disclaimerText() + (quote.isEmpty() ? "" : "\n\n" + qh + "\n> " + quote.replace("\n", "\n> "));

        String msgId = "<" + UUID.randomUUID() + "@statuskerja.fhsb>";
        String date = new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.ENGLISH).format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append("Date: ").append(date).append("\r\n");
        sb.append("From: ").append(hdr(Prefs.get(c, "mail_name", ""))).append(Prefs.get(c, "mail_name", "").isEmpty() ? "" : " ").append("<").append(from).append(">\r\n");
        sb.append("To: ").append(String.join(", ", addrs(m.optString("to")))).append("\r\n");
        List<String> cc = addrs(m.optString("cc"));
        if (!cc.isEmpty()) sb.append("Cc: ").append(String.join(", ", cc)).append("\r\n");
        sb.append("Subject: ").append(hdr(m.optString("subject"))).append("\r\n");
        sb.append("Message-ID: ").append(msgId).append("\r\n");
        if (!m.optString("inReplyTo").isEmpty()) sb.append("In-Reply-To: ").append(m.optString("inReplyTo")).append("\r\n");
        if (!m.optString("references").isEmpty()) sb.append("References: ").append(m.optString("references")).append("\r\n");
        sb.append("MIME-Version: 1.0\r\n");
        sb.append("X-Mailer: StatusKerja\r\n");
        sb.append("Content-Type: multipart/related; boundary=\"").append(boundaryRel).append("\"\r\n\r\n");
        sb.append("--").append(boundaryRel).append("\r\n");
        sb.append("Content-Type: multipart/alternative; boundary=\"").append(boundaryAlt).append("\"\r\n\r\n");
        sb.append("--").append(boundaryAlt).append("\r\n");
        sb.append("Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n");
        sb.append(b64lines(plain.getBytes(StandardCharsets.UTF_8))).append("\r\n");
        sb.append("--").append(boundaryAlt).append("\r\n");
        sb.append("Content-Type: text/html; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n");
        sb.append(b64lines(html.toString().getBytes(StandardCharsets.UTF_8))).append("\r\n");
        sb.append("--").append(boundaryAlt).append("--\r\n");
        if (img != null) {
            sb.append("--").append(boundaryRel).append("\r\n");
            sb.append("Content-Type: image/jpeg; name=\"fhsb.jpg\"\r\nContent-Transfer-Encoding: base64\r\n");
            sb.append("Content-ID: <footer_fhsb>\r\nContent-Disposition: inline; filename=\"fhsb.jpg\"\r\n\r\n");
            sb.append(b64lines(img)).append("\r\n");
        }
        sb.append("--").append(boundaryRel).append("--\r\n");
        return sb.toString();
    }

    // ---------- SMTP ----------
    private static final class Conn {
        Socket s;
        BufferedReader in;
        OutputStream out;

        void open(Socket sock) throws Exception {
            s = sock;
            s.setSoTimeout(60000);
            in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            out = s.getOutputStream();
        }

        String read() throws Exception {
            StringBuilder all = new StringBuilder();
            String line;
            do {
                line = in.readLine();
                if (line == null) throw new Exception("SMTP: sambungan terputus");
                all.append(line).append('\n');
            } while (line.length() > 3 && line.charAt(3) == '-');
            return all.toString();
        }

        String cmd(String c, int... ok) throws Exception {
            out.write((c + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            String r = read();
            int code = Integer.parseInt(r.substring(0, 3));
            for (int k : ok) if (k == code) return r;
            String safe = c.startsWith("AUTH") || c.length() > 40 && !c.startsWith("MAIL") && !c.startsWith("RCPT") ? c.split(" ")[0] : c;
            throw new Exception("SMTP " + safe + " → " + r.trim());
        }
    }

    public static JSONObject send(Context c, JSONObject m) {
        JSONObject res = new JSONObject();
        Conn k = new Conn();
        try {
            String user = Prefs.get(c, "imap_user", "").trim();
            String pass = Prefs.get(c, "smtp_pass", "").isEmpty() ? Prefs.get(c, "imap_pass", "") : Prefs.get(c, "smtp_pass", "");
            String host = Prefs.get(c, "smtp_host", "").trim();
            if (host.isEmpty()) host = Prefs.get(c, "imap_host", "").trim();
            int port = Prefs.integer(c, "smtp_port", 465);
            if (user.isEmpty() || pass.isEmpty() || host.isEmpty()) throw new Exception("Tetapan emel (pelayan/emel/kata laluan) belum lengkap");
            List<String> rcpt = addrs(m.optString("to"));
            rcpt.addAll(addrs(m.optString("cc")));
            if (rcpt.isEmpty()) throw new Exception("Tiada penerima");

            if (port == 465) {
                SSLSocket ss = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
                ss.connect(new InetSocketAddress(host, port), 20000);
                ss.startHandshake();
                k.open(ss);
            } else {
                Socket plain = new Socket();
                plain.connect(new InetSocketAddress(host, port), 20000);
                k.open(plain);
            }
            String greet = k.read();
            if (!greet.startsWith("220")) throw new Exception("SMTP tidak sedia: " + greet.trim());
            String ehlo = k.cmd("EHLO statuskerja.app", 250);
            if (port != 465) {
                if (!ehlo.toUpperCase(Locale.ROOT).contains("STARTTLS")) throw new Exception("Server tidak menyokong STARTTLS — guna port 465");
                k.cmd("STARTTLS", 220);
                SSLSocket ss = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(k.s, host, port, true);
                ss.startHandshake();
                k.open(ss);
                k.cmd("EHLO statuskerja.app", 250);
            }
            String auth = Base64.getEncoder().encodeToString(("\0" + user + "\0" + pass).getBytes(StandardCharsets.UTF_8));
            try {
                k.cmd("AUTH PLAIN " + auth, 235);
            } catch (Exception e) {
                k.cmd("AUTH LOGIN", 334);
                k.cmd(Base64.getEncoder().encodeToString(user.getBytes(StandardCharsets.UTF_8)), 334);
                k.cmd(Base64.getEncoder().encodeToString(pass.getBytes(StandardCharsets.UTF_8)), 235);
            }
            k.cmd("MAIL FROM:<" + user + ">", 250);
            for (String r : rcpt) k.cmd("RCPT TO:<" + r + ">", 250, 251);
            k.cmd("DATA", 354);
            String mime = buildMime(c, user, m);
            // dot-stuffing
            StringBuilder data = new StringBuilder();
            for (String line : mime.split("\r\n", -1)) data.append(line.startsWith(".") ? "." + line : line).append("\r\n");
            k.out.write(data.toString().getBytes(StandardCharsets.UTF_8));
            k.cmd(".", 250);
            try { k.cmd("QUIT", 221); } catch (Exception ignored) { }
            res.put("ok", true);
            res.put("sent", rcpt.size());
            // salinan ke folder Sent (tidak menggagalkan penghantaran jika ralat)
            try {
                String folder = EmailScanner.appendToSent(c, mime);
                res.put("savedTo", folder);
            } catch (Exception e) {
                res.put("sentCopyError", e.getMessage());
            }
        } catch (Exception e) {
            try {
                res.put("ok", false);
                res.put("error", e.getMessage() == null ? e.toString() : e.getMessage());
            } catch (Exception ignored) { }
        } finally {
            try { if (k.s != null) k.s.close(); } catch (Exception ignored) { }
        }
        return res;
    }
}
