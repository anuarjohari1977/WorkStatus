package my.fhs.workstatus;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Popup peringatan (skrin penuh / atas skrin kunci) bergaya kad kuning seperti contoh no. 5. */
public class ReminderActivity extends Activity {
    private Ringtone ring;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Intent data;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        data = getIntent();

        WebView w = new WebView(this);
        w.setBackgroundColor(Color.TRANSPARENT);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        w.addJavascriptInterface(new Pop(), "Pop");
        w.loadUrl("file:///android_asset/www/reminder.html");
        setContentView(w);

        try {
            ring = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
            if (ring != null) {
                ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                ring.play();
                h.postDelayed(this::stopRing, 30_000);
            }
        } catch (Exception ignored) { }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        data = intent;
        recreate();
    }

    private void stopRing() {
        try { if (ring != null && ring.isPlaying()) ring.stop(); } catch (Exception ignored) { }
    }

    @Override
    protected void onDestroy() {
        stopRing();
        super.onDestroy();
    }

    private void ack() {
        String key = data.getStringExtra("key");
        if (key == null) return;
        try {
            synchronized (Prefs.LOCK) {
                JSONArray q = Prefs.arr(this, "popup_queue");
                JSONArray nq = new JSONArray();
                for (int i = 0; i < q.length(); i++) {
                    JSONObject o = q.getJSONObject(i);
                    if (!key.equals(o.optString("key"))) nq.put(o);
                }
                Prefs.putNow(this, "popup_queue", nq.toString());
                JSONArray acked = Prefs.arr(this, "acked_reminders");
                acked.put(key);
                while (acked.length() > 500) acked.remove(0);
                Prefs.putNow(this, "acked_reminders", acked.toString());
            }
        } catch (Exception ignored) { }
        getSystemService(NotificationManager.class).cancel(key.hashCode());
    }

    class Pop {
        @JavascriptInterface
        public String getData() {
            JSONObject o = new JSONObject();
            try {
                String kind = data.getStringExtra("kind");
                long at = data.getLongExtra("meetingAt", 0);
                o.put("title", data.getStringExtra("title"));
                o.put("location", data.getStringExtra("location"));
                o.put("kind", kind);
                o.put("when", ReminderScheduler.describe(kind, at));
                o.put("meetingAt", at);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void dismiss() {
            h.post(() -> {
                stopRing();
                ack();
                finish();
            });
        }

        @JavascriptInterface
        public void open() {
            h.post(() -> {
                stopRing();
                ack();
                Intent i = new Intent(ReminderActivity.this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                i.putExtra("open_meeting", data.getStringExtra("id"));
                startActivity(i);
                finish();
            });
        }

        @JavascriptInterface
        public void snooze(int minutes) {
            h.post(() -> {
                stopRing();
                getSystemService(NotificationManager.class).cancel(String.valueOf(data.getStringExtra("key")).hashCode());
                Intent i = new Intent(ReminderActivity.this, ReminderReceiver.class);
                i.putExtras(data);
                i.setAction("my.fhs.workstatus.SNOOZE." + data.getStringExtra("key"));
                PendingIntent p = PendingIntent.getBroadcast(ReminderActivity.this, ("snz" + data.getStringExtra("key")).hashCode(), i,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
                long t = System.currentTimeMillis() + minutes * 60_000L;
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
                else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p);
                finish();
            });
        }
    }
}
