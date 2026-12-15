package my.fhs.workstatus;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONObject;

/** Semakan kemas kini berkala (6 jam). Jika "auto" hidup: muat turun & pasang terus. */
public class UpdateJobService extends JobService {
    private static final int JOB_ID = 4202;

    public static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (!Prefs.bool(c, "upd_auto", true)) {
            js.cancel(JOB_ID);
            return;
        }
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJobService.class))
                .setPeriodic(6L * 3600_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            Context c = getApplicationContext();
            JSONObject r = Updater.check(c);
            if (r.optBoolean("available") && Updater.canInstall(c)) {
                Updater.downloadAndInstall(c, r.optString("url"), r.optLong("code"), null);
            } else if (r.optBoolean("available")) {
                Notifs.info(c, 8802, "Status Kerja " + r.optString("name") + " tersedia",
                        "Buka app untuk kemas kini (benarkan 'Pasang app tidak diketahui' sekali sahaja).");
            }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
