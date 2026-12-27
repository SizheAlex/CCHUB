package com.nextv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;

/**
 * 详情页播放源的展示顺序，也是默认优先级。
 * 顺序记在全局，不跟某一影视节目走；VVPLAY 作为其中一项一起排。
 */
final class WatchSourceOrder {
    static final String VVPLAY = "vvplay";
    private static final String PREF = "watch_source_order";
    private static final String KEY = "order";
    /** 设置页默认名单：豆瓣常见平台，VVPLAY 垫底。咪咕是推广，不进这份名单。 */
    private static final String[] CATALOG = {
            "id:iqiyi", "id:qq", "id:youku", "id:bilibili", "id:mgtv", "id:newtv", VVPLAY
    };

    private WatchSourceOrder() {
    }

    static String keyOf(DoubanArt.WatchSource source) {
        if (source == null) {
            return "";
        }
        if (source.id.length() > 0) {
            return "id:" + source.id;
        }
        if (source.title.length() > 0) {
            return "title:" + source.title;
        }
        return "";
    }

    static String[] load(Context context) {
        if (context == null) {
            return new String[0];
        }
        String raw = prefs(context).getString(KEY, "");
        if (raw.length() == 0) {
            return new String[0];
        }
        String[] parts = raw.split("\n", -1);
        ArrayList<String> keys = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String key = parts[i].trim();
            if (key.length() > 0 && !keys.contains(key)) {
                keys.add(key);
            }
        }
        return keys.toArray(new String[keys.size()]);
    }

    static void save(Context context, String[] keys) {
        if (context == null) {
            return;
        }
        StringBuilder raw = new StringBuilder();
        if (keys != null) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] == null || keys[i].length() == 0) {
                    continue;
                }
                if (raw.length() > 0) {
                    raw.append('\n');
                }
                raw.append(keys[i]);
            }
        }
        prefs(context).edit().putString(KEY, raw.toString()).apply();
    }

    /** 设置页要排的全局名单：已保存的在前，缺的平台补上，VVPLAY 默认垫底。 */
    static String[] settingsKeys(String[] saved) {
        ArrayList<String> keys = new ArrayList<String>();
        if (saved != null) {
            for (int i = 0; i < saved.length; i++) {
                String key = saved[i];
                if (key != null && key.length() > 0 && !hidden(key) && !keys.contains(key)) {
                    keys.add(key);
                }
            }
        }
        int insertAt = keys.size();
        if (keys.contains(VVPLAY) && VVPLAY.equals(keys.get(keys.size() - 1))) {
            insertAt = keys.size() - 1;
        }
        for (int i = 0; i < CATALOG.length; i++) {
            String key = CATALOG[i];
            if (!keys.contains(key)) {
                keys.add(insertAt, key);
                insertAt++;
            }
        }
        if (!keys.contains(VVPLAY)) {
            keys.add(VVPLAY);
        }
        return keys.toArray(new String[keys.size()]);
    }

    static String titleOf(Context context, String key) {
        if (VVPLAY.equals(key)) {
            return context == null ? "VVPLAY" : Text.of(context, R.string.source_vvplay);
        }
        if ("id:iqiyi".equals(key)) {
            return "爱奇艺";
        }
        if ("id:qq".equals(key)) {
            return "腾讯视频";
        }
        if ("id:youku".equals(key)) {
            return "优酷视频";
        }
        if ("id:bilibili".equals(key)) {
            return "哔哩哔哩";
        }
        if ("id:mgtv".equals(key)) {
            return "芒果TV";
        }
        if ("id:newtv".equals(key)) {
            return "央视频";
        }
        if (key != null && key.startsWith("id:") && key.length() > 3) {
            return key.substring(3);
        }
        if (key != null && key.startsWith("title:") && key.length() > 6) {
            return key.substring(6);
        }
        return key == null ? "" : key;
    }

    static DoubanArt.WatchSource stubOf(Context context, String key) {
        if (key == null || VVPLAY.equals(key)) {
            return null;
        }
        String id = key.startsWith("id:") ? key.substring(3) : "";
        return new DoubanArt.WatchSource(id, titleOf(context, key), "watch://" + id, "", "");
    }

    static boolean hidden(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase();
        return lower.contains("migu") || lower.contains("cmvideo") || key.contains("咪咕");
    }

    /**
     * 用当前页的新顺序替换全局列表里这些源所占的位置。
     * 当前页没有的平台仍留在原来的全局位置。
     */
    static String[] merge(String[] saved, String[] visible) {
        ArrayList<String> global = unique(saved);
        ArrayList<String> vis = unique(visible);
        for (int i = 0; i < vis.size(); i++) {
            String key = vis.get(i);
            if (!global.contains(key)) {
                global.add(key);
            }
        }
        int next = 0;
        for (int i = 0; i < global.size(); i++) {
            if (vis.contains(global.get(i))) {
                global.set(i, vis.get(next++));
            }
        }
        return global.toArray(new String[global.size()]);
    }

    /** 当前页要展示的源：已记住的顺序在前，新出现的豆瓣平台随后，VVPLAY 默认垫底。 */
    static String[] displayKeys(DoubanArt.WatchSource[] watches, String[] saved) {
        ArrayList<String> keys = new ArrayList<String>();
        ArrayList<String> live = liveKeys(watches);
        if (saved != null) {
            for (int i = 0; i < saved.length; i++) {
                String key = saved[i];
                if (!hidden(key) && (VVPLAY.equals(key) || live.contains(key))) {
                    if (!keys.contains(key)) {
                        keys.add(key);
                    }
                }
            }
        }
        int insertAt = keys.size();
        if (keys.contains(VVPLAY) && VVPLAY.equals(keys.get(keys.size() - 1))) {
            // 用户没把 VVPLAY 提前时，新平台插在它前面，默认仍先走豆瓣源。
            insertAt = keys.size() - 1;
        }
        for (int i = 0; i < live.size(); i++) {
            String key = live.get(i);
            if (!keys.contains(key)) {
                keys.add(insertAt, key);
                insertAt++;
            }
        }
        if (!keys.contains(VVPLAY)) {
            keys.add(VVPLAY);
        }
        return keys.toArray(new String[keys.size()]);
    }

    static DoubanArt.WatchSource watchOf(DoubanArt.WatchSource[] watches, String key) {
        if (watches == null || key == null) {
            return null;
        }
        for (int i = 0; i < watches.length; i++) {
            if (key.equals(keyOf(watches[i]))) {
                return watches[i];
            }
        }
        return null;
    }

    static int indexOfWatch(DoubanArt.WatchSource[] watches, String key) {
        if (watches == null || key == null) {
            return -1;
        }
        for (int i = 0; i < watches.length; i++) {
            if (key.equals(keyOf(watches[i]))) {
                return i;
            }
        }
        return -1;
    }

    static String[] swap(String[] keys, int from, int to) {
        if (keys == null || from < 0 || to < 0 || from >= keys.length || to >= keys.length || from == to) {
            return keys;
        }
        String[] next = new String[keys.length];
        System.arraycopy(keys, 0, next, 0, keys.length);
        String hold = next[from];
        next[from] = next[to];
        next[to] = hold;
        return next;
    }

    private static ArrayList<String> unique(String[] keys) {
        ArrayList<String> out = new ArrayList<String>();
        if (keys == null) {
            return out;
        }
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            if (key != null && key.length() > 0 && !out.contains(key)) {
                out.add(key);
            }
        }
        return out;
    }

    private static ArrayList<String> liveKeys(DoubanArt.WatchSource[] watches) {
        ArrayList<String> live = new ArrayList<String>();
        if (watches == null) {
            return live;
        }
        for (int i = 0; i < watches.length; i++) {
            String key = keyOf(watches[i]);
            if (key.length() > 0 && !live.contains(key)) {
                live.add(key);
            }
        }
        return live;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
}
