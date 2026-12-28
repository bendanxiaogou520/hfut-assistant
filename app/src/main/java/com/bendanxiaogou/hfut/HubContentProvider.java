package com.bendanxiaogou.hfut;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/**
 * 只读 ContentProvider，供玽启动器等外部应用读取今日课表摘要。
 * Authority: ${applicationId}.hubprovider (com.hfut.assistant.hubprovider)
 * URI: content://com.hfut.assistant.hubprovider/summary
 */
public class HubContentProvider extends ContentProvider {

    private static final int CODE_SUMMARY = 1;
    private UriMatcher uriMatcher;

    @Override
    public boolean onCreate() {
        Context ctx = getContext();
        String authority = (ctx != null ? ctx.getPackageName() : "com.hfut.assistant") + ".hubprovider";
        uriMatcher = new UriMatcher(UriMatcher.NO_MATCH);
        uriMatcher.addURI(authority, "summary", CODE_SUMMARY);
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (uriMatcher == null || uriMatcher.match(uri) != CODE_SUMMARY) {
            return null;
        }
        Context ctx = getContext();
        ScheduleHubStore.SummarySnapshot snap = ScheduleHubStore.loadLiveSnapshot(ctx);
        MatrixCursor cursor = new MatrixCursor(new String[]{"json"}, 1);
        cursor.addRow(new Object[]{snap.toSummaryJson()});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        if (uriMatcher != null && uriMatcher.match(uri) == CODE_SUMMARY) {
            return "vnd.android.cursor.item/vnd.hfut.assistant.summary";
        }
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
