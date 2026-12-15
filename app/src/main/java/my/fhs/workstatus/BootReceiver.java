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
    }
}
