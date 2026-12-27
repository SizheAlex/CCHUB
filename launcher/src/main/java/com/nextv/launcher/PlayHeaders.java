package com.nextv.launcher;

import org.json.JSONObject;

/** 播放请求头里的封装标记。认准之后写进 {@code TVBox-Format}，下一次同一条线路直接用。 */
final class PlayHeaders {
    static final String FORMAT = "TVBox-Format";

    private PlayHeaders() {
    }

    static String formatOf(String json) {
        if (json == null || json.length() == 0) {
            return "";
        }
        try {
            String value = new JSONObject(json).optString(FORMAT, "");
            return value == null ? "" : value.trim().toLowerCase();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String merge(String json, String format) {
        if (format == null || format.length() == 0) {
            return json == null ? "" : json;
        }
        try {
            JSONObject object = json == null || json.length() == 0 ? new JSONObject() : new JSONObject(json);
            object.put(FORMAT, format);
            return object.toString();
        } catch (Throwable ignored) {
            return json == null ? "" : json;
        }
    }
}
