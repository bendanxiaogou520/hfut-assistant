package com.bendanxiaogou.hfut;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 原生「今日课表」桌面小组件（浅色苹果卡片风）
 */
public class TodayScheduleWidgetProvider extends AppWidgetProvider {

    private static final String[] WEEK_ZH = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds == null) return;
        for (int appWidgetId : appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId);
        }
    }

    public static void refreshAll(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
        ComponentName cn = new ComponentName(appCtx, TodayScheduleWidgetProvider.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids != null && ids.length > 0) {
            for (int id : ids) {
                updateWidget(appCtx, mgr, id);
            }
        }
    }

    private static void updateWidget(Context context, AppWidgetManager mgr, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_today_schedule);

        Calendar cal = Calendar.getInstance();
        String dateStr = new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date());
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        String weekStr = WEEK_ZH[Math.max(0, Math.min(6, dow - 1))];
        views.setTextViewText(R.id.widget_date, dateStr + " " + weekStr);

        ScheduleHubStore.SummarySnapshot snap = ScheduleHubStore.loadLiveSnapshot(context);
        List<ScheduleHubStore.CourseItem> list = snap.remainingCourses;

        if (list == null || list.isEmpty()) {
            if (snap.stale) {
                views.setTextViewText(R.id.widget_badge, "待刷新");
                views.setTextViewText(R.id.widget_empty_title, "待刷新课表");
            } else {
                views.setTextViewText(R.id.widget_badge, "无课");
                views.setTextViewText(R.id.widget_empty_title, "今日无课");
            }
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE);
            views.setViewVisibility(R.id.widget_list, View.GONE);
        } else {
            views.setTextViewText(R.id.widget_badge, "余 " + list.size() + " 节");
            views.setViewVisibility(R.id.widget_empty, View.GONE);
            views.setViewVisibility(R.id.widget_list, View.VISIBLE);

            int[] rowIds = {R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3};
            int[] titleIds = {R.id.widget_title_1, R.id.widget_title_2, R.id.widget_title_3};
            int[] subIds = {R.id.widget_sub_1, R.id.widget_sub_2, R.id.widget_sub_3};

            for (int i = 0; i < 3; i++) {
                if (i < list.size()) {
                    ScheduleHubStore.CourseItem item = list.get(i);
                    views.setViewVisibility(rowIds[i], View.VISIBLE);
                    views.setTextViewText(titleIds[i], item.name);
                    StringBuilder sub = new StringBuilder();
                    if (item.time != null && !item.time.isEmpty()) {
                        sub.append(item.time);
                    }
                    if (item.room != null && !item.room.isEmpty()) {
                        if (sub.length() > 0) sub.append(" · ");
                        sub.append(item.room);
                    }
                    views.setTextViewText(subIds[i], sub.length() > 0 ? sub.toString() : "地点待定");
                } else {
                    views.setViewVisibility(rowIds[i], View.GONE);
                }
            }
        }

        Intent intent = new Intent(context, MainActivity.class);
        intent.setAction("com.bendanxiaogou.hfut.OPEN_SCHEDULE");
        intent.putExtra("target_tab", "schedule");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(context, 1001, intent, flags);
        views.setOnClickPendingIntent(R.id.widget_root, pi);

        mgr.updateAppWidget(appWidgetId, views);
    }
}
