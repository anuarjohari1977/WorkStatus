package my.fhs.workstatus;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONObject;

/** Widget skrin utama: siap/jumlah, lewat, due 7 hari dan mesyuarat seterusnya. */
public class StatusWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        render(c);
    }

    public static void render(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, StatusWidget.class));
        if (ids == null || ids.length == 0) return;
        JSONObject j;
        try {
            j = new JSONObject(Prefs.get(c, "widget_json", "{}"));
        } catch (Exception e) {
            j = new JSONObject();
        }
        int done = j.optInt("done"), total = j.optInt("total");
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_status);
        v.setTextViewText(R.id.w_done, done + "/" + total + " siap");
        v.setProgressBar(R.id.w_progress, 100, total == 0 ? 0 : done * 100 / total, false);
        v.setTextViewText(R.id.w_late, "Lewat " + j.optInt("late") + " · Due 7h " + j.optInt("due7"));
        String next = j.optString("next", "");
        v.setTextViewText(R.id.w_next, next.isEmpty() ? "Tiada mesyuarat akan datang" : "📅 " + next);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 9001, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        m.updateAppWidget(ids, v);
    }
}
