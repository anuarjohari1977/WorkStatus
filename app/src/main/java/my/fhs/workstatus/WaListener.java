package my.fhs.workstatus;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Baca notifikasi WhatsApp / WhatsApp Business. HANYA mesej daripada group yang dipilih dalam Tetapan
 * disimpan & dianalisis (untuk mesyuarat). Sembang peribadi dan group lain diabaikan (hanya nama group
 * direkod supaya boleh dipilih). Perlu kebenaran "Akses notifikasi" daripada pengguna.
 */
public class WaListener extends NotificationListenerService {

    static volatile WaListener instance;

    @Override
    public void onListenerConnected() {
        instance = this;
        Prefs.put(this, "wa_conn", String.valueOf(System.currentTimeMillis()));
        new Thread(this::scanActive).start();
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
        // minta sistem sambung semula (berlaku selepas app dikemas kini / dibunuh sistem)
        try { requestRebind(new ComponentName(this, WaListener.class)); } catch (Throwable ignored) { }
    }

    /** Akses notifikasi diberi (dalam Tetapan Android)? */
    static boolean hasAccess(Context c) {
        String s = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName());
    }

    /**
     * Pastikan pendengar WhatsApp sedang berjalan. Jika akses diberi tetapi pendengar terputus
     * (biasa selepas kemas kini app), sambung semula secara automatik — tanpa pengguna buka tetapan.
     */
    public static void ensure(Context ctx) {
        final Context c = ctx.getApplicationContext();
        try {
            if (!hasAccess(c) || instance != null) return;
            final ComponentName cn = new ComponentName(c, WaListener.class);
            requestRebind(cn);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (instance != null) return;
                    // cara kedua: matikan & hidupkan semula komponen -> sistem bind semula pendengar
                    PackageManager pm = c.getPackageManager();
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
                    requestRebind(cn);
                } catch (Throwable ignored) { }
            }, 2500);
        } catch (Throwable ignored) { }
    }

    /** Baca semua notifikasi WhatsApp yang masih ada dalam bar notifikasi (mesej belum dibaca). */
    public int scanActive() {
        int n = 0;
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification s : all) { onNotificationPosted(s); n++; }
        } catch (Throwable ignored) { }
        return n;
    }

    private static boolean isWa(String pkg) {
        return "com.whatsapp".equals(pkg) || "com.whatsapp.w4b".equals(pkg);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || !isWa(sbn.getPackageName())) return;
            Prefs.put(this, "wa_ping", String.valueOf(System.currentTimeMillis()));
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            Bundle x = n.extras;
            if (x == null) return;
            CharSequence conv = x.getCharSequence("android.conversationTitle");
            CharSequence title = x.getCharSequence("android.title");
            boolean isGroup = x.getBoolean("android.isGroupConversation", false) || conv != null;
            String group = conv != null ? conv.toString() : null;
            String tt = title == null ? "" : title.toString();
            // format lama: "Nama group: Pengirim" atau "Nama group (3 mesej): Pengirim"
            if (group == null && tt.contains(": ")) { group = tt.substring(0, tt.indexOf(": ")); isGroup = true; }
            if (!isGroup || group == null || group.trim().isEmpty()) return; // sembang peribadi: abaikan
            WaStore.seen(this, group);
            boolean any = false;
            Parcelable[] msgs = x.getParcelableArray("android.messages");
            if (msgs != null && msgs.length > 0) {
                for (Parcelable p : msgs) {
                    if (!(p instanceof Bundle)) continue;
                    Bundle b = (Bundle) p;
                    CharSequence t = b.getCharSequence("text"), s = b.getCharSequence("sender");
                    long ts = b.getLong("time", sbn.getPostTime());
                    if (t != null && WaStore.add(this, group, s == null ? "" : s.toString(), t.toString(), ts)) any = true;
                }
            } else {
                CharSequence t = x.getCharSequence("android.bigText");
                if (t == null) t = x.getCharSequence("android.text");
                String sender = tt.contains(": ") ? tt.substring(tt.indexOf(": ") + 2) : "";
                String txt = t == null ? "" : t.toString();
                if (sender.isEmpty() && txt.contains(": ")) { sender = txt.substring(0, txt.indexOf(": ")); txt = txt.substring(txt.indexOf(": ") + 2); }
                if (WaStore.add(this, group, sender, txt, sbn.getPostTime())) any = true;
            }
            if (any) WaStore.schedule(this, group);
        } catch (Throwable ignored) { }
    }
}
