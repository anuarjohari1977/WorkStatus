package my.fhs.workstatus;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** Kerja latar berkala: imbas emel untuk mesyuarat walaupun app ditutup. */
public class EmailJobService extends JobService {
    private static final int JOB_ID = 4201;

    public static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        boolean on = Prefs.bool(c, "imap_auto", true) && EmailScanner.configured(c);
        if (!on) {
            js.cancel(JOB_ID);
            return;
        }
        long mins = Math.max(15, Prefs.integer(c, "imap_interval", 60));
        JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, EmailJobService.class))
                .setPeriodic(mins * 60_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build();
        js.schedule(ji);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            JSONObject r = EmailScanner.scan(getApplicationContext());
            int n = r.optInt("found", 0);
            if (n > 0) {
                StringBuilder sb = new StringBuilder();
                JSONArray ms = r.optJSONArray("meetings");
                for (int i = 0; ms != null && i < ms.length() && i < 4; i++) {
                    JSONObject m = ms.optJSONObject(i);
                    sb.append("• ").append(m.optString("title")).append(" — ").append(m.optString("date"))
                            .append(" ").append(m.optString("start_time")).append('\n');
                }
                Notifs.info(getApplicationContext(), 501, n + " mesyuarat baru dari emel", sb.toString().trim());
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
