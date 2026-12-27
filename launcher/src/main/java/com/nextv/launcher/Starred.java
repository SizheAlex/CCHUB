package com.nextv.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;

/** 用户在直连或网盘列表里双击标出的地址，按影片分开保存。 */
final class Starred {
    static final class Item {
        final String film;
        final String label;
        final int group;
        final String lineName;
        final String flag;
        final int episode;
        final String url;

        Item(String film, String label, int group, String lineName, String flag, int episode, String url) {
            this.film = film == null ? "" : film;
            this.label = label == null ? "" : label;
            this.group = group;
            this.lineName = lineName == null ? "" : lineName;
            this.flag = flag == null ? "" : flag;
            this.episode = episode;
            this.url = url == null ? "" : url;
        }

        String key() {
            return film + "\n" + group + "\n" + lineName + "\n" + flag + "\n" + episode + "\n" + url;
        }
    }

    private Starred() {
    }

    /** @return true when this address was newly marked. */
    static synchronized boolean remember(Context context, String film, String label, int group,
                                         String lineName, String flag, int episode, String url) {
        if (context == null) {
            return false;
        }
        Item next = new Item(film, label, group, lineName, flag, episode, url);
        if (next.lineName.length() == 0 && next.url.length() == 0) {
            return false;
        }
        ArrayList<Item> items = read(context);
        if (items == null) {
            // 文件损坏（已被挪成 .corrupt）。从空开始记新的一条，不会再把旧内容“合法化”地覆盖掉。
            items = new ArrayList<Item>();
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).key().equals(next.key())) {
                return false;
            }
        }
        items.add(next);
        return write(context, items);
    }

    static synchronized Item[] list(Context context, String film) {
        String title = film == null ? "" : film;
        ArrayList<Item> items = read(context);
        ArrayList<Item> found = new ArrayList<Item>();
        if (items == null) {
            return new Item[0];
        }
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (title.length() == 0 || item.film.equals(title)) {
                found.add(item);
            }
        }
        return found.toArray(new Item[0]);
    }

    private static JsonFile file(Context context) {
        return new JsonFile(new File(context.getFilesDir(), "starred.json"));
    }

    /** @return 已保存的条目；文件损坏时返回 null，调用方不要用空列表去覆盖它。 */
    private static ArrayList<Item> read(Context context) {
        JSONArray array = file(context).readArray();
        if (array == null) {
            return null;
        }
        ArrayList<Item> items = new ArrayList<Item>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) {
                continue;
            }
            items.add(new Item(obj.optString("film"), obj.optString("label"), obj.optInt("group"),
                    obj.optString("line"), obj.optString("flag"), obj.optInt("episode"), obj.optString("url")));
        }
        return items;
    }

    private static boolean write(Context context, ArrayList<Item> items) {
        JSONArray array = new JSONArray();
        try {
            for (int i = 0; i < items.size(); i++) {
                Item item = items.get(i);
                JSONObject obj = new JSONObject();
                obj.put("film", item.film);
                obj.put("label", item.label);
                obj.put("group", item.group);
                obj.put("line", item.lineName);
                obj.put("flag", item.flag);
                obj.put("episode", item.episode);
                obj.put("url", item.url);
                array.put(obj);
            }
        } catch (Exception error) {
            Notice.warn(Notice.DATA, "starred: " + error);
            return false;
        }
        return file(context).writeArray(array);
    }
}
