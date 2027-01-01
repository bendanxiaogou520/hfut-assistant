package com.bendanxiaogou.hfut;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

/**
 * 系统日历批量导入与清理助手（带 [HFUT_ASSISTANT] 专属标识与 15 分钟前提醒）
 */
public final class CalendarSyncHelper {

    public static final String TAG_BASE = "[HFUT_ASSISTANT]";

    private CalendarSyncHelper() {}

    public static long findWritableCalendarId(Context context) {
        ContentResolver cr = context.getContentResolver();
        String[] projection = new String[]{
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.VISIBLE
        };
        Cursor c = null;
        long fallbackId = -1L;
        boolean fallbackVisible = false;
        try {
            c = cr.query(CalendarContract.Calendars.CONTENT_URI, projection, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    int isPrimary = c.getInt(1);
                    int access = c.getInt(2);
                    int visible = c.getInt(3);
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        if (isPrimary == 1 && visible == 1) {
                            return id;
                        }
                        if (fallbackId < 0 || (visible == 1 && !fallbackVisible)) {
                            fallbackId = id;
                            fallbackVisible = (visible == 1);
                        }
                    }
                }
            }
        } finally {
            if (c != null) c.close();
        }
        return fallbackId;
    }

    public static int clearEventsByTag(Context context, String tagFilter) {
        ContentResolver cr = context.getContentResolver();
        String tag = (tagFilter == null || tagFilter.isEmpty()) ? TAG_BASE : tagFilter;
        String where = CalendarContract.Events.DESCRIPTION + " LIKE ?";
        String[] args = new String[]{"%" + tag + "%"};
        return cr.delete(CalendarContract.Events.CONTENT_URI, where, args);
    }

    private static int clearOldEventsExcludingBatch(ContentResolver cr, String scopeTag, String batchTag) {
        String tag = (scopeTag == null || scopeTag.isEmpty()) ? TAG_BASE : scopeTag;
        String where;
        String[] args;
        if ((TAG_BASE + "[SCHEDULE]").equals(tag)) {
            // 兼容清理旧版本未带 [SCHEDULE] 后缀的历史课表事件，避免新旧两份重复
            where = "((" + CalendarContract.Events.DESCRIPTION + " LIKE ?) OR ("
                    + CalendarContract.Events.DESCRIPTION + " LIKE ? AND "
                    + CalendarContract.Events.DESCRIPTION + " NOT LIKE ?)) AND "
                    + CalendarContract.Events.DESCRIPTION + " NOT LIKE ?";
            args = new String[]{"%" + tag + "%", "%" + TAG_BASE + "%", "%" + TAG_BASE + "[EXAM]%", "%" + batchTag + "%"};
        } else {
            where = CalendarContract.Events.DESCRIPTION + " LIKE ? AND "
                    + CalendarContract.Events.DESCRIPTION + " NOT LIKE ?";
            args = new String[]{"%" + tag + "%", "%" + batchTag + "%"};
        }
        return cr.delete(CalendarContract.Events.CONTENT_URI, where, args);
    }

    public static JSONObject importEvents(Context context, String eventsJson) throws Exception {
        long calId = findWritableCalendarId(context);
        if (calId < 0) {
            throw new Exception("未找到可用的手机系统日历账户，请先在系统日历中开启本地或云账户");
        }

        JSONArray arr;
        String scopeTag = TAG_BASE;
        String trimmed = eventsJson == null ? "" : eventsJson.trim();
        if (trimmed.startsWith("{")) {
            JSONObject wrapper = new JSONObject(trimmed);
            arr = wrapper.optJSONArray("events");
            String scope = wrapper.optString("scope", "").trim().toUpperCase();
            if ("SCHEDULE".equals(scope)) {
                scopeTag = TAG_BASE + "[SCHEDULE]";
            } else if ("EXAM".equals(scope)) {
                scopeTag = TAG_BASE + "[EXAM]";
            }
        } else {
            arr = new JSONArray(trimmed.isEmpty() ? "[]" : trimmed);
        }

        if (arr == null || arr.length() == 0) {
            throw new Exception("没有可导入的日程数据");
        }

        ContentResolver cr = context.getContentResolver();
        String tz = TimeZone.getDefault().getID();
        String batchTag = "[BATCH:" + System.currentTimeMillis() + ":" + UUID.randomUUID().toString().substring(0, 8) + "]";
        Set<String> seenKeys = new HashSet<>();
        int imported = 0;

        try {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject ev = arr.optJSONObject(i);
                if (ev == null) continue;
                String title = ev.optString("title", "").trim();
                long startMs = ev.optLong("startMs", 0L);
                long endMs = ev.optLong("endMs", 0L);
                if (title.isEmpty() || startMs <= 0L) continue;
                if (endMs <= startMs) {
                    endMs = startMs + 90L * 60L * 1000L;
                }
                String location = ev.optString("location", "").trim();
                String dedupKey = title + "|" + startMs + "|" + endMs + "|" + location;
                if (!seenKeys.add(dedupKey)) {
                    continue;
                }
                String desc = ev.optString("description", "").trim();
                String tagLine = scopeTag + " " + batchTag;
                String fullDesc = desc.isEmpty() ? tagLine : (desc + "\n" + tagLine);
                int reminderMin = ev.optInt("reminderMinutes", 15);

                ContentValues values = new ContentValues();
                values.put(CalendarContract.Events.CALENDAR_ID, calId);
                values.put(CalendarContract.Events.TITLE, title);
                values.put(CalendarContract.Events.EVENT_LOCATION, location);
                values.put(CalendarContract.Events.DESCRIPTION, fullDesc);
                values.put(CalendarContract.Events.DTSTART, startMs);
                values.put(CalendarContract.Events.DTEND, endMs);
                values.put(CalendarContract.Events.EVENT_TIMEZONE, tz);
                values.put(CalendarContract.Events.HAS_ALARM, reminderMin >= 0 ? 1 : 0);

                Uri inserted = cr.insert(CalendarContract.Events.CONTENT_URI, values);
                if (inserted != null) {
                    imported++;
                    if (reminderMin >= 0) {
                        try {
                            long eventId = ContentUris.parseId(inserted);
                            ContentValues rem = new ContentValues();
                            rem.put(CalendarContract.Reminders.EVENT_ID, eventId);
                            rem.put(CalendarContract.Reminders.MINUTES, reminderMin);
                            rem.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
                            cr.insert(CalendarContract.Reminders.CONTENT_URI, rem);
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } catch (Exception e) {
            try {
                clearEventsByTag(context, batchTag);
            } catch (Exception ignored) {
            }
            throw e;
        }

        if (imported <= 0) {
            throw new Exception("未能写入新日程，已保留原有日历事件");
        }

        int cleared;
        try {
            cleared = clearOldEventsExcludingBatch(cr, scopeTag, batchTag);
        } catch (Exception e) {
            try {
                clearEventsByTag(context, batchTag);
            } catch (Exception ignored) {
            }
            throw e;
        }

        JSONObject res = new JSONObject();
        res.put("ok", true);
        res.put("imported", imported);
        res.put("cleared", cleared);
        return res;
    }
}
