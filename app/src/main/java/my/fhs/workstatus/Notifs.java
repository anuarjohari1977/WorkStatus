package my.fhs.workstatus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;

public final class Notifs {
    private Notifs() {}

    public static final String CH_REMIND = "meeting_reminder";
    public static final String CH_INFO = "info";

    public static void ensureChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH_REMIND) == null) {
            NotificationChannel ch = new NotificationChannel(CH_REMIND, "Peringatan mesyuarat", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Popup 1 hari dan 5 jam sebelum mesyuarat");
            ch.enableVibration(true);
            ch.setVibrationPattern(new long[]{0, 400, 200, 400, 200, 800});
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_INFO) == null) {
            NotificationChannel ch = new NotificationChannel(CH_INFO, "Makluman app", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Mesyuarat baru dikesan dari emel, status sync");
            nm.createNotificationChannel(ch);
        }
    }

    public static void info(Context c, int id, String title, String text) {
        ensureChannels(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 7000 + id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CH_INFO)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setColor(0xFF00E5FF)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        c.getSystemService(NotificationManager.class).notify(id, n);
    }

    /** Mesyuarat baharu dikesan dalam group WhatsApp. */
    public static void waMeeting(Context c, String group, org.json.JSONArray found) {
        try {
            org.json.JSONObject m = found.getJSONObject(0);
            String t = m.optString("title") + " · " + m.optString("date") + (m.optString("start_time").isEmpty() ? "" : " " + m.optString("start_time"));
            if (found.length() > 1) t += " (+" + (found.length() - 1) + ")";
            info(c, 7300 + Math.abs(group.hashCode() % 500), "📅 Mesyuarat dari WhatsApp: " + group, t);
        } catch (Exception ignored) { }
    }
}
