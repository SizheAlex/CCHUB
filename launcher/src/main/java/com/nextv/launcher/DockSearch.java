package com.nextv.launcher;

import android.app.Activity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

/** 影片搜索：豆瓣和网络源各留一份，不并到一起。源搜索只问播放器进程，不打开播放页。 */
final class DockSearch {
    // 仅用于取消播放器的搜索，不能让静态字段延长整个页面的生命周期。
    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static int token;
    /** rexxar 回 403 后先别再打它，改用 subject_suggest。 */
    private static long rexxarBlockedUntil;
    /** 同一个片名第二次再搜时直接用这次的结果，避免豆瓣把连着的重复请求回成空。 */
    private static final Map<String, LauncherContent.Card[]> CACHE = new LinkedHashMap<String, LauncherContent.Card[]>(24, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, LauncherContent.Card[]> eldest) {
            return size() > 24;
        }
    };

    private DockSearch() {
    }

    static void query(final Activity activity, String keyword, final SourceCatalog.VideoListener listener) {
        final int mine = ++token;
        final String word = keyword == null ? "" : keyword.trim();
        host = new WeakReference<>(activity);
        if (listener == null || activity == null) {
            return;
        }
        if (word.length() == 0) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (mine == token) {
                        listener.onVideos(new LauncherContent.Card[0]);
                    }
                }
            });
            return;
        }
        final LauncherContent.Card[] cached = cached(word);
        if (cached != null) {
            Notice.info(Notice.SOURCE, "dock search cache " + cached.length + " " + word);
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (mine == token && !activity.isFinishing()) {
                        listener.onVideos(cached, true);
                    }
                }
            });
            return;
        }
        final Mix mix = new Mix();
        final boolean askSources = PlayerKernel.reachable(activity);
        if (!askSources) {
            mix.sourceDone = true;
        }
        Tasks.io("dock-search", new Runnable() {
            @Override
            public void run() {
                if (mine != token) {
                    return;
                }
                LauncherContent.Card[] cards = fetch(word);
                if (cards == null && mine == token) {
                    pause();
                    cards = fetch(word);
                }
                final LauncherContent.Card[] found = cards;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (mine != token || activity.isFinishing()) {
                            return;
                        }
                        mix.doubanFailed = found == null;
                        mix.douban = found == null ? new LauncherContent.Card[0] : found;
                        mix.doubanReady = true;
                        publish(activity, listener, mine, word, mix);
                    }
                });
            }
        });
        if (!askSources) {
            return;
        }
        PlayerKernel.films(activity, word, new SourceCatalog.VideoListener() {
            @Override
            public void onVideos(LauncherContent.Card[] cards) {
            }

            @Override
            public void onVideos(LauncherContent.Card[] cards, boolean done) {
                if (mine != token || activity.isFinishing()) {
                    return;
                }
                mix.source = cards == null ? new LauncherContent.Card[0] : cards;
                mix.sourceDone = done;
                publish(activity, listener, mine, word, mix);
            }

            @Override
            public void onError(String message) {
                if (mine != token || activity.isFinishing()) {
                    return;
                }
                Notice.warn(Notice.SOURCE, "source search " + (message == null ? "" : message));
                mix.sourceDone = true;
                publish(activity, listener, mine, word, mix);
            }
        });
    }

    static void cancel() {
        token++;
        Activity activity = host.get();
        host.clear();
        PlayerKernel.cancelFilms(activity);
    }

    private static void publish(final Activity activity, final SourceCatalog.VideoListener listener, final int mine,
                                final String word, final Mix mix) {
        if (mine != token || activity.isFinishing() || !mix.doubanReady && !mix.sourceDone && mix.source.length == 0) {
            return;
        }
        if (!mix.doubanReady && mix.source.length == 0) {
            return;
        }
        final int generation = ++mix.request;
        if (mix.merging) {
            return;
        }
        mix.merging = true;
        final LauncherContent.Card[] douban = mix.douban.clone();
        final LauncherContent.Card[] source = mix.source.clone();
        final boolean finished = mix.doubanReady && mix.sourceDone;
        final boolean failed = mix.doubanFailed;
        final int sourceCount = source.length;
        Tasks.io("dock-merge", new Runnable() {
            @Override
            public void run() {
                final LauncherContent.Card[] merged;
                try {
                    String doubanName = Text.of(activity, R.string.search_tab_douban);
                    merged = join(side(word, douban, doubanName, true), side(word, source, null, false));
                } catch (Throwable error) {
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            mix.merging = false;
                            if (mine == token && !activity.isFinishing() && mix.request != generation) {
                                publish(activity, listener, mine, word, mix);
                            }
                        }
                    });
                    return;
                }
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        mix.merging = false;
                        if (mine != token || activity.isFinishing()) {
                            return;
                        }
                        if (!(finished && failed && merged.length == 0)) {
                            if (finished) {
                                remember(word, merged);
                                Notice.info(Notice.SOURCE, "dock search " + merged.length + " " + word
                                        + " douban " + douban.length + " source " + sourceCount);
                            }
                            listener.onVideos(merged, finished);
                        } else {
                            listener.onError("这次没有搜到");
                        }
                        if (mix.request != generation) {
                            publish(activity, listener, mine, word, mix);
                        }
                    }
                });
            }
        });
    }

    /**
     * 豆瓣按搜索词重排。网络源在播放器里已经按身份收成海报，这里保持那个顺序，不和豆瓣混成一张。
     */
    private static LauncherContent.Card[] side(final String word, LauncherContent.Card[] cards, String origin,
                                               boolean sort) {
        ArrayList<LauncherContent.Card> list = new ArrayList<LauncherContent.Card>();
        if (cards != null) {
            for (int i = 0; i < cards.length; i++) {
                LauncherContent.Card card = cards[i];
                if (card == null || card.title == null || card.title.length() == 0) {
                    continue;
                }
                String id = card.id == null || card.id.length() == 0 ? card.title : card.id;
                String label = origin == null || origin.length() == 0
                        ? (card.source == null ? "" : card.source) : origin;
                list.add(new LauncherContent.Card(
                        card.title, label, card.fresh, card.artwork, card.wide, card.plateColor,
                        card.picture, id, card.year, card.area, card.director, card.actor,
                        card.brief, card.score, card.episodes).withHits(card.hits));
            }
        }
        if (!sort) {
            return list.toArray(new LauncherContent.Card[list.size()]);
        }
        final int[] score = new int[list.size()];
        final ArrayList<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < list.size(); i++) {
            score[i] = FilmMatcher.searchScore(word, list.get(i).title);
            order.add(Integer.valueOf(i));
        }
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer left, Integer right) {
                int diff = score[left.intValue()] - score[right.intValue()];
                return diff != 0 ? diff : left.intValue() - right.intValue();
            }
        });
        LauncherContent.Card[] sorted = new LauncherContent.Card[list.size()];
        for (int i = 0; i < order.size(); i++) {
            sorted[i] = list.get(order.get(i).intValue());
        }
        return sorted;
    }

    private static LauncherContent.Card[] join(LauncherContent.Card[] douban, LauncherContent.Card[] source) {
        LauncherContent.Card[] all = new LauncherContent.Card[douban.length + source.length];
        System.arraycopy(douban, 0, all, 0, douban.length);
        System.arraycopy(source, 0, all, douban.length, source.length);
        return all;
    }

    private static final class Mix {
        private LauncherContent.Card[] douban = new LauncherContent.Card[0];
        private LauncherContent.Card[] source = new LauncherContent.Card[0];
        private boolean doubanReady;
        private boolean doubanFailed;
        private boolean sourceDone;
        private int request;
        private boolean merging;
    }

    private static LauncherContent.Card[] cached(String word) {
        synchronized (CACHE) {
            LauncherContent.Card[] cards = CACHE.get(word);
            return cards == null ? null : cards.clone();
        }
    }

    private static void remember(String word, LauncherContent.Card[] cards) {
        if (cards == null || cards.length == 0) {
            return;
        }
        synchronized (CACHE) {
            CACHE.put(word, cards.clone());
        }
    }

    private static void pause() {
        try {
            Thread.sleep(600);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static String searchBody(String word) throws Exception {
        String encoded = URLEncoder.encode(word, "UTF-8");
        if (System.currentTimeMillis() >= rexxarBlockedUntil) {
            String address = "https://m.douban.com/rexxar/api/v2/search/movie?count=20&q=" + encoded;
            String body = DoubanArt.doubanBody(address).trim();
            if (!body.startsWith("{")) {
                body = DoubanArt.request(address,
                        "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36",
                        "https://m.douban.com/", false, 262144).trim();
            }
            if (body.startsWith("{")) {
                return body;
            }
            rexxarBlockedUntil = System.currentTimeMillis() + 10L * 60L * 1000L;
            Notice.warn(Notice.SOURCE, "dock search rexxar blocked");
        }
        return DoubanArt.request(
                "https://movie.douban.com/j/subject_suggest?q=" + encoded,
                "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36",
                "https://movie.douban.com/", false, 65536).trim();
    }

    private static LauncherContent.Card[] fromSuggest(String word, String body) throws Exception {
        JSONArray items = new JSONArray(body);
        ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        for (int i = 0; i < items.length() && cards.size() < 20; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = item.optString("id", "");
            String title = item.optString("title", "").trim();
            if (!id.matches("\\d+") || title.length() == 0) {
                continue;
            }
            String picture = DoubanArt.largePoster(item.optString("img", "").trim());
            cards.add(new LauncherContent.Card(
                    title, bucket(title, item.optString("sub_title", "")), false, null, false, 0,
                    picture.length() == 0 ? null : picture,
                    "msearch:" + id,
                    item.optString("year", ""),
                    "", "", "", "", "", ""));
        }
        LauncherContent.Card[] found = cards.toArray(new LauncherContent.Card[cards.size()]);
        Notice.info(Notice.SOURCE, "dock search " + found.length + " " + word + " suggest");
        return found;
    }

    /** 网络失败或豆瓣没给列表时返回 null，真的没有影片时返回空数组。 */
    private static LauncherContent.Card[] fetch(String word) {
        try {
            String body = searchBody(word);
            if (body.startsWith("[")) {
                return fromSuggest(word, body);
            }
            if (!body.startsWith("{")) {
                Notice.warn(Notice.SOURCE, "dock search empty " + word);
                return null;
            }
            JSONArray items = new JSONObject(body).optJSONArray("items");
            if (items == null) {
                Notice.warn(Notice.SOURCE, "dock search empty " + word);
                return null;
            }
            ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
            for (int i = 0; i < items.length() && cards.size() < 20; i++) {
                JSONObject row = items.optJSONObject(i);
                JSONObject item = row == null ? null : row.optJSONObject("target");
                if (item == null) {
                    item = row;
                }
                if (item == null) {
                    continue;
                }
                String id = item.optString("id", "");
                String title = item.optString("title", "").trim();
                if (!id.matches("\\d+") || title.length() == 0) {
                    continue;
                }
                String picture = DoubanArt.largePoster(item.optString("cover_url", "").trim());
                String subtitle = item.optString("card_subtitle", "");
                cards.add(new LauncherContent.Card(
                        title, bucket(title, subtitle), false, null, false, 0,
                        picture.length() == 0 ? null : picture,
                        "msearch:" + id,
                        item.optString("year", ""),
                        "", "", "", "", "", ""));
            }
            LauncherContent.Card[] found = cards.toArray(new LauncherContent.Card[cards.size()]);
            String sample = cards.isEmpty() ? "" : cards.get(0).picture;
            Notice.info(Notice.SOURCE, "dock search " + cards.size() + " " + word
                    + (sample != null && sample.contains("/photo/l/") ? " large" : ""));
            return found;
        } catch (Exception error) {
            Notice.warn(Notice.SOURCE, "dock search " + error.getClass().getSimpleName());
            return null;
        }
    }

    private static String bucket(String title, String subtitle) {
        String blob = (title == null ? "" : title) + (subtitle == null ? "" : subtitle);
        if (blob.contains("动漫") || blob.contains("动画") || blob.contains("番")) {
            return "动漫";
        }
        if (blob.contains("剧")) {
            return "电视剧";
        }
        return "其他";
    }
}
