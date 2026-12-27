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
 * Played films, newest first. The landscape cover is kept on disk so history can open it immediately.
 * <p>
 * 并发模型：所有磁盘读写都在 {@link #EXECUTOR}（单线程）上进行；主线程只读内存快照
 * {@link #cache}，不会被磁盘或网络阻塞。封面下载在锁外完成，锁内只做 JSON 读改写。
 */
final class PlayHistory {
    private static final Object LOCK = new Object();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** index.json 的内存快照；首次访问时从磁盘加载，之后每次写入同步更新。 */
    private static JSONArray cache;
    private static JSONObject sourcesCache;
    /** 播放器进程里，画面出来之前不记历史。Dock 自己的写入不受这个开关影响。 */
    private static boolean remoteOpen;

    private PlayHistory() {
    }

    static LauncherContent.Card[] load(Context context) {
        JSONArray items = snapshot(context);
        if (items.length() == 0) {
            return new LauncherContent.Card[]{new LauncherContent.Card(Text.of(context, R.string.history_empty), null, false)};
        }
        int show = Math.min(items.length(), Math.max(1, ApiConfig.HISTORY_DISPLAY_LIMIT));
        File covers = covers(context);
        LauncherContent.Card[] cards = new LauncherContent.Card[show];
        for (int i = 0; i < show; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                cards[i] = new LauncherContent.Card(Text.of(context, R.string.history_empty), null, false);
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
            // 站外广播把集数写在 episodeName；episode 固定是 0，不能当成「第 1 集」。
            String episodeLabel = episodeName.length() > 0 ? episodeName
                    : (originPkg.length() == 0
                    ? Text.of(context, R.string.history_episode, item.optInt("episode", 0) + 1) : "");
            String openUri = item.optString("openUri", "");
            cards[i] = new LauncherContent.Card(
                    item.optString("title", ""), episodeLabel.length() == 0 ? null : episodeLabel,
                    false, null, true, 0, picture,
                    item.optString("id", ""), item.optString("year", ""),
                    null, null, null, null, null, null,
                    originPkg.length() == 0 ? null : originPkg,
                    openUri.length() == 0 ? null : openUri).withProgress(watchText(episodeLabel, item));
        }
        return cards;
    }

    /** 按 id 删除一条历史；完成后在主线程回调 {@code done}。 */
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

    /** 按来源包清空（App 发「删全部历史」且未带 videoId 时）。 */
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

    /** 站外条目回传删除用的 episodeId；没有则 ""。 */
    static String episodeId(Context context, String id) {
        JSONObject item = find(context, id);
        return item == null ? "" : item.optString("episodeId", "");
    }

    static int episode(Context context, String id) {
        JSONObject item = find(context, id);
        return item == null ? 0 : Math.max(0, item.optInt("episode", 0));
    }

    static long position(Context context, String id) {
        JSONObject item = find(context, id);
        return item == null ? 0L : Math.max(0L, item.optLong("position", 0L));
    }

    static String episodeName(Context context, String id) {
        JSONObject item = find(context, id);
        return item == null ? "" : item.optString("episodeName", "");
    }

    /** 左下角文案：观看至，加上集数和百分比里已经取到的部分。都没有就空。 */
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

    /** 进度和片长单位一致时给出 1–100。缺一截、或两者对不上，返回 -1。 */
    private static int watchPercent(JSONObject item) {
        long position = item.optLong("position", 0L);
        long duration = item.optLong("duration", 0L);
        if (position <= 0L || duration <= 0L) {
            return -1;
        }
        // 一边是毫秒、一边是秒时，大的那边会差出大约一千倍。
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

    /** Last source that actually played this film. Matched by title, and by year when both sides have one. */
    static final class Source {
        final int group;
        final String name;
        final String flag;
        final String sourceKey;

        Source(int group, String name, String flag, String sourceKey) {
            this.group = group;
            this.name = name == null ? "" : name;
            this.flag = flag == null ? "" : flag;
            this.sourceKey = sourceKey == null ? "" : sourceKey;
        }
    }

    static Source source(Context context, String title, String year) {
        String titleKey = norm(title);
        if (titleKey.length() == 0) {
            return null;
        }
        JSONObject all = sourcesSnapshot(context);
        String exactYear = norm(year);
        JSONObject hit = all.optJSONObject(titleKey + "\n" + exactYear);
        if (hit == null && exactYear.length() > 0) {
            hit = all.optJSONObject(titleKey + "\n");
        }
        if (hit == null && exactYear.length() == 0) {
            hit = newestTitle(all, titleKey);
        }
        if (hit == null) {
            return null;
        }
        if (hit.optString("name").length() == 0 && hit.optString("sourceKey").length() == 0) {
            return null;
        }
        return new Source(hit.optInt("group", 0), hit.optString("name"), hit.optString("flag"),
                hit.optString("sourceKey"));
    }

    static void holdRemote() {
        remoteOpen = false;
    }

    static void releaseRemote() {
        remoteOpen = true;
    }

    private static boolean accept(Context context) {
        if (context == null || !"com.nextv.player".equals(context.getPackageName())) {
            return true;
        }
        return remoteOpen;
    }

    static void rememberSource(Context context, LauncherContent.Card card, SourceCatalog.PlayLine line) {
        if (!accept(context) || card == null || line == null) {
            return;
        }
        final String titleKey = norm(card.title);
        if (titleKey.length() == 0) {
            return;
        }
        final String year = norm(card.year);
        final JSONObject entry = new JSONObject();
        try {
            entry.put("group", line.group);
            entry.put("name", line.name == null ? "" : line.name);
            entry.put("flag", line.flag == null ? "" : line.flag);
            entry.put("sourceKey", line.sourceKey == null ? "" : line.sourceKey);
            entry.put("at", System.currentTimeMillis());
        } catch (Exception error) {
            Notice.warn(Notice.DATA, "rememberSource: " + error);
            return;
        }
        final Context app = context.getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                synchronized (LOCK) {
                    JSONObject all = copy(sourcesSnapshot(app));
                    try {
                        all.put(titleKey + "\n" + year, entry);
                        if (year.length() > 0) {
                            all.put(titleKey + "\n", entry);
                        }
                    } catch (Exception error) {
                        Notice.warn(Notice.DATA, "rememberSource: " + error);
                        return;
                    }
                    pruneSources(all);
                    if (sourcesFile(app).writeObject(all)) {
                        sourcesCache = all;
                    }
                }
            }
        });
    }

    static void remember(Context context, LauncherContent.Card card, String landscapeUrl,
                         int episode, long position, Runnable done) {
        remember(context, card, landscapeUrl, episode, "", position, -1L, -1L, null, done);
    }

    static void remember(Context context, LauncherContent.Card card, String landscapeUrl,
                         int episode, String episodeName, long position, Runnable done) {
        remember(context, card, landscapeUrl, episode, episodeName, position, -1L, -1L, null, done);
    }

    static void remember(Context context, LauncherContent.Card card, String landscapeUrl,
                         int episode, String episodeName, long position, long duration, Runnable done) {
        remember(context, card, landscapeUrl, episode, episodeName, position, duration, -1L, null, done);
    }

    /**
     * @param updatedAt 真实观看/更新时间（毫秒）；≤0 用当前时间
     * @param episodeId 站外回传删除用（奇异果等）；可空
     */
    static void remember(final Context context, final LauncherContent.Card card, final String landscapeUrl,
                         final int episode, final String episodeName, final long position,
                         final long duration, final long updatedAt, final String episodeId,
                         final Runnable done) {
        if (!accept(context) || card == null || card.id == null || card.id.length() == 0) {
            return;
        }
        final Context app = context.getApplicationContext();
        final long at = normalizeUpdatedAt(updatedAt);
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
                // 封面下载放在落盘之后。历史先出现，封面好了再补上。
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

    // ---- 内存快照 ----

    private static JSONArray snapshot(Context context) {
        synchronized (LOCK) {
            if (cache == null) {
                JSONArray loaded = indexFile(context).readArray();
                // 损坏时 readArray 已经把坏文件挪走；这里从空开始，但不立刻写盘，避免覆盖掉用户可能想救回的数据。
                cache = loaded == null ? new JSONArray() : loaded;
                migrateUpdatedAt(context);
                trimStoreIfNeeded(context);
            }
            return cache;
        }
    }

    /** 旧数据没有 updatedAt 时，按原数组顺序补相对时间，保持原先「先写入在前」的观感。 */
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

    /** 首次加载时若本地超过 {@link ApiConfig#HISTORY_STORE_LIMIT}，裁掉最旧的并落盘。 */
    private static void trimStoreIfNeeded(Context context) {
        int storeLimit = Math.max(1, ApiConfig.HISTORY_STORE_LIMIT);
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

    private static JSONObject sourcesSnapshot(Context context) {
        synchronized (LOCK) {
            if (sourcesCache == null) {
                JSONObject loaded = sourcesFile(context).readObject();
                sourcesCache = loaded == null ? new JSONObject() : loaded;
            }
            return sourcesCache;
        }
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

    // ---- 写入 ----

    /** @return 已经落盘的封面文件名；没有新封面时返回 ""。不持锁，可以慢。 */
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
        // 主线程可能正拿着旧快照在读，所以不要原地改旧对象，复制一份再改。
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
            // 远程封面地址始终保留：本地下载失败时历史行仍能直接用 URL 出图。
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
            // 站外历史（优酷等）带上源包名与回跳 deeplink；播放器同步条目不覆盖已有值。
            if (card.feed != null && card.feed.length() > 0) {
                kept.put("openUri", card.feed);
            }
            if (card.component != null && card.component.length() > 0 && card.component.indexOf('/') < 0) {
                kept.put("originPkg", card.component);
                String origin = originLabel(context, card.component);
                if (origin.length() > 0) {
                    kept.put("origin", origin);
                }
            }
        } catch (Exception error) {
            Notice.warn(Notice.DATA, "store: " + error);
            return;
        }
        next.put(kept);
        int storeLimit = Math.max(1, ApiConfig.HISTORY_STORE_LIMIT);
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

    /** 按 updatedAt 降序；缺字段的当作 0。 */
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

    /** 广播 viewTime：秒或毫秒；≤0 表示用当前时间。 */
    static long normalizeUpdatedAt(long raw) {
        if (raw <= 0L) {
            return System.currentTimeMillis();
        }
        if (raw < 1_000_000_000_000L) {
            return raw * 1000L;
        }
        return raw;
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

    // ---- 文件位置 ----

    private static JsonFile indexFile(Context context) {
        return new JsonFile(new File(directory(context), "index.json"));
    }

    private static JsonFile sourcesFile(Context context) {
        return new JsonFile(new File(directory(context), "sources.json"));
    }

    private static File covers(Context context) {
        File directory = new File(directory(context), "covers");
        if (!directory.isDirectory()) {
            directory.mkdirs();
        }
        return directory;
    }

    private static File directory(Context context) {
        File directory = new File(context.getFilesDir(), "play-history");
        if (!directory.isDirectory()) {
            directory.mkdirs();
        }
        return directory;
    }

    // ---- 工具 ----

    private static JSONObject newestTitle(JSONObject all, String titleKey) {
        JSONObject newest = null;
        long newestAt = Long.MIN_VALUE;
        java.util.Iterator<String> keys = all.keys();
        String prefix = titleKey + "\n";
        while (keys.hasNext()) {
            String key = keys.next();
            if (key == null || !key.startsWith(prefix) || key.length() == prefix.length()) {
                continue;
            }
            JSONObject item = all.optJSONObject(key);
            if (item == null) {
                continue;
            }
            long at = item.optLong("at", 0L);
            if (newest == null || at >= newestAt) {
                newest = item;
                newestAt = at;
            }
        }
        return newest;
    }

    private static void pruneSources(JSONObject all) {
        while (all.length() > 120) {
            String oldestKey = null;
            long oldestAt = Long.MAX_VALUE;
            java.util.Iterator<String> keys = all.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject item = all.optJSONObject(key);
                long at = item == null ? 0L : item.optLong("at", 0L);
                if (oldestKey == null || at < oldestAt) {
                    oldestKey = key;
                    oldestAt = at;
                }
            }
            if (oldestKey == null) {
                return;
            }
            all.remove(oldestKey);
        }
    }

    private static JSONObject copy(JSONObject source) {
        try {
            return new JSONObject(source.toString());
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    /** 站外历史来源应用名；未知包返回空串，由 UI 再回退到系统应用名。 */
    static String originName(Context context, String originPkg) {
        return originLabel(context, originPkg);
    }

    private static String originLabel(Context context, String originPkg) {
        if (originPkg == null || originPkg.length() == 0) {
            return "";
        }
        if ("com.cibn.tv".equals(originPkg)) {
            return Text.of(context, R.string.history_origin_cibn);
        }
        if ("com.xiaodianshi.tv.yst".equals(originPkg) || originPkg.indexOf("xiaodianshi") >= 0) {
            return Text.of(context, R.string.history_origin_yst);
        }
        if ("com.tcl.qiyiguo".equals(originPkg) || originPkg.indexOf("qiyiguo") >= 0) {
            return Text.of(context, R.string.history_origin_qiyi);
        }
        if ("com.ktcp.csvideo".equals(originPkg) || "com.ktcp.video".equals(originPkg)
                || originPkg.indexOf("ktcp") >= 0 || originPkg.indexOf("csvideo") >= 0) {
            return Text.of(context, R.string.history_origin_ktcp);
        }
        if ("com.hunantv.market".equals(originPkg) || originPkg.indexOf("hunantv") >= 0
                || originPkg.indexOf("mgtv") >= 0) {
            return Text.of(context, R.string.history_origin_mgtv);
        }
        if ("com.newtv.cboxtv".equals(originPkg) || originPkg.indexOf("newtv") >= 0
                || originPkg.indexOf("cboxtv") >= 0) {
            return Text.of(context, R.string.history_origin_newtv);
        }
        if ("com.nextv.player".equals(originPkg) || originPkg.indexOf("nextv.player") >= 0) {
            return Text.of(context, R.string.history_origin_nextv);
        }
        return "";
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim();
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
