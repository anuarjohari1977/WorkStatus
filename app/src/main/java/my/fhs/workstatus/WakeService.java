package my.fhs.workstatus;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;

/**
 * "Mod dengar" (eksperimen): perkhidmatan latar depan yang mendengar kata pemicu (lalai "status kerja").
 * Apabila disebut, app dibuka dan arahan selepas kata pemicu (cth. "status kerja email") terus dilaksanakan.
 */
public class WakeService extends Service {
    private static final int NID = 9301;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr;
    private boolean running = false;

    public static boolean canRun(Context c) {
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                && SpeechRecognizer.isRecognitionAvailable(c);
    }

    public static void startIfEnabled(Context c) {
        if (!Prefs.bool(c, "wake_on", false) || !canRun(c)) return;
        try {
            c.startForegroundService(new Intent(c, WakeService.class));
        } catch (Exception ignored) { }
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, WakeService.class));
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notifs.ensureChannels(this);
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 9302, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, Notifs.CH_INFO)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Status Kerja sedang mendengar")
                .setContentText("Sebut \"" + phrase(this) + "\" untuk buka app")
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(NID, n);
        if (!running) {
            running = true;
            h.post(this::listen);
        }
        return START_STICKY;
    }

    static String phrase(Context c) {
        String p = Prefs.get(c, "wake_phrase", "status kerja").trim();
        return p.isEmpty() ? "status kerja" : p;
    }

    static String norm(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private void listen() {
        if (!running) return;
        try {
            if (sr == null) {
                sr = SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle b) { }
                    @Override public void onBeginningOfSpeech() { }
                    @Override public void onRmsChanged(float v) { }
                    @Override public void onBufferReceived(byte[] b) { }
                    @Override public void onEndOfSpeech() { }
                    @Override public void onError(int code) {
                        long d = code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == SpeechRecognizer.ERROR_CLIENT ? 1500 : 250;
                        if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { stopSelf(); return; }
                        if (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || code == SpeechRecognizer.ERROR_CLIENT) recreate();
                        h.postDelayed(WakeService.this::listen, d);
                    }
                    @Override public void onResults(Bundle b) {
                        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (r != null) for (String t : r) if (check(t)) break;
                        h.postDelayed(WakeService.this::listen, 200);
                    }
                    @Override public void onPartialResults(Bundle b) { }
                    @Override public void onEvent(int t, Bundle b) { }
                });
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.get(this, "voice_lang", "ms-MY"));
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            sr.startListening(i);
        } catch (Exception e) {
            recreate();
            h.postDelayed(this::listen, 2000);
        }
    }

    private void recreate() {
        try { if (sr != null) sr.destroy(); } catch (Exception ignored) { }
        sr = null;
    }

    /** Kata pemicu dikesan? Buka app dengan baki arahan. */
    private boolean check(String said) {
        String s = norm(said), p = norm(phrase(this));
        int at = s.indexOf(p);
        if (at < 0) return false;
        String rest = s.substring(at + p.length()).trim();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        i.putExtra("voice_cmd", rest);
        i.putExtra("voice_listen", rest.isEmpty());
        boolean canBg = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(this);
        if (canBg) {
            try { startActivity(i); return true; } catch (Exception ignored) { }
        }
        // tanpa kebenaran "papar atas app lain": notifikasi skrin penuh
        PendingIntent pi = PendingIntent.getActivity(this, 9303, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, Notifs.CH_REMIND)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Status Kerja")
                .setContentText(rest.isEmpty() ? "Ketik untuk bercakap" : "Arahan: " + rest)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true)
                .build();
        getSystemService(NotificationManager.class).notify(9304, n);
        return true;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        recreate();
        super.onDestroy();
    }
}
