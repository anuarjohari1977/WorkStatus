package my.fhs.workstatus;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Widget skrin utama (v5.23): senarai HARI INI seperti tab Kalendar —
 * mesyuarat hari ini (kotak tarikh, masa, tempat, kiraan masa) dan tugasan aktif hari ini.
 * Data 14 hari dihantar oleh app (widget_json) supaya widget tetap betul bila hari bertukar.
 */
public class StatusWidget extends AppWidgetProvider {

    private static final String[] HARI = {"ISNIN", "SELASA", "RABU", "KHAMIS", "JUMAAT", "SABTU", "AHAD"};
    private static final String[] HARI_KECIL = {"Isnin", "Selasa", "Rabu", "Khamis", "Jumaat", "Sabtu", "Ahad"};
    private static final String[] BLN = {"JAN", "FEB", "MAC", "APR", "MEI", "JUN", "JUL", "OGO", "SEP", "OKT", "NOV", "DIS"};

    private static final int C_BRASS = 0xFFE9B949, C_RED = 0xFFE5383B, C_GREEN = 0xFF3FD27F, C_TEXT = 0xFFF2EBD3, C_DIM = 0xFF9AA38F;

    private static final int[] ROW = {R.id.w_m1, R.id.w_m2, R.id.w_m3};
    private static final int[] DD = {R.id.w_m1_dd, R.id.w_m2_dd, R.id.w_m3_dd};
    private static final int[] MO = {R.id.w_m1_mo, R.id.w_m2_mo, R.id.w_m3_mo};
    private static final int[] TT = {R.id.w_m1_t, R.id.w_m2_t, R.id.w_m3_t};
    private static final int[] SS = {R.id.w_m1_s, R.id.w_m2_s, R.id.w_m3_s};
    private static final int[] CC = {R.id.w_m1_c, R.id.w_m2_c, R.id.w_m3_c};

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        render(c);
    }

    private static String pad(int n) { return n < 10 ? "0" + n : String.valueOf(n); }

    private static String dmy(String iso) {
        if (iso == null || iso.length() < 10) return "-";
        return iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
    }

    private static String countdown(long ms) {
        if (ms <= 0) return "sedang/sudah berlangsung";
        long m = Math.round(ms / 60000.0), d = m / 1440, h = (m % 1440) / 60, mm = m % 60;
        if (d > 0) return d + " hari " + h + " jam lagi";
        if (h > 0) return h + " jam " + mm + " min lagi";
        return mm + " min lagi";
    }

    private static void span(SpannableStringBuilder sb, String text, int color, boolean bold, float size) {
        int s = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (size != 1f) sb.setSpan(new RelativeSizeSpan(size), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_status);

        // ringkasan atas
        int done = j.optInt("done"), total = j.optInt("total"), late = j.optInt("late");
        v.setTextViewText(R.id.w_sum, done + "/" + total + " siap · Lewat " + late);
        v.setProgressBar(R.id.w_progress, 100, total == 0 ? 0 : done * 100 / total, false);

        LocalDate today = LocalDate.now();
        String todayIso = today.toString();
        int dow = today.getDayOfWeek().getValue() - 1; // Isnin = 0
        v.setTextViewText(R.id.w_day, HARI[dow] + ", " + pad(today.getDayOfMonth()) + "/" + pad(today.getMonthValue()) + "/" + today.getYear());

        // mesyuarat hari ini
        List<JSONObject> mt = new ArrayList<>();
        JSONArray am = j.optJSONArray("mt");
        if (am != null) for (int i = 0; i < am.length(); i++) {
            JSONObject x = am.optJSONObject(i);
            if (x != null && todayIso.equals(x.optString("d"))) mt.add(x);
        }
        long now = System.currentTimeMillis();
        for (int i = 0; i < ROW.length; i++) {
            if (i < mt.size()) {
                JSONObject x = mt.get(i);
                v.setViewVisibility(ROW[i], View.VISIBLE);
                v.setTextViewText(DD[i], pad(today.getDayOfMonth()));
                v.setTextViewText(MO[i], BLN[today.getMonthValue() - 1]);
                v.setTextViewText(TT[i], x.optString("title"));
                String t = x.optString("t");
                String loc = x.optString("loc");
                v.setTextViewText(SS[i], HARI_KECIL[dow] + (t.isEmpty() ? "" : " · " + t) + (loc.isEmpty() ? "" : " · 📍 " + loc));
                long at = x.optLong("at");
                v.setTextViewText(CC[i], at > 0 ? "⏱ " + countdown(at - now) : "");
            } else {
                v.setViewVisibility(ROW[i], View.GONE);
            }
        }

        // tugasan aktif hari ini (sama seperti tab Kalendar)
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int shown = 0, count = 0;
        JSONArray at = j.optJSONArray("tk");
        if (at != null) for (int i = 0; i < at.length(); i++) {
            JSONObject t = at.optJSONObject(i);
            if (t == null) continue;
            String s = t.optString("s"), e = t.optString("e");
            boolean on = (!s.isEmpty() && !e.isEmpty() && s.compareTo(todayIso) <= 0 && e.compareTo(todayIso) >= 0)
                    || todayIso.equals(e) || todayIso.equals(s);
            if (!on) continue;
            count++;
            if (shown >= 6) continue;
            boolean isDone = t.optInt("done") == 1;
            boolean isLate = !isDone && !e.isEmpty() && e.compareTo(todayIso) < 0;
            if (sb.length() > 0) sb.append("\n");
            span(sb, "● ", isDone ? C_GREEN : isLate ? C_RED : C_BRASS, false, 1f);
            span(sb, t.optString("title"), C_TEXT, true, 1f);
            String sub = t.optString("p") + " · " + (t.optString("l").isEmpty() ? "-" : t.optString("l")) + " · " + dmy(s) + " → " + dmy(e);
            sb.append("\n");
            span(sb, "    " + sub, C_DIM, false, 0.85f);
            shown++;
        }
        if (count > shown) { sb.append("\n"); span(sb, "+" + (count - shown) + " tugasan lagi", C_DIM, false, 0.85f); }
        if (sb.length() == 0 && mt.isEmpty()) span(sb, "Tiada tugasan pada hari ini.", C_DIM, false, 1f);
        v.setTextViewText(R.id.w_tasks, sb);

        LocalTime lt = LocalTime.now();
        v.setTextViewText(R.id.w_upd, "Kemaskini " + pad(lt.getHour()) + ":" + pad(lt.getMinute()));

        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 9001, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        m.updateAppWidget(ids, v);
    }
}
