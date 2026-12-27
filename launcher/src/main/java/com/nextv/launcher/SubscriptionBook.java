package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 用户自己添加的订阅：名称加地址，存在 files/subscriptions.json。内置的三档豆瓣热播也写在这里。 */
final class SubscriptionBook {
    static final String CHART_TV = "https://m.douban.com/subject_collection/tv_hot";
    static final String CHART_MOVIE = "https://m.douban.com/subject_collection/movie_hot_gaia";
    static final String CHART_VARIETY = "https://m.douban.com/subject_collection/show_hot";
    private static final String PREF = "nextv_launcher";
    private static final String SEEDED = "chart_seeded";

    static final class Item {
        final String name;
        final String url;
        /** html 或 douban。空字符串表示这条订阅还没有确认过识别规则。 */
        final String ruleKind;
        /** 网页卡片的标签路径。豆瓣规则用不到。 */
        final String ruleSignature;
        /** page 表示按分页再取，more 表示按下拉加载再取。 */
        final String ruleNext;
        /** wide 表示封面是横版，打开时用横版卡片。 */
        final String ruleShape;
        /** 当前这一屏之外再取的屏数。-1 表示这条订阅还是旧数据，打开时按两屏。 */
        final int ruleScreens;

        Item(String name, String url) {
            this(name, url, "", "", "", "");
        }

        Item(String name, String url, String ruleKind, String ruleSignature, String ruleNext, String ruleShape) {
            this(name, url, ruleKind, ruleSignature, ruleNext, ruleShape, -1);
        }

        Item(String name, String url, String ruleKind, String ruleSignature, String ruleNext, String ruleShape,
                int ruleScreens) {
            this.name = name;
            this.url = url;
            this.ruleKind = ruleKind == null ? "" : ruleKind;
            this.ruleSignature = ruleSignature == null ? "" : ruleSignature;
            this.ruleNext = ruleNext == null ? "" : ruleNext;
            this.ruleShape = ruleShape == null ? "" : ruleShape;
            this.ruleScreens = ruleScreens;
        }
    }

    private SubscriptionBook() {
    }

    static File file(android.content.Context context) {
        return new File(context.getFilesDir(), "subscriptions.json");
    }

    /** 读出订阅。第一次会把豆瓣热播剧、电影、综艺插到列表前面并记住，之后删除或调序都保留。 */
    static List<Item> open(android.content.Context context) {
        File file = file(context);
        List<Item> items = load(file);
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE);
        if (prefs.getBoolean(SEEDED, false)) {
            return items;
        }
        List<Item> presets = new ArrayList<Item>();
        presets.add(item(Text.of(context, R.string.shelf_douban_tv), CHART_TV));
        presets.add(item(Text.of(context, R.string.shelf_douban_movie), CHART_MOVIE));
        presets.add(item(Text.of(context, R.string.shelf_douban_variety), CHART_VARIETY));
        insertMissing(items, presets);
        save(file, items);
        prefs.edit().putBoolean(SEEDED, true).commit();
        return items;
    }

    static List<Item> load(File file) {
        List<Item> items = new ArrayList<Item>();
        JSONArray array = new JsonFile(file).readArray();
        if (array == null) {
            return items;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject object = array.optJSONObject(i);
            if (object == null) {
                continue;
            }
            Item item = item(object.optString("name", ""), object.optString("url", ""),
                    object.optString("ruleKind", ""), object.optString("ruleSignature", ""),
                    object.optString("ruleNext", ""), object.optString("ruleShape", ""),
                    object.has("ruleScreens") ? object.optInt("ruleScreens", 0) : -1);
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    static void save(File file, List<Item> items) {
        JSONArray array = new JSONArray();
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            JSONObject object = new JSONObject();
            try {
                object.put("name", item.name);
                object.put("url", item.url);
                if (item.ruleKind.length() > 0) {
                    object.put("ruleKind", item.ruleKind);
                    object.put("ruleSignature", item.ruleSignature);
                    object.put("ruleNext", item.ruleNext);
                    object.put("ruleShape", item.ruleShape);
                    if (item.ruleScreens >= 0) {
                        object.put("ruleScreens", item.ruleScreens);
                    }
                }
            } catch (org.json.JSONException ignored) {
                continue;
            }
            array.put(object);
        }
        new JsonFile(file).writeArray(array);
    }

    /** 名称为空或地址为空时返回 null。没有协议的地址补上 https://。 */
    static Item item(String name, String url) {
        return item(name, url, "", "", "", "");
    }

    static Item item(String name, String url, String ruleKind, String ruleSignature, String ruleNext, String ruleShape) {
        return item(name, url, ruleKind, ruleSignature, ruleNext, ruleShape, -1);
    }

    static Item item(String name, String url, String ruleKind, String ruleSignature, String ruleNext, String ruleShape,
            int ruleScreens) {
        String cleanName = name == null ? "" : name.trim();
        String cleanUrl = address(url);
        if (cleanName.length() == 0 || cleanUrl.length() == 0) {
            return null;
        }
        return new Item(cleanName, cleanUrl, ruleKind, ruleSignature, ruleNext, ruleShape, ruleScreens);
    }

    static String address(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.length() == 0) {
            return "";
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return url;
        }
        return "https://" + url;
    }

    /**
     * 把还没有的预设按顺序插到已有预设后面、其余订阅前面。
     * 已经存在的地址保持原位。
     */
    static void insertMissing(List<Item> items, List<Item> presets) {
        int at = 0;
        for (int i = 0; i < presets.size(); i++) {
            Item preset = presets.get(i);
            if (preset == null) {
                continue;
            }
            int found = indexOfUrl(items, preset.url);
            if (found >= 0) {
                at = Math.max(at, found + 1);
                continue;
            }
            items.add(Math.min(at, items.size()), preset);
            at++;
        }
    }

    static int indexOfUrl(List<Item> items, String url) {
        for (int i = 0; i < items.size(); i++) {
            if (url.equals(items.get(i).url)) {
                return i;
            }
        }
        return -1;
    }

    /** 把 index 往 direction（-1 或 1）换一位。越界时位置不变。 */
    static int move(List<Item> items, int index, int direction) {
        int next = index + direction;
        if (index < 0 || index >= items.size() || next < 0 || next >= items.size()) {
            return index;
        }
        items.add(next, items.remove(index));
        return next;
    }
}
