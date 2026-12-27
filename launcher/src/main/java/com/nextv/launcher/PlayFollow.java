package com.nextv.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 追更 / 收藏（站外 favorite 广播），存储与展示规则对齐 {@link PlayHistory}：
 * 落盘上限 {@link ApiConfig#FOLLOW_STORE_LIMIT}，轨道展示 {@link ApiConfig#FOLLOW_DISPLAY_LIMIT}，
 * 字段与 Card 形态同历史（封面、来源图标、进度/更新文案、openUri）。
 */
final class PlayFollow {
    private static final Object LOCK = new Object();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static JSONArray cache;

    private PlayFollow() {
    }

    static LauncherContent.Card[] load(Context context) {
        JSONArray items = snapshot(context);
        if (items.length() == 0) {
            return new LauncherContent.Card[]{
                    new LauncherContent.Card(Text.of(context, R.string.follow_empty), null, false)};
        }
        int show = Math.min(items.length(), Math.max(1, ApiConfig.FOLLOW_DISPLAY_LIMIT));
        File covers = covers(context);
        LauncherContent.Card[] cards = new LauncherContent.Card[show];
        for (int i = 0; i < show; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                cards[i] = new LauncherContent.Card(Text.of(context, R.string.follow_empty), null, false);
                continue;
            }
            String cover = item.optString("cover", "");
            File file = cover.length() == 0 ? null : new File(covers, cover);
            String picture = file != null && file.isFile() && file.length() > 0
                    ? file.getAbsolutePath() : item.optString("url", "");
            if (picture.length() == 0) {
                picture = null;
            }
            String episodeName = item.optString("episodeName", "");
            String originPkg = item.optString("originPkg", "");
            String episodeLabel = episodeName.length() > 0 ? episodeName : "";
            String openUri = item.optString("openUri", "");
            cards[i] = new LauncherContent.Card(
                    item.optString("title", ""), episodeLabel.length() == 0 ? null : episodeLabel,
                    false, null, true, 0, picture,
                    item.optString("id", ""), item.optString("year", ""),
                    null, null, null, null, null, null,
                    originPkg.length() == 0 ? null : originPkg,
                    openUri.length() == 0 ? null : openUri).withProgress(progressText(context, episodeLabel, item));
        }
        return cards;
    }

    static void remove(Context context, String id, Runnable done) {
        if (context == null || id == null || id.length() == 0) {
            if (done != null) {
                MAIN.post(done);
            }
            return;
        }
        final Context app = context.getApplicationContext();
        final String target = id;
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    JSONArray items = snapshot(app);
                    JSONArray next = new JSONArray();
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null || target.equals(item.optString("id"))) {
                            continue;
                        }
                        next.put(item);
                    }
                    cache = next;
                    indexFile(app).writeArray(next);
                    prune(covers(app), next);
                }
                if (done != null) {
                    MAIN.post(done);
                }
            }
        });
    }

    /** 按来源包清空（桌面/App 发「删全部收藏」且未带 videoId 时）。 */
    static void removeByOriginPkg(Context context, String originPkg, Runnable done) {
        if (context == null || originPkg == null || originPkg.length() == 0) {
            if (done != null) {
                MAIN.post(done);
            }
            return;
        }
        final Context app = context.getApplicationContext();
        final String pkg = originPkg;
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    JSONArray items = snapshot(app);
                    JSONArray next = new JSONArray();
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        if (pkg.equals(item.optString("originPkg"))) {
                            continue;
                        }
                        next.put(item);
                    }
                    cache = next;
                    indexFile(app).writeArray(next);
                    prune(covers(app), next);
                }
                if (done != null) {
                    MAIN.post(done);
                }
            }
        });
    }

    static void remember(Context context, LauncherContent.Card card, String landscapeUrl,
                         int episode, String episodeName, long position, long duration, Runnable done) {
        remember(context, card, landscapeUrl, episode, episodeName, position, duration, -1L, null, done);
    }

    static void remember(final Context context, final LauncherContent.Card card, final String landscapeUrl,
                         final int episode, final String episodeName, final long position,
                         final long duration, final long updatedAt, final String episodeId,
                         final Runnable done) {
        if (context == null || card == null || card.id == null || card.id.length() == 0) {
            return;
        }
        final Context app = context.getApplicationContext();
        final long at = PlayHistory.normalizeUpdatedAt(updatedAt);
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                String url = landscapeUrl == null ? "" : landscapeUrl;
                String episodeText = episodeName == null ? "" : episodeName;
                synchronized (LOCK) {
                    store(app, card, url, "", episode, episodeText, position, duration, at, episodeId);
                }
                if (done != null) {
                    MAIN.post(done);
                }
                refreshStatus(app, card.id, done);
                String coverName = fetchCover(app, card.id, url);
                if (coverName.length() == 0) {
                    return;
                }
                synchronized (LOCK) {
                    store(app, card, url, coverName, episode, episodeText, position, duration, at, episodeId);
                }
                if (done != null) {
                    MAIN.post(done);
                }
            }
        });
    }

    static String episodeId(Context context, String id) {
        JSONObject item = find(context, id);
        return item == null ? "" : item.optString("episodeId", "");
    }

    static boolean has(Context context, String id) {
        return find(context, id) != null;
    }

    /**
     * 查一遍追更条目的播出状态（已完结的不再查），有变化就写盘并回调 done。
     * id 非空时只查这一条（刚加追更时用）。
     */
    static void refreshStatus(Context context, final String id, final Runnable done) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        Tasks.io("follow-status", new Runnable() {
            @Override
            public void run() {
                JSONArray items;
                synchronized (LOCK) {
                    items = copy(snapshot(app));
                }
                boolean changed = false;
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null || FollowStatus.ENDED.equals(item.optString("status"))) {
                        continue;
                    }
                    String itemId = item.optString("id", "");
                    if (id != null && !id.equals(itemId)) {
                        continue;
                    }
                    String subject = item.optString("doubanId", "");
                    if (subject.length() == 0) {
                        subject = doubanOf(itemId);
                    }
                    if (subject.length() == 0) {
                        subject = DoubanArt.subjectForTitle(item.optString("title", ""), item.optString("year", ""));
                    }
                    if (subject.length() == 0) {
                        continue;
                    }
                    JSONObject json = DoubanArt.subjectJson(subject);
                    if (json == null) {
                        continue;
                    }
                    if (saveStatus(app, itemId, subject, FollowStatus.of(json))) {
                        changed = true;
                    }
                }
                if (changed && done != null) {
                    MAIN.post(done);
                }
            }
        });
    }

    private static boolean saveStatus(Context context, String id, String subject, String status) {
        synchronized (LOCK) {
            JSONArray items = snapshot(context);
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || !id.equals(item.optString("id"))) {
                    continue;
                }
                if (status.equals(item.optString("status", "")) && subject.equals(item.optString("doubanId", ""))) {
                    return false;
                }
                try {
                    item.put("doubanId", subject);
                    item.put("status", status);
                } catch (Exception ignored) {
                    return false;
                }
                indexFile(context).writeArray(items);
                return true;
            }
            return false;
        }
    }

    private static String doubanOf(String id) {
        String plain = id == null ? "" : id.trim();
        if (plain.startsWith("nextv:")) {
            plain = plain.substring("nextv:".length());
        }
        String subject = FilmMatcher.doubanOf(plain);
        return subject == null ? "" : subject;
    }

    private static JSONArray copy(JSONArray source) {
        try {
            return new JSONArray(source.toString());
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    /** 追更卡片下方：有播出状态就显示状态，否则显示看到哪。 */
    private static String progressText(Context context, String episodeLabel, JSONObject item) {
        String status = FollowStatus.label(context, item.optString("status", ""));
        return status.length() > 0 ? status : watchText(episodeLabel, item);
    }

    private static String watchText(String episodeLabel, JSONObject item) {
        int percent = watchPercent(item);
        boolean episode = episodeLabel != null && episodeLabel.length() > 0;
        if (!episode && percent < 0) {
            return "";
        }
        StringBuilder text = new StringBuilder("观看至");
        if (episode) {
            text.append(' ').append(episodeLabel);
        }
        if (percent >= 0) {
            text.append(' ').append(percent).append('%');
        }
        return text.toString();
    }

    private static int watchPercent(JSONObject item) {
        long position = item.optLong("position", 0L);
        long duration = item.optLong("duration", 0L);
        if (position <= 0L || duration <= 0L) {
            return -1;
        }
        if (position > duration * 500L) {
            position = position / 1000L;
        } else if (duration > position * 500L) {
            duration = duration / 1000L;
        }
        if (duration <= 0L || position > duration) {
            return -1;
        }
        int percent = (int) Math.round(position * 100.0 / duration);
        if (percent < 1) {
            return 1;
        }
        return percent > 100 ? 100 : percent;
    }

    private static JSONArray snapshot(Context context) {
        synchronized (LOCK) {
            if (cache == null) {
                JSONArray loaded = indexFile(context).readArray();
                cache = loaded == null ? new JSONArray() : loaded;
                migrateUpdatedAt(context);
                trimStoreIfNeeded(context);
            }
            return cache;
        }
    }

    private static void migrateUpdatedAt(Context context) {
        if (cache == null || cache.length() == 0) {
            return;
        }
        long base = System.currentTimeMillis();
        boolean dirty = false;
        for (int i = 0; i < cache.length(); i++) {
            JSONObject item = cache.optJSONObject(i);
            if (item == null || item.has("updatedAt")) {
                continue;
            }
            try {
                item.put("updatedAt", base - i);
                dirty = true;
            } catch (Exception ignored) {
            }
        }
        if (!dirty) {
            return;
        }
        JSONArray sorted = sortByUpdatedAt(cache);
        if (indexFile(context).writeArray(sorted)) {
            cache = sorted;
        }
    }

    private static void trimStoreIfNeeded(Context context) {
        int storeLimit = Math.max(1, ApiConfig.FOLLOW_STORE_LIMIT);
        if (cache == null || cache.length() <= storeLimit) {
            return;
        }
        JSONArray sorted = sortByUpdatedAt(cache);
        JSONArray trimmed = new JSONArray();
        for (int i = 0; i < storeLimit && i < sorted.length(); i++) {
            trimmed.put(sorted.opt(i));
        }
        if (indexFile(context).writeArray(trimmed)) {
            cache = trimmed;
            prune(covers(context), trimmed);
        }
    }

    private static String fetchCover(Context context, String id, String landscapeUrl) {
        if (landscapeUrl.length() == 0 || !landscapeUrl.startsWith("http")) {
            return "";
        }
        String name = hash(id) + ".jpg";
        File destination = new File(covers(context), name);
        JSONObject existing = find(context, id);
        String previousUrl = existing == null ? "" : existing.optString("url", "");
        boolean same = landscapeUrl.equals(previousUrl) && destination.isFile() && destination.length() > 0;
        if (same || PosterLoader.save(landscapeUrl, destination)) {
            return name;
        }
        return "";
    }

    private static JSONObject find(Context context, String id) {
        if (id == null || id.length() == 0) {
            return null;
        }
        JSONArray items = snapshot(context);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) {
                return item;
            }
        }
        return null;
    }

    private static void store(Context context, LauncherContent.Card card, String landscapeUrl, String coverName,
                              int episode, String episodeName, long position, long duration,
                              long updatedAt, String episodeId) {
        JSONArray items = snapshot(context);
        JSONObject previous = null;
        JSONArray next = new JSONArray();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            if (card.id.equals(item.optString("id"))) {
                previous = item;
            } else {
                next.put(item);
            }
        }
        JSONObject kept = previous == null ? new JSONObject() : copy(previous);
        try {
            kept.put("id", card.id);
            kept.put("title", card.title == null ? "" : card.title);
            kept.put("year", card.year == null ? "" : card.year);
            if (coverName.length() > 0) {
                kept.put("cover", coverName);
            } else if (!kept.has("cover")) {
                kept.put("cover", "");
            }
            if (landscapeUrl.length() > 0) {
                kept.put("url", landscapeUrl);
            } else if (!kept.has("url")) {
                kept.put("url", "");
            }
            if (episode >= 0) {
                kept.put("episode", episode);
            }
            if (episodeName.length() > 0) {
                kept.put("episodeName", episodeName);
            }
            if (position >= 0) {
                kept.put("position", position);
            }
            if (duration > 0L) {
                kept.put("duration", duration);
            }
            if (episodeId != null && episodeId.length() > 0) {
                kept.put("episodeId", episodeId);
            }
            kept.put("updatedAt", updatedAt > 0L ? updatedAt : System.currentTimeMillis());
            if (card.feed != null && card.feed.length() > 0) {
                kept.put("openUri", card.feed);
            }
            if (card.component != null && card.component.length() > 0 && card.component.indexOf('/') < 0) {
                kept.put("originPkg", card.component);
                String origin = PlayHistory.originName(context, card.component);
                if (origin.length() > 0) {
                    kept.put("origin", origin);
                }
            }
        } catch (Exception error) {
            Notice.warn(Notice.DATA, "follow store: " + error);
            return;
        }
        next.put(kept);
        int storeLimit = Math.max(1, ApiConfig.FOLLOW_STORE_LIMIT);
        JSONArray sorted = sortByUpdatedAt(next);
        JSONArray ordered = new JSONArray();
        for (int i = 0; i < sorted.length() && ordered.length() < storeLimit; i++) {
            ordered.put(sorted.opt(i));
        }
        if (indexFile(context).writeArray(ordered)) {
            cache = ordered;
        }
        prune(covers(context), ordered);
    }

    private static JSONArray sortByUpdatedAt(JSONArray items) {
        int n = items == null ? 0 : items.length();
        JSONObject[] rows = new JSONObject[n];
        for (int i = 0; i < n; i++) {
            rows[i] = items.optJSONObject(i);
        }
        Arrays.sort(rows, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                long ta = a == null ? 0L : a.optLong("updatedAt", 0L);
                long tb = b == null ? 0L : b.optLong("updatedAt", 0L);
                return Long.compare(tb, ta);
            }
        });
        JSONArray out = new JSONArray();
        for (int i = 0; i < rows.length; i++) {
            if (rows[i] != null) {
                out.put(rows[i]);
            }
        }
        return out;
    }

    private static void prune(File covers, JSONArray items) {
        File[] files = covers.listFiles();
        if (files == null) {
            return;
        }
        for (int i = 0; i < files.length; i++) {
            String name = files[i].getName();
            if (!name.endsWith(".jpg")) {
                continue;
            }
            boolean used = false;
            for (int j = 0; j < items.length(); j++) {
                JSONObject item = items.optJSONObject(j);
                if (item != null && name.equals(item.optString("cover"))) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                files[i].delete();
            }
        }
    }

    private static JsonFile indexFile(Context context) {
        return new JsonFile(new File(directory(context), "index.json"));
    }

    private static File covers(Context context) {
        File directory = new File(directory(context), "covers");
        if (!directory.isDirectory()) {
            directory.mkdirs();
        }
        return directory;
    }

    private static File directory(Context context) {
        File directory = new File(context.getFilesDir(), "play-follow");
        if (!directory.isDirectory()) {
            directory.mkdirs();
        }
        return directory;
    }

    private static JSONObject copy(JSONObject source) {
        try {
            return new JSONObject(source.toString());
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes("UTF-8"));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < digest.length; i++) {
                builder.append(String.format("%02x", digest[i] & 0xff));
            }
            return builder.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
