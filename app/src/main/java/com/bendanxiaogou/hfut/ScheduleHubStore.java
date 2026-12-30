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
    private static final String KEY_FULL_SCHEDULE_JSON = "hub_full_schedule_json";
    private static final String KEY_WEEK1_MONDAY = "hub_week1_monday";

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
        public final boolean stale;
        public final String savedDate;

        public SummarySnapshot(String nextCourse, String time, String room,
                               int remainingToday, long updatedAt,
                               List<CourseItem> remainingCourses) {
            this(nextCourse, time, room, remainingToday, updatedAt, remainingCourses, false, "");
        }

        public SummarySnapshot(String nextCourse, String time, String room,
                               int remainingToday, long updatedAt,
                               List<CourseItem> remainingCourses,
                               boolean stale, String savedDate) {
            this.nextCourse = nextCourse;
            this.time = time;
            this.room = room;
            this.remainingToday = remainingToday;
            this.updatedAt = updatedAt;
            this.remainingCourses = remainingCourses;
            this.stale = stale;
            this.savedDate = savedDate == null ? "" : savedDate;
        }

        public String toSummaryJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("nextCourse", nextCourse == null ? "" : nextCourse);
                o.put("time", time == null ? "" : time);
                o.put("room", room == null ? "" : room);
                o.put("remainingToday", remainingToday);
                o.put("updatedAt", updatedAt);
                o.put("stale", stale);
                o.put("savedDate", savedDate);
                return o.toString();
            } catch (Exception e) {
                return "{\"nextCourse\":\"\",\"time\":\"\",\"room\":\"\",\"remainingToday\":0,\"updatedAt\":0,\"stale\":true,\"savedDate\":\"\"}";
            }
        }
    }

    private ScheduleHubStore() {}

    public static String todayYmd() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static void save(Context context, String summaryJson, String todayCoursesJson, String dateYmd) {
        save(context, summaryJson, todayCoursesJson, dateYmd, null, null);
    }

    public static void save(Context context, String summaryJson, String todayCoursesJson,
                            String dateYmd, String fullScheduleJson, String week1MondayYmd) {
        if (context == null) return;
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        String d = (dateYmd == null || dateYmd.trim().isEmpty()) ? todayYmd() : dateYmd.trim();
        SharedPreferences.Editor ed = sp.edit()
                .putString(KEY_SUMMARY_JSON, summaryJson == null ? "" : summaryJson)
                .putString(KEY_TODAY_COURSES_JSON, todayCoursesJson == null ? "[]" : todayCoursesJson)
                .putString(KEY_TODAY_DATE, d)
                .putLong(KEY_UPDATED_AT, now);
        if (fullScheduleJson != null) {
            ed.putString(KEY_FULL_SCHEDULE_JSON, fullScheduleJson);
        }
        if (week1MondayYmd != null) {
            ed.putString(KEY_WEEK1_MONDAY, week1MondayYmd.trim());
        }
        ed.apply();
    }

    private static Calendar parseYmdCalendar(String ymd) {
        if (ymd == null) return null;
        String s = ymd.trim();
        if (s.length() < 10) return null;
        try {
            int y = Integer.parseInt(s.substring(0, 4));
            int m = Integer.parseInt(s.substring(5, 7));
            int d = Integer.parseInt(s.substring(8, 10));
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(y, m - 1, d, 0, 0, 0);
            c.set(Calendar.MILLISECOND, 0);
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    private static int calcWeekNumber(Calendar todayCal, String week1MondayYmd) {
        Calendar mon = parseYmdCalendar(week1MondayYmd);
        if (mon == null) return -1;
        Calendar todayZero = Calendar.getInstance();
        todayZero.clear();
        todayZero.set(
                todayCal.get(Calendar.YEAR),
                todayCal.get(Calendar.MONTH),
                todayCal.get(Calendar.DAY_OF_MONTH),
                0, 0, 0
        );
        todayZero.set(Calendar.MILLISECOND, 0);
        long diffDays = Math.round((todayZero.getTimeInMillis() - mon.getTimeInMillis()) / 86400000.0);
        if (diffDays < 0) return -1;
        return (int) (1 + diffDays / 7);
    }

    private static boolean containsInt(JSONArray arr, int target) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (arr.optInt(i, Integer.MIN_VALUE) == target) return true;
        }
        return false;
    }

    private static SummarySnapshot computeFromFullSnapshot(String rawFull, String week1MondayYmd,
                                                           String todayYmd, long updatedAt) {
        try {
            JSONArray arr = new JSONArray(rawFull);
            Calendar cal = Calendar.getInstance();
            int nowHHMM = cal.get(Calendar.HOUR_OF_DAY) * 100 + cal.get(Calendar.MINUTE);
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            int todayDow = (dow == Calendar.SUNDAY) ? 7 : (dow - 1);
            int todayWeek = calcWeekNumber(cal, week1MondayYmd);

            List<CourseItem> remaining = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String name = obj.optString("name", "").trim();
                if (name.isEmpty()) continue;

                String date = obj.optString("date", "").trim();
                boolean matched = false;
                if (date.length() >= 10) {
                    matched = todayYmd.equals(date.substring(0, 10));
                } else if (todayWeek >= 1) {
                    int d = obj.optInt("d", 0);
                    if (d == todayDow) {
                        int w = obj.optInt("w", 0);
                        if (w > 0) {
                            matched = (w == todayWeek);
                        } else {
                            int sw = obj.optInt("sw", 0);
                            int ew = obj.optInt("ew", 0);
                            if (sw > 0 && ew > 0 && todayWeek >= sw && todayWeek <= ew) {
                                matched = !containsInt(obj.optJSONArray("ex"), todayWeek);
                            }
                        }
                    }
                }
                if (!matched) continue;

                String time = obj.optString("time", "").trim();
                String room = obj.optString("room", "").trim();
                int st = obj.optInt("st", 0);
                int et = obj.optInt("et", 0);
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
                        remaining,
                        false,
                        todayYmd
                );
            }
            return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList(), false, todayYmd);
        } catch (Exception e) {
            return null;
        }
    }

    public static SummarySnapshot loadLiveSnapshot(Context context) {
        if (context == null) {
            return new SummarySnapshot("", "", "", 0, 0L, Collections.emptyList(), true, "");
        }
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String savedDate = sp.getString(KEY_TODAY_DATE, "");
        long updatedAt = sp.getLong(KEY_UPDATED_AT, 0L);
        String today = todayYmd();

        if (!today.equals(savedDate)) {
            String rawFull = sp.getString(KEY_FULL_SCHEDULE_JSON, "");
            if (rawFull != null && !rawFull.isEmpty()) {
                String week1Mon = sp.getString(KEY_WEEK1_MONDAY, "");
                SummarySnapshot inferred = computeFromFullSnapshot(rawFull, week1Mon, today, updatedAt);
                if (inferred != null) {
                    return inferred;
                }
            }
            return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList(), true, savedDate);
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
                            remaining,
                            false,
                            savedDate
                    );
                }
                return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList(), false, savedDate);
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
                return new SummarySnapshot(nc, tm, rm, rem, ts, list, false, savedDate);
            } catch (Exception ignored) {
            }
        }

        return new SummarySnapshot("", "", "", 0, updatedAt, Collections.emptyList(), false, savedDate);
    }
}
