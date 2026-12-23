package my.fhs.workstatus;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.provider.MediaStore;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Hos UI (HTML/JS dalam assets/www) + jambatan native. */
public class MainActivity extends Activity {
    WebView web;
    Bridge bridge;
    private ValueCallback<Uri[]> fileCb;
    private Uri cameraUri;
    private static final int PICK_IMAGE = 77;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#070B16"));
        getWindow().setNavigationBarColor(Color.parseColor("#0A1022"));
        Notifs.ensureChannels(this);
        installSafetyNet(this);
        // muat pangkalan data emel di latar belakang supaya app terus terbuka
        final android.content.Context app = getApplicationContext();
        new Thread(() -> { try { MailDb.rows(app); } catch (Throwable ignored) { } }, "maildb-load").start();

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#070B16"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.d("StatusKerjaJS", m.message() + " @" + m.lineNumber());
                return true;
            }

            /** <input type=file> — pilih screenshot emel dari galeri */
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                cameraUri = null;
                Intent i;
                if (params.isCaptureEnabled() && Build.VERSION.SDK_INT >= 29) {
                    // <input capture> : buka kamera, gambar disimpan ke Pictures/StatusKerja
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "StatusKerja_" + System.currentTimeMillis() + ".jpg");
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/StatusKerja");
                    cameraUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    i.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
                } else {
                    i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    // jenis fail ikut "accept" (gambar, atau fail eksport WhatsApp .txt/.zip, PDF …)
                    java.util.List<String> mimes = new java.util.ArrayList<>();
                    boolean onlyImages = true;
                    String[] acc = params.getAcceptTypes();
                    if (acc != null) for (String a0 : acc) for (String t : String.valueOf(a0).split(",")) {
                        t = t.trim().toLowerCase(java.util.Locale.ROOT);
                        if (t.isEmpty()) continue;
                        if (!t.startsWith("image/")) onlyImages = false;
                        if (t.equals(".txt")) t = "text/plain";
                        else if (t.equals(".zip")) t = "application/zip";
                        else if (t.equals(".pdf")) t = "application/pdf";
                        if (t.contains("/") && !mimes.contains(t)) mimes.add(t);
                    }
                    if (onlyImages || mimes.isEmpty()) i.setType("image/*");
                    else {
                        i.setType("*/*");
                        if (!mimes.contains("application/x-zip-compressed") && mimes.contains("application/zip")) mimes.add("application/x-zip-compressed");
                        i.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
                    }
                    if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    i = Intent.createChooser(i, onlyImages ? "Pilih gambar" : "Pilih fail");
                }
                try {
                    startActivityForResult(i, PICK_IMAGE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) { }
                return true;
            }
        });
        setContentView(web);
        bridge = new Bridge(this, web);
        web.addJavascriptInterface(bridge, "Android");
        handleIntent(getIntent());
        web.loadUrl("file:///android_asset/www/index.html");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
        }
        EmailJobService.schedule(this);
        UpdateJobService.schedule(this);
        WakeService.startIfEnabled(this);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (Intent.ACTION_SEND.equals(i.getAction()) && readWhatsAppExport(i)) {
            // eksport sembang WhatsApp: diimport selepas pengguna sahkan dalam app
        } else if (Intent.ACTION_SEND.equals(i.getAction())) {
            String sub = i.getStringExtra(Intent.EXTRA_SUBJECT);
            CharSequence txt = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            String all = (sub == null ? "" : "SUBJEK: " + sub + "\n\n") + (txt == null ? "" : txt.toString());
            if (!all.trim().isEmpty()) bridge.sharedText = all;
        }
        String ot = i.getStringExtra("open_tab");
        if (ot != null && !ot.isEmpty()) { bridge.openTab = ot; i.removeExtra("open_tab"); }
        if ("android.provider.calendar.action.HANDLE_CUSTOM_EVENT".equals(i.getAction())) {
            String u = i.getStringExtra("customAppUri");
            if (u != null && u.startsWith("statuskerja://item/")) bridge.launchMeeting = u.substring("statuskerja://item/".length());
        }
        String act0 = i.getAction();
        if ("android.intent.action.ASSIST".equals(act0) || "android.intent.action.VOICE_COMMAND".equals(act0)
                || "my.fhs.workstatus.VOICE".equals(act0) || i.hasExtra("voice_cmd")) {
            String vc = i.getStringExtra("voice_cmd");
            bridge.pendingVoice = vc == null || vc.trim().isEmpty() ? "@listen" : vc.trim();
        }
        String mid = i.getStringExtra("open_meeting");
        if (mid != null) bridge.launchMeeting = mid;
    }

    /** Fail "Eksport sembang" WhatsApp (.txt atau .zip berisi .txt) dikongsi ke app. */
    private boolean readWhatsAppExport(Intent i) {
        try {
            android.net.Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u == null) return false;
            String sub = i.getStringExtra(Intent.EXTRA_SUBJECT);
            String name = sub != null ? sub : String.valueOf(u.getLastPathSegment());
            byte[] data;
            try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while (in != null && (n = in.read(buf)) > 0 && bo.size() < 30_000_000) bo.write(buf, 0, n);
                data = bo.toByteArray();
            }
            String text = null;
            if (data.length > 1 && data[0] == 'P' && data[1] == 'K') { // zip
                try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
                    java.util.zip.ZipEntry e;
                    while ((e = z.getNextEntry()) != null) {
                        if (!e.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".txt")) continue;
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = z.read(buf)) > 0) bo.write(buf, 0, n);
                        text = new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                        if (sub == null) name = e.getName();
                        break;
                    }
                }
            } else text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
            if (text == null || !text.matches("(?s).{0,400}?\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4},?\\s+\\d{1,2}[:.]\\d{2}.*")) return false;
            bridge.sharedWa = new String[]{name, text};
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        web.evaluateJavascript("window.__onIntent && window.__onIntent()", null);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == 12 && web != null) web.evaluateJavascript("window.__onCalPerm && window.__onCalPerm()", null);
        if (req == VoiceInput.REQ_PERM && web != null) web.evaluateJavascript("window.__onMicPerm && window.__onMicPerm()", null);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == VoiceInput.REQ_INTENT) bridge.voice.onIntentResult(res, data);
        if (req == PICK_IMAGE && fileCb != null) {
            Uri[] out = null;
            if (res == RESULT_OK) {
                if (cameraUri != null) out = new Uri[]{cameraUri};
                else if (data != null && data.getClipData() != null) {
                    ClipData cd = data.getClipData();
                    out = new Uri[cd.getItemCount()];
                    for (int k = 0; k < out.length; k++) out[k] = cd.getItemAt(k).getUri();
                } else if (data != null && data.getData() != null) out = new Uri[]{data.getData()};
            } else if (cameraUri != null) {
                try { getContentResolver().delete(cameraUri, null, null); } catch (Exception ignored) { }
            }
            fileCb.onReceiveValue(out);
            fileCb = null;
            cameraUri = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.voice.destroy();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        WaListener.ensure(this);
        if (web != null) web.evaluateJavascript("window.__onResume && window.__onResume()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.__onBack && window.__onBack()) ? '1' : '0'", v -> {
            if (v == null || !v.contains("1")) MainActivity.super.onBackPressed();
        });
    }

    /** Ralat dalam thread latar (segerak, imbasan, lampiran) tidak lagi menutup app. */
    static void installSafetyNet(android.content.Context c) {
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        if (def != null && def.getClass().getName().contains("MainActivity")) return;
        final android.content.Context app = c.getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { Prefs.putNow(app, "last_crash", t.getName() + ": " + e); } catch (Throwable ignored) { }
            if (android.os.Looper.getMainLooper() != null && t == android.os.Looper.getMainLooper().getThread()) {
                if (def != null) def.uncaughtException(t, e);
            }
            // thread latar: abaikan supaya app terus berjalan
        });
    }
}
