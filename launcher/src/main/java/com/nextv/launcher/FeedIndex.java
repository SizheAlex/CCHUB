package com.nextv.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * 订阅页上每张卡片的点击地址和从地址里取出的播放 ID。
 * 先记在 files/feed-index.json，打开订阅或识别地址时覆盖同一条地址的旧记录。
 */
final class FeedIndex {
    private static final int FEEDS = 30;
    private static final int ITEMS = 80;
    private static final Object LOCK = new Object();

    private FeedIndex() {
    }

    static void remember(Context context, String feedUrl, LauncherContent.Card[] cards) {
        synchronized (LOCK) {
            write(context, feedUrl, cards);
        }
    }

    /** 这条订阅上次记下的前几张海报地址，按订阅里的顺序。 */
    static java.util.List<String> pictures(Context context, String feedUrl, int limit) {
        java.util.List<String> pictures = new java.util.ArrayList<String>();
        if (context == null || feedUrl == null) {
            return pictures;
        }
        JSONObject root;
        synchronized (LOCK) {
            root = new JsonFile(new File(context.getFilesDir(), "feed-index.json")).readObject();
        }
        JSONArray feeds = root == null ? null : root.optJSONArray("feeds");
        for (int i = 0; feeds != null && i < feeds.length(); i++) {
            JSONObject entry = feeds.optJSONObject(i);
            if (entry == null || !feedUrl.equals(entry.optString("url", ""))) {
                continue;
            }
            JSONArray items = entry.optJSONArray("items");
            for (int j = 0; items != null && j < items.length() && pictures.size() < limit; j++) {
                JSONObject item = items.optJSONObject(j);
                String picture = item == null ? "" : item.optString("picture", "");
                if (picture.length() > 0) {
                    pictures.add(picture);
                }
            }
        }
        return pictures;
    }

    private static void write(Context context, String feedUrl, LauncherContent.Card[] cards) {
        if (context == null || feedUrl == null || feedUrl.length() == 0 || cards == null || cards.length == 0) {
            return;
        }
        JSONArray items = new JSONArray();
        int kept = 0;
        for (int i = 0; i < cards.length && kept < ITEMS; i++) {
            LauncherContent.Card card = cards[i];
            if (card == null) {
                continue;
            }
            String link = card.link == null ? "" : card.link;
            String title = card.title == null ? "" : card.title;
            if (link.length() == 0 && title.length() == 0) {
                continue;
            }
            JSONObject item = new JSONObject();
            try {
                item.put("title", title);
                item.put("picture", card.picture == null ? "" : card.picture);
                item.put("link", link);
                item.put("id", HtmlFilms.playId(link));
                item.put("year", card.year == null ? "" : card.year);
                item.put("score", card.score == null ? "" : card.score);
            } catch (org.json.JSONException ignored) {
                continue;
            }
            items.put(item);
            kept++;
        }
        if (items.length() == 0) {
            return;
        }
        File file = new File(context.getFilesDir(), "feed-index.json");
        JSONObject root = new JsonFile(file).readObject();
        if (root == null) {
            root = new JSONObject();
        }
        JSONArray feeds = root.optJSONArray("feeds");
        if (feeds == null) {
            feeds = new JSONArray();
        }
        JSONArray next = new JSONArray();
        for (int i = 0; i < feeds.length(); i++) {
            JSONObject entry = feeds.optJSONObject(i);
            if (entry == null || feedUrl.equals(entry.optString("url", ""))) {
                continue;
            }
            next.put(entry);
        }
        JSONObject entry = new JSONObject();
        try {
            entry.put("url", feedUrl);
            entry.put("items", items);
        } catch (org.json.JSONException ignored) {
            return;
        }
        next.put(entry);
        while (next.length() > FEEDS) {
            next.remove(0);
        }
        JSONObject written = new JSONObject();
        try {
            written.put("feeds", next);
        } catch (org.json.JSONException ignored) {
            return;
        }
        new JsonFile(file).writeObject(written);
    }
}
