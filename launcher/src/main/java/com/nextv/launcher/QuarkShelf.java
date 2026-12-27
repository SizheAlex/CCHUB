package com.nextv.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;

/** 已经转存进用户自己夸克网盘的文件。点开即可播放，不必再转存一次。 */
final class QuarkShelf {
    static final class FileItem {
        final String film;
        final String name;
        final String fid;
        final long size;

        FileItem(String film, String name, String fid, long size) {
            this.film = film == null ? "" : film;
            this.name = name == null ? "" : name;
            this.fid = fid == null ? "" : fid;
            this.size = size;
        }
    }

    private QuarkShelf() {
    }

    static synchronized void remember(Context context, String film, String name, String fid, long size) {
        if (context == null || fid == null || fid.length() == 0) {
            return;
        }
        String title = film == null ? "" : film;
        String label = name == null || name.length() == 0 ? Text.of(context, R.string.disk_unnamed_file) : name;
        ArrayList<FileItem> items = read(context);
        if (items == null) {
            items = new ArrayList<FileItem>();
        }
        for (int i = 0; i < items.size(); i++) {
            FileItem item = items.get(i);
            if (item.fid.equals(fid) || (item.film.equals(title) && item.name.equals(label))) {
                items.set(i, new FileItem(title, label, fid, size > 0 ? size : item.size));
                write(context, items);
                return;
            }
        }
        items.add(new FileItem(title, label, fid, size));
        write(context, items);
    }

    static synchronized FileItem[] list(Context context, String film) {
        String title = film == null ? "" : film;
        ArrayList<FileItem> items = read(context);
        ArrayList<FileItem> found = new ArrayList<FileItem>();
        if (items == null) {
            return new FileItem[0];
        }
        for (int i = 0; i < items.size(); i++) {
            FileItem item = items.get(i);
            if (item.fid.length() == 0) {
                continue;
            }
            if (title.length() == 0 || item.film.equals(title)) {
                found.add(item);
            }
        }
        return found.toArray(new FileItem[0]);
    }

    static String label(Context context, FileItem item) {
        String name = item == null || item.name.length() == 0 ? Text.of(context, R.string.disk_unnamed_file) : item.name;
        if (item == null || item.size <= 0 || hasSize(name)) {
            return name;
        }
        return name + "  " + sizeText(item.size);
    }

    static String sizeText(long size) {
        if (size >= 1024L * 1024L * 1024L) {
            return trim(size / (1024d * 1024d * 1024d)) + "GB";
        }
        if (size >= 1024L * 1024L) {
            return trim(size / (1024d * 1024d)) + "MB";
        }
        if (size >= 1024L) {
            return trim(size / 1024d) + "KB";
        }
        return size + "B";
    }

    private static boolean hasSize(String name) {
        String lower = name.toLowerCase();
        return lower.contains("gb") || lower.contains("mb") || lower.contains("kb");
    }

    private static String trim(double value) {
        String text = String.format(java.util.Locale.US, "%.1f", value);
        if (text.endsWith(".0")) {
            return text.substring(0, text.length() - 2);
        }
        return text;
    }

    private static JsonFile file(Context context) {
        return new JsonFile(new File(context.getFilesDir(), "quark-shelf.json"));
    }

    /** @return 已保存的条目；文件损坏时返回 null。 */
    private static ArrayList<FileItem> read(Context context) {
        JSONArray array = file(context).readArray();
        if (array == null) {
            return null;
        }
        ArrayList<FileItem> items = new ArrayList<FileItem>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) {
                continue;
            }
            items.add(new FileItem(item.optString("film"), item.optString("name"),
                    item.optString("fid"), item.optLong("size")));
        }
        return items;
    }

    private static boolean write(Context context, ArrayList<FileItem> items) {
        JSONArray array = new JSONArray();
        try {
            for (int i = 0; i < items.size(); i++) {
                FileItem item = items.get(i);
                JSONObject json = new JSONObject();
                json.put("film", item.film);
                json.put("name", item.name);
                json.put("fid", item.fid);
                json.put("size", item.size);
                array.put(json);
            }
        } catch (Exception error) {
            Notice.warn(Notice.DATA, "quark shelf: " + error);
            return false;
        }
        return file(context).writeArray(array);
    }
}
