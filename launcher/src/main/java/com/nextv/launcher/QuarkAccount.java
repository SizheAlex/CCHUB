package com.nextv.launcher;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 夸克登录态只放在这台设备的私有配置里。 */
final class QuarkAccount {
    private static final String PREF = "nextv_quark";
    private static final String KEY = "cookie";

    private QuarkAccount() {
    }

    static boolean has(Context context) {
        return get(context).length() > 0;
    }

    static String get(Context context) {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static void save(Context context, String cookie) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY, cookie == null ? "" : cookie)
                .commit();
    }

    static void clear(Context context) {
        save(context, "");
    }

    static String without(String cookie, String name) {
        Map<String, String> values = parse(cookie);
        values.remove(name);
        return format(values);
    }

    static String value(String cookie, String name) {
        String found = parse(cookie).get(name);
        return found == null ? "" : found;
    }

    static String merge(String cookie, List<String> setCookies) {
        Map<String, String> values = parse(cookie);
        if (setCookies != null) {
            for (int i = 0; i < setCookies.size(); i++) {
                absorb(values, setCookies.get(i));
            }
        }
        return format(values);
    }

    private static void absorb(Map<String, String> values, String setCookie) {
        if (setCookie == null) {
            return;
        }
        int cut = setCookie.indexOf(';');
        String pair = (cut >= 0 ? setCookie.substring(0, cut) : setCookie).trim();
        int eq = pair.indexOf('=');
        if (eq <= 0) {
            return;
        }
        String name = pair.substring(0, eq).trim();
        String value = pair.substring(eq + 1).trim();
        if (name.length() == 0 || value.length() == 0) {
            return;
        }
        values.put(name, value);
    }

    private static Map<String, String> parse(String cookie) {
        Map<String, String> values = new LinkedHashMap<String, String>();
        if (cookie == null || cookie.length() == 0) {
            return values;
        }
        String[] parts = cookie.split(";");
        for (int i = 0; i < parts.length; i++) {
            String pair = parts[i].trim();
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            values.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        return values;
    }

    private static String format(Map<String, String> values) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (builder.length() > 0) {
                builder.append("; ");
            }
            builder.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return builder.toString();
    }
}
