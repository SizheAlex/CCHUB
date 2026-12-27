package com.nextv.launcher;

import android.content.Context;

/** The subscription address entered from the right-hand menu. */
final class SourceConfig {
    private static final String PREF = "source";
    private static final String URL = "url";
    private static final String PRESET = "http://9280.kstore.vip/newwex.json";

    private SourceConfig() {
    }

    static String url(Context context) {
        String stored = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(URL, PRESET);
        if (stored == null || stored.trim().length() == 0) {
            return PRESET;
        }
        return stored.trim();
    }

    static void save(Context context, String url) {
        String value = url == null ? "" : url.trim();
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(URL, value).apply();
    }
}
