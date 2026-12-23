package my.fhs.workstatus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Jadual semula alarm dan imbasan emel selepas telefon dihidupkan / app dikemas kini. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        ReminderScheduler.rescheduleAll(c);
        EmailJobService.schedule(c);
        UpdateJobService.schedule(c);
        WaListener.ensure(c);
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) {
            Prefs.put(c, "upd_installing", "");
            Notifs.info(c, 8803, "Status Kerja dikemas kini", "Kini versi " + Updater.currentName(c) + ". Semua data kekal.");
        }
    }
}
