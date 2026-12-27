package com.nextv.launcher;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * adb 探测奇异果 PlayRecordContentProvider。
 * <p>
 * {@code adb shell am broadcast -a com.nextv.launcher.PROBE_IQIYI_HISTORY -n com.nextv.launcher/.IqiyiHistoryProbe}
 * 看 {@code adb logcat -s NexTV/Probe:V}
 */
public final class IqiyiHistoryProbe extends BroadcastReceiver {
    static final String ACTION = "com.nextv.launcher.PROBE_IQIYI_HISTORY";
    private static final String TAG = "NexTV/Probe";

    private static final String[] URIS = {
            "content://com.huanwang.activityapi.PlayRecordContentProvider",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/history",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/record",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/records",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/list",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/all",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/playrecord",
            "content://com.huanwang.activityapi.PlayRecordContentProvider/play_record",
            "content://com.gala.video.PlayRecordContentProvider",
            "content://com.gala.video.PlayRecordContentProvider/history",
    };

    private static final String[] CALL_METHODS = {
            "getHistory",
            "getHistoryList",
            "queryHistory",
            "getPlayRecord",
            "getPlayRecords",
            "list",
            "query",
            "sync",
    };

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION.equals(intent.getAction())) {
            return;
        }
        final PendingResult pending = goAsync();
        Tasks.io("probe-iqiyi", new Runnable() {
            @Override
            public void run() {
                try {
                    Notice.info(TAG, "begin uid=" + android.os.Process.myUid());
                    ContentResolver resolver = context.getContentResolver();
                    for (int i = 0; i < URIS.length; i++) {
                        queryOne(resolver, URIS[i]);
                    }
                    for (int i = 0; i < CALL_METHODS.length; i++) {
                        callOne(resolver, URIS[0], CALL_METHODS[i]);
                        callOne(resolver, "content://com.gala.video.PlayRecordContentProvider", CALL_METHODS[i]);
                    }
                    Notice.info(TAG, "done");
                } catch (Throwable t) {
                    Notice.warn(TAG, "fatal " + t);
                } finally {
                    pending.finish();
                }
            }
        });
    }

    private static final long TIMEOUT_MS = 8000L;

    private static void queryOne(final ContentResolver resolver, final String uriText) {
        final Uri uri = Uri.parse(uriText);
        final Cursor[] holder = new Cursor[1];
        final Throwable[] error = new Throwable[1];
        final long start = System.currentTimeMillis();
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    holder[0] = resolver.query(uri, null, null, null, null);
                } catch (Throwable t) {
                    error[0] = t;
                }
            }
        }, "probe-iqiyi-query");
        worker.start();
        try {
            worker.join(TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long ms = System.currentTimeMillis() - start;
        if (worker.isAlive()) {
            Notice.warn(TAG, "query TIMEOUT " + ms + "ms " + uriText);
            worker.interrupt();
            return;
        }
        if (error[0] instanceof SecurityException) {
            Notice.warn(TAG, "query deny " + uriText + " " + error[0].getMessage());
            return;
        }
        if (error[0] != null) {
            Notice.warn(TAG, "query fail " + uriText + " " + error[0]);
            return;
        }
        Cursor cursor = holder[0];
        if (cursor == null) {
            Notice.info(TAG, "query null " + ms + "ms " + uriText);
            return;
        }
        try {
            String[] cols = cursor.getColumnNames();
            StringBuilder head = new StringBuilder();
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) {
                    head.append(',');
                }
                head.append(cols[i]);
            }
            Notice.info(TAG, "query ok " + ms + "ms rows=" + cursor.getCount()
                    + " cols=[" + head + "] " + uriText);
            int shown = 0;
            while (cursor.moveToNext() && shown < 5) {
                StringBuilder row = new StringBuilder("row").append(shown).append('{');
                for (int i = 0; i < cols.length; i++) {
                    if (i > 0) {
                        row.append(", ");
                    }
                    row.append(cols[i]).append('=');
                    try {
                        row.append(cursor.getString(i));
                    } catch (Exception e) {
                        row.append('?');
                    }
                }
                row.append('}');
                Notice.info(TAG, row.toString());
                shown++;
            }
        } finally {
            cursor.close();
        }
    }

    private static void callOne(final ContentResolver resolver, final String uriText, final String method) {
        final Bundle[] holder = new Bundle[1];
        final Throwable[] error = new Throwable[1];
        final long start = System.currentTimeMillis();
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    holder[0] = resolver.call(Uri.parse(uriText), method, null, null);
                } catch (Throwable t) {
                    error[0] = t;
                }
            }
        }, "probe-iqiyi-call");
        worker.start();
        try {
            worker.join(TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long ms = System.currentTimeMillis() - start;
        if (worker.isAlive()) {
            Notice.warn(TAG, "call TIMEOUT " + ms + "ms method=" + method + " " + uriText);
            worker.interrupt();
            return;
        }
        if (error[0] instanceof SecurityException) {
            Notice.warn(TAG, "call deny method=" + method + " " + uriText + " " + error[0].getMessage());
            return;
        }
        if (error[0] instanceof IllegalArgumentException) {
            Notice.info(TAG, "call skip method=" + method + " " + error[0].getMessage());
            return;
        }
        if (error[0] != null) {
            Notice.warn(TAG, "call fail method=" + method + " " + uriText + " " + error[0]);
            return;
        }
        Notice.info(TAG, "call ok " + ms + "ms method=" + method
                + " uri=" + uriText + " bundle=" + stringify(holder[0]));
    }

    private static String stringify(Bundle bundle) {
        if (bundle == null) {
            return "null";
        }
        StringBuilder text = new StringBuilder("{");
        boolean first = true;
        for (String key : bundle.keySet()) {
            if (!first) {
                text.append(", ");
            }
            first = false;
            text.append(key).append('=').append(bundle.get(key));
        }
        return text.append('}').toString();
    }
}
