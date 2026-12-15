package my.fhs.workstatus;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Status pemasangan kemas kini dari PackageInstaller. */
public class InstallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent in) {
        int st = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android minta pengesahan pengguna (kali pertama / tiada kebenaran senyap)
            Intent confirm = in.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(confirm);
            } catch (Exception e) {
                // app di latar belakang: minta pengguna ketik notifikasi
                Notifs.ensureChannels(c);
                PendingIntent pi = PendingIntent.getActivity(c, 8801, confirm, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification n = new Notification.Builder(c, Notifs.CH_INFO)
                        .setSmallIcon(R.drawable.ic_notif)
                        .setContentTitle("Kemas kini Status Kerja sedia")
                        .setContentText("Ketik untuk pasang versi baharu (data kekal)")
                        .setAutoCancel(true)
                        .setContentIntent(pi)
                        .build();
                c.getSystemService(NotificationManager.class).notify(8801, n);
            }
            return;
        }
        if (st == PackageInstaller.STATUS_SUCCESS) {
            Prefs.put(c, "upd_err", "");
            return;
        }
        String msg = in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (st == PackageInstaller.STATUS_FAILURE_CONFLICT || st == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
            msg = "Tandatangan APK berbeza dengan versi terpasang (" + msg + ")";
        } else if (st == PackageInstaller.STATUS_FAILURE_ABORTED) {
            msg = "Pemasangan dibatalkan";
        }
        Prefs.put(c, "upd_err", msg == null ? "Pemasangan gagal (" + st + ")" : msg);
        Prefs.put(c, "upd_installing", "");
    }
}
