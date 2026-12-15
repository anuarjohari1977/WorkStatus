package my.fhs.workstatus;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

/** Dicetuskan oleh AlarmManager: papar notifikasi skrin penuh + masukkan ke giliran popup dalam app. */
public class ReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent in) {
        String key = in.getStringExtra("key");
        String id = in.getStringExtra("id");
        String kind = in.getStringExtra("kind");
        String title = in.getStringExtra("title");
        String loc = in.getStringExtra("location");
        long at = in.getLongExtra("meetingAt", 0);
        if (key == null) return;

        // giliran popup (dipapar oleh app jika pengguna buka app dan belum tutup popup)
        try {
            synchronized (Prefs.LOCK) {
                JSONArray q = Prefs.arr(c, "popup_queue");
                JSONArray nq = new JSONArray();
                for (int i = 0; i < q.length(); i++) {
                    JSONObject o = q.getJSONObject(i);
                    if (!key.equals(o.optString("key"))) nq.put(o);
                }
                JSONObject o = new JSONObject();
                o.put("key", key);
                o.put("id", id);
                o.put("kind", kind);
                o.put("title", title);
                o.put("location", loc);
                o.put("meetingAt", at);
                o.put("firedAt", System.currentTimeMillis());
                nq.put(o);
                Prefs.putNow(c, "popup_queue", nq.toString());
            }
        } catch (Exception ignored) { }

        Notifs.ensureChannels(c);
        String body = ReminderScheduler.describe(kind, at) + (loc == null || loc.isEmpty() ? "" : "\n📍 " + loc);

        Intent pop = new Intent(c, ReminderActivity.class);
        pop.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        pop.putExtras(in);
        int nid = key.hashCode();
        PendingIntent full = PendingIntent.getActivity(c, nid, pop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(c, Notifs.CH_REMIND)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("🔔 Mesyuarat: " + title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_ALARM)
                .setColor(0xFFFFB020)
                .setAutoCancel(true)
                .setContentIntent(full)
                .setFullScreenIntent(full, true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        c.getSystemService(NotificationManager.class).notify(nid, n);
    }
}
