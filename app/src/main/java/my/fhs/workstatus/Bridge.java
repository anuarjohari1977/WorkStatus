package my.fhs.workstatus;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** Fungsi native yang dipanggil oleh UI JavaScript (window.Android). */
public class Bridge {
    private final Activity act;
    private final WebView web;
    volatile String sharedText;
    volatile String launchMeeting;
    volatile String pendingVoice;
    final VoiceInput voice;

    Bridge(Activity a, WebView w) {
        act = a;
        web = w;
        voice = new VoiceInput(a, w);
    }

    private void cb(int id, JSONObject r) {
        final String js = "window.__nativeCb(" + id + "," + JSONObject.quote(r.toString()) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    private static JSONObject err(Exception e) {
        JSONObject r = new JSONObject();
        try {
            r.put("ok", false);
            r.put("error", e.getMessage() == null ? e.toString() : e.getMessage());
        } catch (Exception ignored) { }
        return r;
    }

    // ---------- storan ----------
    @JavascriptInterface
    public String getPref(String k) {
        return Prefs.get(act, k, "");
    }

    @JavascriptInterface
    public void setPref(String k, String v) {
        Prefs.put(act, k, v);
        if (k.startsWith("imap_") || k.startsWith("claude_")) EmailJobService.schedule(act);
    }

    // ---------- rangkaian ----------
    @JavascriptInterface
    public void http(int id, String method, String url, String headersJson, String body) {
        new Thread(() -> {
            JSONObject h = null;
            try {
                if (headersJson != null && !headersJson.isEmpty()) h = new JSONObject(headersJson);
            } catch (Exception ignored) { }
            cb(id, Http.request(method, url, h, body, 30000));
        }).start();
    }

    @JavascriptInterface
    public void claude(int id, String system, String user, int maxTokens) {
        new Thread(() -> {
            try {
                String t = ClaudeClient.complete(act, system, user, maxTokens);
                JSONObject r = new JSONObject();
                r.put("ok", true);
                r.put("text", t);
                cb(id, r);
            } catch (Exception e) {
                cb(id, err(e));
            }
        }).start();
    }

    @JavascriptInterface
    public void extractMeetings(int id, String subject, String from, String date, String body) {
        new Thread(() -> {
            try {
                JSONArray ms = ClaudeClient.extractMeetings(act, subject, from, date, body);
                JSONObject r = new JSONObject();
                r.put("ok", true);
                r.put("meetings", ms);
                cb(id, r);
            } catch (Exception e) {
                cb(id, err(e));
            }
        }).start();
    }

    @JavascriptInterface
    public void scanEmail(int id) {
        new Thread(() -> cb(id, EmailScanner.scan(act))).start();
    }

    /** Lupakan sejarah imbasan supaya emel N hari lepas diimbas semula (cth. selepas kemas kini app). */
    @JavascriptInterface
    public void resetEmailSeen() {
        Prefs.putNow(act, "imap_seen", "[]");
    }

    // ---------- salinan emel asal (paparan kanan mesyuarat) ----------
    @JavascriptInterface
    public String getEmailPreview(String id) {
        JSONObject o = new JSONObject();
        try {
            o.put("html", EmailStore.load(act, id, "html"));
            o.put("img", EmailStore.load(act, id, "img"));
        } catch (Exception ignored) { }
        return o.toString();
    }

    @JavascriptInterface
    public void saveEmailHtml(String id, String html) {
        EmailStore.save(act, id, "html", html);
    }

    @JavascriptInterface
    public void saveEmailImage(String id, String dataUrl) {
        EmailStore.save(act, id, "img", dataUrl);
    }

    @JavascriptInterface
    public void copyEmailPreview(String from, String to) {
        EmailStore.copy(act, from, to);
    }

    @JavascriptInterface
    public String takePendingMeetings() {
        synchronized (Prefs.LOCK) {
            String s = Prefs.get(act, "pending_meetings", "[]");
            Prefs.putNow(act, "pending_meetings", "[]");
            return s;
        }
    }

    // ---------- peringatan ----------
    @JavascriptInterface
    public void scheduleReminders(String meetingsJson) {
        try {
            ReminderScheduler.sync(act, new JSONArray(meetingsJson));
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public String getPopupQueue() {
        return Prefs.get(act, "popup_queue", "[]");
    }

    @JavascriptInterface
    public void ackPopup(String key) {
        try {
            synchronized (Prefs.LOCK) {
                JSONArray q = Prefs.arr(act, "popup_queue");
                JSONArray nq = new JSONArray();
                for (int i = 0; i < q.length(); i++) {
                    JSONObject o = q.getJSONObject(i);
                    if (!key.equals(o.optString("key"))) nq.put(o);
                }
                Prefs.putNow(act, "popup_queue", nq.toString());
            }
            act.getSystemService(NotificationManager.class).cancel(key.hashCode());
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public boolean canExactAlarm() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return ((AlarmManager) act.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms();
    }

    @JavascriptInterface
    public void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + act.getPackageName()));
            act.runOnUiThread(() -> {
                try { act.startActivity(i); } catch (Exception ignored) { }
            });
        }
    }

    @JavascriptInterface
    public boolean notificationsEnabled() {
        return act.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    @JavascriptInterface
    public void openNotificationSettings() {
        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        i.putExtra(Settings.EXTRA_APP_PACKAGE, act.getPackageName());
        act.runOnUiThread(() -> {
            try { act.startActivity(i); } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void testReminder() {
        Intent i = new Intent(act, ReminderReceiver.class);
        i.putExtra("key", "test|" + System.currentTimeMillis());
        i.putExtra("id", "test");
        i.putExtra("kind", "5H");
        i.putExtra("title", "Ujian peringatan mesyuarat");
        i.putExtra("location", "Bilik Mesyuarat Utama");
        i.putExtra("meetingAt", System.currentTimeMillis() + ReminderScheduler.FIVE_H);
        act.sendBroadcast(i);
    }

    // ---------- Kalendar Android ----------
    @JavascriptInterface
    public boolean calendarPermission() {
        return CalendarSync.hasPerm(act);
    }

    @JavascriptInterface
    public void requestCalendarPermission() {
        act.runOnUiThread(() -> act.requestPermissions(new String[]{
                android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR}, 12));
    }

    @JavascriptInterface
    public String calendarList() {
        return CalendarSync.list(act).toString();
    }

    @JavascriptInterface
    public void calendarSync(int id, String itemsJson) {
        new Thread(() -> {
            try {
                cb(id, CalendarSync.sync(act, new JSONArray(itemsJson), true));
            } catch (Exception e) {
                cb(id, err(e));
            }
        }).start();
    }

    @JavascriptInterface
    public void calendarClear(int id) {
        new Thread(() -> cb(id, CalendarSync.clear(act))).start();
    }

    @JavascriptInterface
    public void openCalendarApp() {
        Uri u = Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis());
        act.runOnUiThread(() -> {
            try { act.startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
        });
    }

    // ---------- Gambar Notes/Update ----------
    @JavascriptInterface
    public boolean saveImage(String name, String dataUrl) {
        return ImageStore.save(act, name, dataUrl);
    }

    @JavascriptInterface
    public String loadImage(String name) {
        return ImageStore.load(act, name);
    }

    @JavascriptInterface
    public boolean hasImage(String name) {
        return ImageStore.has(act, name);
    }

    @JavascriptInterface
    public void uploadImage(int id, String url, String headersJson, String name) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                r.put("status", ImageStore.upload(act, url, new JSONObject(headersJson), name));
            } catch (Exception e) { /* status 0 */ }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void downloadImage(int id, String url, String headersJson, String name) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                r.put("status", ImageStore.download(act, url, new JSONObject(headersJson), name));
            } catch (Exception e) { /* status 0 */ }
            cb(id, r);
        }).start();
    }

    // ---------- PDF (cetak / Simpan sebagai PDF) ----------
    private WebView printView;

    @JavascriptInterface
    public void printHtml(String title, String html) {
        act.runOnUiThread(() -> {
            WebView pv = new WebView(act);
            printView = pv; // kekalkan rujukan sehingga cetakan siap
            pv.setWebViewClient(new android.webkit.WebViewClient() {
                @Override
                public void onPageFinished(WebView v, String url) {
                    android.print.PrintManager pm = (android.print.PrintManager) act.getSystemService(Context.PRINT_SERVICE);
                    String job = title.replaceAll("[^A-Za-z0-9 _-]", "").trim();
                    pm.print(job.isEmpty() ? "StatusKerja" : job, v.createPrintDocumentAdapter(job.isEmpty() ? "StatusKerja" : job),
                            new android.print.PrintAttributes.Builder().setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4).build());
                }
            });
            pv.loadDataWithBaseURL("file:///android_asset/www/", html, "text/html", "utf-8", null);
        });
    }

    // ---------- Emel (tab Emel) ----------
    @JavascriptInterface
    public String mailList() {
        if (!MailDb.loaded()) return "[]"; // masih dimuat di latar belakang
        try { return MailStore.list(act).toString(); } catch (Throwable t) { return "[]"; }
    }

    @JavascriptInterface
    public String mailGet(String id) {
        try { return MailStore.get(act, id).toString(); } catch (Throwable t) { return "{}"; }
    }

    /** Kandungan emel: salinan dalam tablet (jika masih tertangguh) atau terus dari Box. */
    @JavascriptInterface
    public void mailFetch(int id, String mailId) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                JSONObject m = MailStore.get(act, mailId);
                String html = m.optString("html");
                if (html.isEmpty()) html = BoxStore.get(act, mailId);
                r.put("ok", !html.isEmpty());
                r.put("html", html);
                r.put("text", BoxStore.text(html));
                r.put("err", Prefs.get(act, "box_err", ""));
            } catch (Exception e) { /* ok=false */ }
            cb(id, r);
        }).start();
    }

    /** Segerak pangkalan data emel (CSV termampat) dengan Box; kemudian buang fail emel lama di Box. */
    @JavascriptInterface
    public void mailBoxSync(int id) {
        new Thread(() -> {
            JSONObject r = MailDb.syncBox(act);
            cb(id, r);
            if (r.optBoolean("ok") && MailDb.cleanupBox(act) >= 0 && "1".equals(Prefs.get(act, "maildb_dirty", ""))) MailDb.syncBox(act);
        }).start();
    }

    // ---------- Lampiran: buka & lihat sahaja (tidak disimpan automatik) ----------
    @JavascriptInterface
    public void attOpen(int id, String mailId, int idx) {
        new Thread(() -> {
            JSONObject r;
            try { r = AttachView.open(act, mailId, idx); }
            catch (Exception e) {
                r = new JSONObject();
                try { r.put("ok", false); r.put("error", e.getMessage() == null ? e.toString() : e.getMessage()); } catch (Exception ignored) { }
            }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void attPage(int id, int page, int width) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try { r.put("data", AttachView.pdfPage(page, width)); } catch (Exception e) { /* data kosong */ }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void attSave(int id) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                r.put("file", AttachView.saveToBox(act));
                r.put("ok", true);
            } catch (Exception e) {
                try { r.put("ok", false); r.put("error", e.getMessage()); } catch (Exception ignored) { }
            }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void attDiscard() {
        AttachView.discard();
    }

    /** Semak & padam kekal emel scam / mencurigakan. */
    @JavascriptInterface
    public void scamScan(int id) {
        new Thread(() -> {
            JSONObject r = ScamGuard.run(act);
            cb(id, r);
        }).start();
    }

    /** Butang manual: padam kekal satu emel sebagai scam. */
    @JavascriptInterface
    public void scamDelete(int id, String mailId) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try { r.put("ok", ScamGuard.deleteOne(act, mailId, "Ditanda scam oleh anda")); r.put("error", Prefs.get(act, "scam_imap_err", "")); }
            catch (Throwable t) { /* ok=false */ }
            cb(id, r);
        }).start();
    }

    // ---------- WhatsApp: group dipilih -> mesyuarat ----------
    @JavascriptInterface
    public boolean waAccess() {
        String s = android.provider.Settings.Secure.getString(act.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(act.getPackageName());
    }

    @JavascriptInterface
    public void openWaAccess() {
        try { act.startActivity(new android.content.Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public void openAppInfo() {
        try {
            act.startActivity(new android.content.Intent("android.settings.APPLICATION_DETAILS_SETTINGS",
                    android.net.Uri.parse("package:" + act.getPackageName())));
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public String waStatus() {
        JSONObject r = new JSONObject();
        try {
            r.put("access", waAccess());
            r.put("connected", WaListener.instance != null);
            r.put("conn", Prefs.get(act, "wa_conn", ""));
            r.put("ping", Prefs.get(act, "wa_ping", ""));
            r.put("seen", new JSONObject(Prefs.get(act, "wa_seen", "{}")));
            r.put("groups", Prefs.arr(act, "wa_groups"));
            JSONArray m = WaStore.load(act), recent = new JSONArray();
            for (int i = Math.max(0, m.length() - 30); i < m.length(); i++) recent.put(m.opt(i));
            r.put("count", m.length());
            JSONObject per = new JSONObject();
            for (int i = 0; i < m.length(); i++) {
                JSONObject x = m.optJSONObject(i);
                if (x == null) continue;
                String g = x.optString("g");
                JSONObject pg = per.optJSONObject(g);
                if (pg == null) { pg = new JSONObject(); per.put(g, pg); }
                pg.put("n", pg.optInt("n") + 1);
                pg.put("last", Math.max(pg.optLong("last"), x.optLong("ts")));
            }
            r.put("per", per);
            r.put("recent", recent);
            r.put("err", Prefs.get(act, "wa_err", ""));
            r.put("last", Prefs.get(act, "wa_last", ""));
            r.put("found", Prefs.get(act, "wa_found", "0"));
        } catch (Exception ignored) { }
        return r.toString();
    }

    @JavascriptInterface
    public int waMarkFresh() {
        return WaStore.markAllFresh(act);
    }

    /** Sambung semula pendengar WhatsApp jika terputus. Pulangkan true jika sudah bersambung. */
    @JavascriptInterface
    public boolean waRebind() {
        WaListener.ensure(act);
        return WaListener.instance != null;
    }

    /** Pilih group automatik daripada group yang pernah dilihat (selepas mod / kata kunci ditukar). */
    @JavascriptInterface
    public int waAutoSelect() {
        int n = WaStore.autoSelectSeen(act);
        try { final WaListener l = WaListener.instance; if (l != null) new Thread(l::scanActive).start(); } catch (Throwable ignored) { }
        return n;
    }

    @JavascriptInterface
    public void waAnalyze(int id) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                WaListener l = WaListener.instance;
                if (l != null) r.put("active", l.scanActive());
                r.put("found", WaStore.analyzeAll(act));
                r.put("err", Prefs.get(act, "wa_err", ""));
            } catch (Throwable t) { /* kosong */ }
            cb(id, r);
        }).start();
    }

    /** Import "Eksport sembang" yang dikongsi ke app (dipanggil dari JS selepas pengguna sahkan). */
    @JavascriptInterface
    public void waImportPending(int id) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                String[] p = sharedWa;
                sharedWa = null;
                if (p != null) {
                    r = WaStore.importExport(act, p[0], p[1]);
                    r.put("found", WaStore.analyze(act, WaStore.norm(r.optString("group"))));
                }
            } catch (Throwable t) { /* kosong */ }
            cb(id, r);
        }).start();
    }

    /** Import fail eksport sembang yang dipilih dalam app (base64 .txt / .zip). */
    @JavascriptInterface
    public void waImportFile(int id, String name, String b64) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                String d = b64.contains(",") ? b64.substring(b64.indexOf(',') + 1) : b64;
                r = WaStore.importBytes(act, name, java.util.Base64.getMimeDecoder().decode(d));
                r.put("found", WaStore.analyze(act, WaStore.norm(r.optString("group"))));
                r.put("err", Prefs.get(act, "wa_err", ""));
            } catch (Throwable t) {
                try { r.put("error", String.valueOf(t.getMessage())); } catch (Exception ignored) { }
            }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void waDiscardPending() {
        sharedWa = null;
    }

    /** [nama group, teks eksport] daripada kongsi WhatsApp. */
    volatile String[] sharedWa;

    @JavascriptInterface
    public String sharedWaGroup() {
        String[] p = sharedWa;
        return p == null ? "" : p[0];
    }

    // ---------- Lampiran fail mesyuarat / tugasan (Box) ----------
    @JavascriptInterface
    public void lampUpload(int id, String name, String b64, String type) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                String d = b64.contains(",") ? b64.substring(b64.indexOf(',') + 1) : b64;
                LampStore.put(act, name, java.util.Base64.getMimeDecoder().decode(d), type);
                r.put("ok", true);
            } catch (Throwable t) {
                try { r.put("ok", false); r.put("error", String.valueOf(t.getMessage())); } catch (Exception ignored) { }
            }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void lampOpen(int id, String name, String type) {
        new Thread(() -> {
            JSONObject r;
            try { r = AttachView.render(act, LampStore.get(act, name), name, type); }
            catch (Throwable t) {
                r = new JSONObject();
                try { r.put("ok", false); r.put("error", String.valueOf(t.getMessage())); } catch (Exception ignored) { }
            }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void lampDelete(int id, String name) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try { LampStore.delete(act, name); r.put("ok", true); }
            catch (Throwable t) { try { r.put("ok", false); r.put("error", String.valueOf(t.getMessage())); } catch (Exception ignored) { } }
            cb(id, r);
        }).start();
    }

    /** Warna bar status & navigasi Android ikut tema app. */
    @JavascriptInterface
    public void setBarColors(String status, String nav) {
        act.runOnUiThread(() -> {
            try {
                act.getWindow().setStatusBarColor(android.graphics.Color.parseColor(status));
                act.getWindow().setNavigationBarColor(android.graphics.Color.parseColor(nav));
            } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public boolean mailReady() {
        return MailDb.loaded();
    }

    @JavascriptInterface
    public String mailGroups() {
        return MailStore.groups(act).toString();
    }

    @JavascriptInterface
    public void mailSet(String id, String field, String value) {
        Object v = "true".equals(value) ? Boolean.TRUE : "false".equals(value) ? Boolean.FALSE : value;
        MailStore.update(act, id, field, v);
    }

    @JavascriptInterface
    public void mailClassify(int id, boolean all) {
        new Thread(() -> {
            JSONObject r = new JSONObject();
            try {
                r.put("ok", true);
                r.put("count", MailStore.classify(act, all));
            } catch (Exception e) { /* ok=false */ }
            cb(id, r);
        }).start();
    }

    @JavascriptInterface
    public void sendEmail(int id, String json) {
        new Thread(() -> {
            try {
                cb(id, SmtpSender.send(act, new JSONObject(json)));
            } catch (Exception e) {
                cb(id, err(e));
            }
        }).start();
    }

    // ---------- Suara ----------
    @JavascriptInterface
    public void voiceStart(String lang) {
        voice.start(lang == null || lang.isEmpty() ? Prefs.get(act, "voice_lang", "ms-MY") : lang);
    }

    @JavascriptInterface
    public void voiceStop() {
        voice.stop();
    }

    @JavascriptInterface
    public String consumeVoice() {
        String s = pendingVoice;
        pendingVoice = null;
        return s == null ? "" : s;
    }

    @JavascriptInterface
    public boolean micPermission() {
        return act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    @JavascriptInterface
    public void requestMic() {
        act.runOnUiThread(() -> act.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, VoiceInput.REQ_PERM));
    }

    @JavascriptInterface
    public void wakeSet(boolean on) {
        Prefs.putNow(act, "wake_on", on ? "1" : "0");
        act.runOnUiThread(() -> {
            if (on) WakeService.startIfEnabled(act);
            else WakeService.stop(act);
        });
    }

    @JavascriptInterface
    public boolean canOverlay() {
        return Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(act);
    }

    @JavascriptInterface
    public void openOverlaySettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.getPackageName()));
        act.runOnUiThread(() -> {
            try { act.startActivity(i); } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void openAssistantSettings() {
        act.runOnUiThread(() -> {
            try { act.startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)); } catch (Exception e) {
                try { act.startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); } catch (Exception ignored) { }
            }
        });
    }

    // ---------- Kemas kini app ----------
    @JavascriptInterface
    public void checkUpdate(int id) {
        new Thread(() -> cb(id, Updater.check(act))).start();
    }

    @JavascriptInterface
    public boolean canInstallUpdates() {
        return Updater.canInstall(act);
    }

    @JavascriptInterface
    public void openInstallSettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()));
        act.runOnUiThread(() -> {
            try { act.startActivity(i); } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void installUpdate(int id, String url, String code) {
        new Thread(() -> cb(id, Updater.downloadAndInstall(act, url, Long.parseLong(code),
                p -> web.post(() -> web.evaluateJavascript("window.__onUpdProgress && window.__onUpdProgress(" + p + ")", null))))).start();
    }

    @JavascriptInterface
    public String appVersionCode() {
        return String.valueOf(Updater.currentCode(act));
    }

    @JavascriptInterface
    public void rescheduleUpdateJob() {
        UpdateJobService.schedule(act);
    }

    // ---------- lain-lain ----------
    @JavascriptInterface
    public void share(String subject, String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, subject);
        i.putExtra(Intent.EXTRA_TEXT, text);
        act.runOnUiThread(() -> act.startActivity(Intent.createChooser(i, subject)));
    }

    @JavascriptInterface
    public void openUrl(String url) {
        act.runOnUiThread(() -> {
            try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void updateWidget(String json) {
        Prefs.put(act, "widget_json", json);
        StatusWidget.render(act);
    }

    @JavascriptInterface
    public void toast(String msg) {
        act.runOnUiThread(() -> Toast.makeText(act, msg, Toast.LENGTH_SHORT).show());
    }

    @JavascriptInterface
    public String consumeShared() {
        String s = sharedText;
        sharedText = null;
        return s == null ? "" : s;
    }

    @JavascriptInterface
    public String consumeTab() {
        String s = openTab;
        openTab = null;
        return s == null ? "" : s;
    }

    public volatile String openTab;

    @JavascriptInterface
    public String consumeLaunch() {
        String s = launchMeeting;
        launchMeeting = null;
        return s == null ? "" : s;
    }

    @JavascriptInterface
    public String appVersion() {
        try {
            return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    @JavascriptInterface
    public void exitApp() {
        act.runOnUiThread(act::finish);
    }
}
