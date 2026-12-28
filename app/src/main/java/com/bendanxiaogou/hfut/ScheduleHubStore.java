package com.bendanxiaogou.hfut;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 共享课表摘要存储：同时供桌面小组件与 HubContentProvider 读取。
 */
public final class ScheduleHubStore {

    private static final String PREF_NAME = "hfut_v2";
    private static final String KEY_SUMMARY_JSON = "hub_summary_json";
    private static final String KEY_TODAY_COURSES_JSON = "hub_today_courses_json";
    private static final String KEY_TODAY_DATE = "hub_today_date";
    private static final String KEY_UPDATED_AT = "hub_updated_at";

    public static class CourseItem {
        public final String name;
        public final String time;
        public final String room;
        public final int st;
        public final int et;

        public CourseItem(String name, String time, String room, int st, int et) {
            this.name = name;
            this.time = time;
            this.room = room;
            this.st = st;
            this.et = et;
        }
    }

    public static class SummarySnapshot {
        public final String nextCourse;
        public final String time;
        public final String room;
        public final int remainingToday;
        public final long updatedAt;
        public final List<CourseItem> remainingCourses;

        public SummarySnapshot(String nextCourse, String time, String room,
                               int remainingToday, long updatedAt,
                               List<CourseItem> remainingCourses) {
            this.nextCourse = nextCourse;
            this.time = time;
            this.room = room;
            this.remainingToday = remainingToday;
            this.updatedAt = updatedAt;
            this.remainingCourses = remainingCourses;
        }

        public String toSummaryJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("nextCourse", nextCourse == null ? "" : nextCourse);
                o.put("time", time == null ? "" : time);
                o.put("room", room == null ? "" : room);
                o.put("remainingToday", remainingToday);
                o.put("updatedAt", updatedAt);
                return o.toString();
            } catch (Exception e) {
                return "{\"nextCourse\":\"\",\"time\":\"\",\"room\":\"\",\"remainingToday\":0,\"updatedAt\":0}";
            }
        }
    }

    private ScheduleHubStore() {}

    public static String todayYmd() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static void save(Context context, String summaryJson, String todayCoursesJson, String dateYmd) {
        if (context == null) return;
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        String d = (dateYmd == null || dateYmd.trim().isEmpty()) ? todayYmd() : dateYmd.trim();
        sp.edit()
                .putString(KEY_SUMMARY_JSON, summaryJson == null ? "" : summaryJson)
                .putString(KEY_TODAY_COURSES_JSON, todayCoursesJson == null ? "[]" : todayCoursesJson)
                .putString(KEY_TODAY_DATE, d)
                .putLong(KEY_UPDATED_AT, now)
                .apply();
    }

    public static SummarySnapshot loadLiveSnapshot(Context context) {
        if (context == null) {
            return new SummarySnapshot("", "", "", 0, 0L, Collections.emptyList());
        }
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String savedDate = sp.getString(KEY_TODAY_DATE, "");
        long updatedAt = sp.getLong(KEY_UPDATED_AT, 0L);
        String today = todayYmd();

        if (!today.equals(savedDate)) {
            return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList());
        }

        String rawCourses = sp.getString(KEY_TODAY_COURSES_JSON, "");
        if (rawCourses != null && !rawCourses.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(rawCourses);
                Calendar cal = Calendar.getInstance();
                int nowHHMM = cal.get(Calendar.HOUR_OF_DAY) * 100 + cal.get(Calendar.MINUTE);
                List<CourseItem> remaining = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    String name = obj.optString("name", "").trim();
                    String time = obj.optString("time", "").trim();
                    String room = obj.optString("room", "").trim();
                    int st = obj.optInt("st", 0);
                    int et = obj.optInt("et", 0);
                    if (name.isEmpty()) continue;
                    if (et <= 0 || et > nowHHMM) {
                        remaining.add(new CourseItem(name, time, room, st, et));
                    }
                }
                Collections.sort(remaining, (a, b) -> Integer.compare(a.st, b.st));
                if (!remaining.isEmpty()) {
                    CourseItem first = remaining.get(0);
                    return new SummarySnapshot(
                            first.name,
                            first.time,
                            first.room,
                            remaining.size(),
                            updatedAt,
                            remaining
                    );
                }
                return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList());
            } catch (Exception ignored) {
            }
        }

        String rawSummary = sp.getString(KEY_SUMMARY_JSON, "");
        if (rawSummary != null && !rawSummary.isEmpty()) {
            try {
                JSONObject o = new JSONObject(rawSummary);
                String nc = o.optString("nextCourse", "");
                String tm = o.optString("time", "");
                String rm = o.optString("room", "");
                int rem = o.optInt("remainingToday", 0);
                long ts = o.optLong("updatedAt", updatedAt);
                List<CourseItem> list = new ArrayList<>();
                if (!nc.isEmpty() && rem > 0) {
                    list.add(new CourseItem(nc, tm, rm, 0, 0));
                }
                return new SummarySnapshot(nc, tm, rm, rem, ts, list);
            } catch (Exception ignored) {
            }
        }

        return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList());
    }
}
