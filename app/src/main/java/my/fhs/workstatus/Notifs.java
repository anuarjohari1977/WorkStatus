package my.fhs.workstatus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

public final class Notifs {
    private Notifs() {}

    // v5.16: saluran SENYAP (tiada bunyi, tiada getaran) — hanya popup & notifikasi.
    // ID saluran baharu kerana Android tidak membenarkan bunyi saluran sedia ada diubah oleh app.
    public static final String CH_REMIND = "meeting_reminder_silent";
    public static final String CH_INFO = "info_silent";

    public static void ensureChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        for (String old : new String[]{"meeting_reminder", "info"}) {
            try { if (nm.getNotificationChannel(old) != null) nm.deleteNotificationChannel(old); } catch (Exception ignored) { }
        }
        if (nm.getNotificationChannel(CH_REMIND) == null) {
            // IMPORTANCE_HIGH = popup di atas skrin (heads-up) & skrin penuh, tetapi tanpa bunyi
            NotificationChannel ch = new NotificationChannel(CH_REMIND, "Peringatan mesyuarat", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Popup 1 hari dan 5 jam sebelum mesyuarat (senyap)");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setVibrationPattern(null);
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_INFO) == null) {
            NotificationChannel ch = new NotificationChannel(CH_INFO, "Makluman app", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Mesyuarat baru dikesan dari emel/WhatsApp, status sync (senyap)");
            ch.setSound(null, null);
            ch.enableVibration(false);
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
