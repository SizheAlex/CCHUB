package com.nextv.launcher;

import android.content.Context;

/** 播放源内核地址，在订阅管理里填写。 */
final class SourceConfig {
    private static final String PREF = "source";
    private static final String URL = "url";

    private SourceConfig() {
    }

    static String url(Context context) {
        String stored = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(URL, "");
        return stored == null ? "" : stored.trim();
    }

    static void save(Context context, String url) {
        String value = url == null ? "" : url.trim();
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(URL, value).apply();
    }
}
