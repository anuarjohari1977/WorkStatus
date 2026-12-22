package my.fhs.workstatus;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.ArrayList;

/** Pengecaman suara dalam app (SpeechRecognizer). Hasil dihantar ke JS melalui window.__voice(evt, text). */
public final class VoiceInput {
    static final int REQ_PERM = 13, REQ_INTENT = 78;
    private final Activity act;
    private final WebView web;
    private SpeechRecognizer sr;
    private long lastRms = 0;

    VoiceInput(Activity a, WebView w) {
        act = a;
        web = w;
    }

    void js(String evt, String data) {
        final String s = "window.__voice && window.__voice(" + JSONObject.quote(evt) + "," + JSONObject.quote(data == null ? "" : data) + ")";
        web.post(() -> web.evaluateJavascript(s, null));
    }

    private Intent intent(String lang) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        return i;
    }

    void start(String lang) {
        act.runOnUiThread(() -> {
            if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                act.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
                js("error", "Benarkan akses mikrofon, kemudian cuba lagi");
                return;
            }
            if (!SpeechRecognizer.isRecognitionAvailable(act)) {
                // sandaran: dialog suara Google
                try {
                    act.startActivityForResult(intent(lang), REQ_INTENT);
                } catch (Exception e) {
                    js("error", "Pengecaman suara tidak tersedia pada peranti ini");
                }
                return;
            }
            destroy();
            sr = SpeechRecognizer.createSpeechRecognizer(act);
            sr.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { js("ready", ""); }
                @Override public void onBeginningOfSpeech() { js("begin", ""); }
                @Override public void onRmsChanged(float v) {
                    long now = System.currentTimeMillis();
                    if (now - lastRms > 120) { lastRms = now; js("rms", String.valueOf(v)); }
                }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { js("end", ""); }
                @Override public void onError(int code) {
                    String m;
                    switch (code) {
                        case SpeechRecognizer.ERROR_NO_MATCH: m = "Tidak dapat dengar dengan jelas. Cuba lagi."; break;
                        case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: m = "Tiada suara dikesan."; break;
                        case SpeechRecognizer.ERROR_NETWORK: case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: m = "Ralat rangkaian (pengecaman suara)."; break;
                        case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: m = "Tiada kebenaran mikrofon."; break;
                        case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: m = "Mikrofon sedang digunakan."; break;
                        default: m = "Ralat suara (" + code + ")";
                    }
                    js("error", m);
                }
                @Override public void onResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    js("result", r == null || r.isEmpty() ? "" : r.get(0));
                }
                @Override public void onPartialResults(Bundle b) {
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r != null && !r.isEmpty()) js("partial", r.get(0));
                }
                @Override public void onEvent(int t, Bundle b) { }
            });
            sr.startListening(intent(lang));
        });
    }

    void stop() {
        act.runOnUiThread(() -> { if (sr != null) sr.stopListening(); });
    }

    void destroy() {
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) { }
            sr = null;
        }
    }

    /** Hasil dialog suara Google (sandaran). */
    void onIntentResult(int res, Intent data) {
        if (res != Activity.RESULT_OK || data == null) { js("error", "Dibatalkan"); return; }
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        js("result", r == null || r.isEmpty() ? "" : r.get(0));
    }
}
