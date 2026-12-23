package my.fhs.workstatus;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Panggilan Claude API (Anthropic Messages API) untuk analisis emel dan laporan. */
public final class ClaudeClient {
    private ClaudeClient() {}

    public static final String DEFAULT_MODEL = "claude-haiku-5-5";

    public static boolean configured(Context c) {
        return !Prefs.get(c, "claude_key", "").trim().isEmpty();
    }

    public static String complete(Context c, String system, String user, int maxTokens) throws Exception {
        String key = Prefs.get(c, "claude_key", "").trim();
        if (key.isEmpty()) throw new Exception("Kunci Claude API belum diisi di Tetapan");
        String model = Prefs.get(c, "claude_model", DEFAULT_MODEL).trim();
        if (model.isEmpty()) model = DEFAULT_MODEL;

        JSONObject req = new JSONObject();
        req.put("model", model);
        req.put("max_tokens", maxTokens);
        if (system != null && !system.isEmpty()) req.put("system", system);
        JSONArray msgs = new JSONArray();
        JSONObject m = new JSONObject();
        m.put("role", "user");
        m.put("content", user);
        msgs.put(m);
        req.put("messages", msgs);

        JSONObject h = new JSONObject();
        h.put("x-api-key", key);
        h.put("anthropic-version", "2023-06-01");
        h.put("content-type", "application/json");

        JSONObject r = Http.request("POST", "https://api.anthropic.com/v1/messages", h, req.toString(), 90000);
        int st = r.optInt("status");
        if (st != 200) {
            String msg = r.optString("error", "");
            try {
                JSONObject e = new JSONObject(r.optString("body"));
                msg = e.getJSONObject("error").optString("message", msg);
            } catch (Exception ignored) { }
            throw new Exception("Claude API HTTP " + st + (msg.isEmpty() ? "" : ": " + msg));
        }
        JSONObject resp = new JSONObject(r.optString("body"));
        JSONArray content = resp.getJSONArray("content");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject blk = content.getJSONObject(i);
            if ("text".equals(blk.optString("type"))) sb.append(blk.optString("text"));
        }
        return sb.toString();
    }

    /** Ekstrak mesyuarat daripada satu emel. Pulangkan JSONArray mesyuarat (boleh kosong). */
    public static JSONArray extractMeetings(Context c, String subject, String from, String date, String body) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd (EEEE) HH:mm", new Locale("ms", "MY"));
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kuala_Lumpur"));
        String today = f.format(new Date());
        if (body.length() > 12000) body = body.substring(0, 12000);

        String system = "Anda pembantu yang mengekstrak maklumat mesyuarat daripada emel kerja (Bahasa Melayu atau Inggeris). "
                + "Balas HANYA dengan satu objek JSON yang sah, tanpa teks lain dan tanpa markdown.";
        String user = "Masa sekarang: " + today + ", zon waktu Asia/Kuala_Lumpur.\n"
                + "Tentukan sama ada emel di bawah mengandungi jemputan, makluman, pindaan atau pembatalan MESYUARAT "
                + "(meeting, mesyuarat, perbincangan, taklimat, bengkel, workshop, perjumpaan, sesi, Teams/Zoom/Webex/Google Meet invite, kalendar .ics).\n"
                + "Jika ya, ekstrak setiap mesyuarat. Tukar tarikh relatif (esok, Khamis ini, next Monday) kepada tarikh sebenar.\n"
                + "Format jawapan:\n"
                + "{\"is_meeting\": true|false, \"meetings\": [{\"title\": \"tajuk ringkas\", \"date\": \"YYYY-MM-DD\", "
                + "\"start_time\": \"HH:MM atau kosong\", \"end_time\": \"HH:MM atau kosong\", \"location\": \"tempat atau pautan\", "
                + "\"organizer\": \"penganjur/pengerusi\", \"project\": \"nama projek jika jelas, jika tidak kosong\", "
                + "\"notes\": \"agenda atau ringkasan 1-2 ayat\", \"cancelled\": false}]}\n"
                + "Jika bukan mesyuarat, balas {\"is_meeting\": false, \"meetings\": []}.\n\n"
                + "SUBJEK: " + subject + "\nDARIPADA: " + from + "\nTARIKH EMEL: " + date + "\n\nKANDUNGAN:\n" + body;

        String out = complete(c, system, user, 2500);
        int a = out.indexOf('{');
        int b = out.lastIndexOf('}');
        if (a < 0 || b <= a) return new JSONArray();
        JSONObject j = new JSONObject(out.substring(a, b + 1));
        if (!j.optBoolean("is_meeting", false)) return new JSONArray();
        JSONArray ms = j.optJSONArray("meetings");
        return ms == null ? new JSONArray() : ms;
    }

    /** Ringkaskan agenda mesyuarat daripada jemputan kalendar + kandungan emel. */
    public static String summarizeAgenda(Context c, String title, String description, String body) throws Exception {
        String src = (description == null ? "" : description) + "\n\n" + (body == null ? "" : body);
        src = src.trim();
        if (src.length() < 40) return description == null ? "" : description.trim();
        if (src.length() > 8000) src = src.substring(0, 8000);
        String system = "Anda setiausaha mesyuarat. Tulis dalam Bahasa Melayu, teks biasa tanpa markdown.";
        String user = "Daripada jemputan mesyuarat di bawah, tulis AGENDA ringkas (maksimum 6 poin bermula dengan •), "
                + "diikuti satu baris 'Persediaan:' jika ada dokumen/tindakan yang perlu disediakan, dan satu baris 'Pautan:' "
                + "jika ada pautan Teams/Zoom/Meet. Abaikan teks boilerplate (Microsoft Teams Need help?, Meeting ID, Passcode, disclaimer). "
                + "Jika tiada agenda dinyatakan, tulis '• (Agenda tidak dinyatakan dalam jemputan)'.\n\n"
                + "TAJUK: " + title + "\n\nKANDUNGAN:\n" + src;
        return complete(c, system, user, 500).trim();
    }
}
