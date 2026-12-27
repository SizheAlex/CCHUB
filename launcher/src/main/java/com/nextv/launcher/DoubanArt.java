package com.nextv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 豆瓣资料与横版剧照：只用 HttpURLConnection + org.json，不依赖 TVBox。
 * 网络方法都在调用方自己的线程里跑；文案整理复用 FilmMatcher。
 */
final class DoubanArt {
    private static final LruCache<String, String[]> BACKDROP_CACHE = new LruCache<String, String[]>(32);
    private static final String LANDSCAPE_PREF = "douban-cover";
    private static final int PHOTO_PAGE = 50;
    private static final int PHOTO_PAGES_MAX = 60;
    private static final int PHOTO_THREADS = 4;
    private static final long PHOTO_TIMEOUT_SECONDS = 30L;
    /** 豆瓣用这个 cookie 认浏览器。没有它，连着的搜索会回 403。 */
    private static final String BID = bid();
    /** 搜索接口把同一张海报压成 120 像素高。公开大图用照片编号，不带这个压缩参数。 */
    private static final Pattern POSTER_ID = Pattern.compile("/p(\\d+)\\.");

    private DoubanArt() {
    }

    /** 豆瓣「去哪儿看」里的一个播放来源（平台名 + 跳转）。 */
    static final class WatchSource {
        final String id;
        final String title;
        final String uri;
        final String url;
        final String appBundleId;
        final String icon;

        WatchSource(String id, String title, String uri, String url, String appBundleId) {
            this(id, title, uri, url, appBundleId, "");
        }

        WatchSource(String id, String title, String uri, String url, String appBundleId, String icon) {
            this.id = id == null ? "" : id;
            this.title = title == null ? "" : title;
            this.uri = uri == null ? "" : uri;
            this.url = url == null ? "" : url;
            this.appBundleId = appBundleId == null ? "" : appBundleId;
            this.icon = icon == null ? "" : icon;
        }
    }

    /** 一次详情请求的结果：资料卡 + 「去哪儿看」列表（复用同一份 JSON，不再多打接口）。 */
    static final class SubjectDetail {
        final LauncherContent.Card card;
        final WatchSource[] watches;
        /** {@link FilmCatalog#SERIES}、{@link FilmCatalog#MOVIE}、{@link FilmCatalog#VARIETY}；认不出是 -1。 */
        final int kind;

        SubjectDetail(LauncherContent.Card card, WatchSource[] watches) {
            this(card, watches, -1);
        }

        SubjectDetail(LauncherContent.Card card, WatchSource[] watches, int kind) {
            this.card = card;
            this.watches = watches == null ? new WatchSource[0] : watches;
            this.kind = kind;
        }
    }

    // ---- 网络 ----

    static LauncherContent.Card fetchDouban(String id) {
        SubjectDetail detail = fetchSubject(id);
        return detail == null ? null : detail.card;
    }

    /**
     * 拉条目详情并解析「去哪儿看」。id 形如 {@code msearch:37296949}。
     * 优先读 {@code vendors[]}，没有再用 {@code linewatches[]}。
     */
    static SubjectDetail fetchSubject(String id) {
        if (id == null || !id.startsWith("msearch:")) {
            return null;
        }
        String subject = id.substring("msearch:".length()).trim();
        JSONObject json = subjectJson(subject);
        if (json == null) {
            return null;
        }
        return new SubjectDetail(cardFromSubject(json, id), parseWatchSources(json), kindOf(json));
    }

    /**
     * 详情页三种片子：电影、电视剧、综艺。
     * 综艺看类型里的真人秀 / 脱口秀 / 综艺；其余按 subtype、is_tv 分成电影或电视剧。
     */
    static int kindOf(JSONObject json) {
        if (json == null) {
            return -1;
        }
        if (variety(json.optJSONArray("genres"))) {
            return FilmCatalog.VARIETY;
        }
        String subtype = json.optString("subtype", "");
        if ("tv".equals(subtype) || json.optBoolean("is_tv", false)) {
            return FilmCatalog.SERIES;
        }
        if ("movie".equals(subtype) || !json.optBoolean("is_tv", true)) {
            return FilmCatalog.MOVIE;
        }
        return json.optInt("episodes_count", 0) > 0 ? FilmCatalog.SERIES : FilmCatalog.MOVIE;
    }

    static boolean variety(JSONArray genres) {
        if (genres == null) {
            return false;
        }
        for (int i = 0; i < genres.length(); i++) {
            String genre = genres.optString(i, "");
            if ("真人秀".equals(genre) || "脱口秀".equals(genre) || "综艺".equals(genre)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 豆瓣详情页「喜欢这部电影的人也喜欢」前 {@code limit} 部。
     * 走移动页 HTML，名单与网页一致；rexxar {@code /recommendations} 是另一套算法推荐。
     */
    static LauncherContent.Card[] recommendations(String subject, int limit) {
        LauncherContent.Card[] none = new LauncherContent.Card[0];
        if (subject == null || !subject.matches("\\d+") || limit <= 0) {
            return none;
        }
        String html = doubanBody("https://m.douban.com/movie/subject/" + subject + "/");
        return parseRelatedHtml(html, limit);
    }

    /** 解析详情页推荐栏。移动页 {@code subject-rec} 与桌面 {@code recommendations-bd} 都能认。 */
    static LauncherContent.Card[] parseRelatedHtml(String html, int limit) {
        LauncherContent.Card[] none = new LauncherContent.Card[0];
        if (html == null || html.length() == 0 || limit <= 0) {
            return none;
        }
        String block = relatedBlock(html);
        if (block.length() == 0) {
            return none;
        }
        Matcher matcher = RELATED_SUBJECT.matcher(block);
        ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        String lastId = "";
        while (matcher.find() && cards.size() < limit) {
            String id = matcher.group(1);
            if (id.equals(lastId)) {
                continue;
            }
            int from = matcher.start();
            int to = Math.min(block.length(), matcher.end() + 700);
            String slice = block.substring(from, to);
            String title = relatedTitle(slice);
            if (title.length() == 0) {
                continue;
            }
            lastId = id;
            String picture = largePoster(relatedPicture(slice));
            cards.add(relatedCard(title, id, picture, relatedScore(slice)));
        }
        return cards.toArray(new LauncherContent.Card[cards.size()]);
    }

    private static final Pattern RELATED_SUBJECT = Pattern.compile("subject/(\\d+)");
    private static final Pattern RELATED_POSTER = Pattern.compile(
            "(?:data-src|src)=\"(https://[^\"]+doubanio[^\"]+)\"");
    private static final Pattern RELATED_H3 = Pattern.compile("<h3>([^<]+)</h3>");
    private static final Pattern RELATED_ALT = Pattern.compile("alt=\"([^\"]+)\"");
    private static final Pattern RELATED_DD = Pattern.compile("<dd>\\s*<a[^>]*>([^<]+)</a>");
    private static final Pattern RELATED_RATE = Pattern.compile("subject-rate[^>]*>([^<]+)<");
    private static final int SCORE_THREADS = 4;
    private static final long SCORE_TIMEOUT_SECONDS = 12L;

    private static String relatedBlock(String html) {
        int start = html.indexOf("subject-rec");
        if (start < 0) {
            start = html.indexOf("recommendations-bd");
        }
        if (start < 0) {
            start = html.indexOf("喜欢这部");
        }
        if (start < 0) {
            return "";
        }
        String block = html.substring(start);
        int end = block.indexOf("</section>");
        if (end < 0) {
            end = block.indexOf("id=\"comments-section\"");
        }
        if (end < 0) {
            end = block.indexOf("的短评");
        }
        if (end > 0) {
            block = block.substring(0, end);
        }
        return block;
    }

    private static String relatedTitle(String slice) {
        Matcher h3 = RELATED_H3.matcher(slice);
        if (h3.find()) {
            return h3.group(1).trim();
        }
        Matcher dd = RELATED_DD.matcher(slice);
        if (dd.find()) {
            return dd.group(1).trim();
        }
        Matcher alt = RELATED_ALT.matcher(slice);
        if (alt.find()) {
            return alt.group(1).trim();
        }
        return "";
    }

    private static String relatedPicture(String slice) {
        Matcher matcher = RELATED_POSTER.matcher(slice);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static String relatedScore(String slice) {
        Matcher matcher = RELATED_RATE.matcher(slice);
        return matcher.find() ? FilmMatcher.formatScore(matcher.group(1).trim()) : "";
    }

    private static LauncherContent.Card relatedCard(String title, String id, String picture, String score) {
        return new LauncherContent.Card(
                title, null, false, null, false, 0, picture.length() == 0 ? null : picture,
                "msearch:" + id, "", "", "", "", "", score == null ? "" : score, "");
    }

    /** 移动页推荐栏没有分数时，按条目补豆瓣评分。 */
    static LauncherContent.Card[] fillRelatedScores(final LauncherContent.Card[] cards) {
        if (cards == null || cards.length == 0) {
            return cards == null ? new LauncherContent.Card[0] : cards;
        }
        boolean missing = false;
        for (int i = 0; i < cards.length; i++) {
            if (cards[i].score == null || cards[i].score.length() == 0) {
                missing = true;
                break;
            }
        }
        if (!missing) {
            return cards;
        }
        ExecutorService pool = Executors.newFixedThreadPool(SCORE_THREADS);
        List<Callable<String>> jobs = new ArrayList<Callable<String>>();
        for (int i = 0; i < cards.length; i++) {
            final LauncherContent.Card card = cards[i];
            jobs.add(new Callable<String>() {
                @Override
                public String call() {
                    if (card.score != null && card.score.length() > 0) {
                        return card.score;
                    }
                    return scoreOfSubject(card.id);
                }
            });
        }
        try {
            List<Future<String>> done = pool.invokeAll(jobs, SCORE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            LauncherContent.Card[] filled = new LauncherContent.Card[cards.length];
            for (int i = 0; i < cards.length; i++) {
                String score = cards[i].score == null ? "" : cards[i].score;
                Future<String> job = done.get(i);
                if (score.length() == 0 && job.isDone() && !job.isCancelled()) {
                    try {
                        String next = job.get();
                        if (next != null) {
                            score = next;
                        }
                    } catch (Exception ignored) {
                    }
                }
                filled[i] = score.length() == 0 ? cards[i]
                        : relatedCard(cards[i].title, subjectOf(cards[i].id),
                        cards[i].picture == null ? "" : cards[i].picture, score);
            }
            return filled;
        } catch (InterruptedException error) {
            return cards;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String scoreOfSubject(String cardId) {
        JSONObject json = scoreJson(subjectOf(cardId));
        if (json == null) {
            return "";
        }
        JSONObject rating = json.optJSONObject("rating");
        if (rating == null) {
            return "";
        }
        String raw = rating.optString("value", "");
        if (raw.length() == 0) {
            raw = String.valueOf(rating.optDouble("value", 0));
        }
        return FilmMatcher.formatScore(raw);
    }

    /** 推荐条目以电影为主，先走 movie 接口，避免每条都先打一次 tv。 */
    private static JSONObject scoreJson(String subject) {
        if (subject == null || !subject.matches("\\d+")) {
            return null;
        }
        String body = doubanBody("https://m.douban.com/rexxar/api/v2/movie/" + subject);
        if (!body.startsWith("{") || !body.contains("\"rating\"")) {
            String tv = doubanBody("https://m.douban.com/rexxar/api/v2/tv/" + subject);
            if (tv.startsWith("{") && tv.contains("\"rating\"")) {
                body = tv;
            }
        }
        if (!body.startsWith("{")) {
            return null;
        }
        try {
            return new JSONObject(body);
        } catch (Exception error) {
            return null;
        }
    }

    private static String subjectOf(String cardId) {
        if (cardId != null && cardId.startsWith("msearch:")) {
            return cardId.substring("msearch:".length()).trim();
        }
        return cardId == null ? "" : cardId.trim();
    }

    static LauncherContent.Card[] parseRecommendations(String body, int limit) {
        LauncherContent.Card[] none = new LauncherContent.Card[0];
        if (body == null || !body.startsWith("[") || limit <= 0) {
            return none;
        }
        try {
            JSONArray items = new JSONArray(body);
            java.util.ArrayList<LauncherContent.Card> cards = new java.util.ArrayList<LauncherContent.Card>();
            for (int i = 0; i < items.length() && cards.size() < limit; i++) {
                JSONObject item = items.optJSONObject(i);
                LauncherContent.Card card = recommendCard(item);
                if (card != null) {
                    cards.add(card);
                }
            }
            return cards.toArray(new LauncherContent.Card[cards.size()]);
        } catch (Exception error) {
            Notice.warn(Notice.ART, "douban recommend " + error.getClass().getSimpleName());
            return none;
        }
    }

    private static LauncherContent.Card recommendCard(JSONObject item) {
        if (item == null) {
            return null;
        }
        String id = item.optString("id", "").trim();
        String title = item.optString("title", "").trim();
        if (!id.matches("\\d+") || title.length() == 0) {
            return null;
        }
        String picture = DoubanList.picture(item);
        String subtitle = item.optString("card_subtitle", "");
        String year = yearOf(subtitle, item.optString("year", ""));
        JSONObject rating = item.optJSONObject("rating");
        String score = rating == null ? "" : FilmMatcher.formatScore(rating.optString("value", ""));
        return new LauncherContent.Card(
                title, null, false, null, false, 0, picture.length() == 0 ? null : picture,
                "msearch:" + id, year, "", "", "", "", score, "");
    }

    private static String yearOf(String subtitle, String year) {
        if (year != null && year.trim().length() > 0) {
            return year.trim();
        }
        if (subtitle == null) {
            return "";
        }
        String text = subtitle.trim();
        if (text.length() >= 4 && Character.isDigit(text.charAt(0))) {
            int end = 0;
            while (end < text.length() && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end == 4) {
                return text.substring(0, 4);
            }
        }
        return "";
    }

    /** 从已取到的详情 JSON 扫「去哪儿看」，不发网络。 */
    static WatchSource[] parseWatchSources(JSONObject json) {
        if (json == null) {
            return new WatchSource[0];
        }
        ArrayList<WatchSource> found = new ArrayList<WatchSource>();
        JSONArray vendors = json.optJSONArray("vendors");
        if (vendors != null) {
            for (int i = 0; i < vendors.length(); i++) {
                JSONObject item = vendors.optJSONObject(i);
                if (promotedVendor(item)) {
                    continue;
                }
                WatchSource source = vendorOf(item);
                if (source != null) {
                    found.add(source);
                }
            }
        }
        if (found.isEmpty()) {
            JSONArray lines = json.optJSONArray("linewatches");
            if (lines != null) {
                for (int i = 0; i < lines.length(); i++) {
                    JSONObject item = lines.optJSONObject(i);
                    if (promotedVendor(item) || promotedVendor(item == null ? null : item.optJSONObject("source"))) {
                        continue;
                    }
                    WatchSource source = linewatchOf(item);
                    if (source != null) {
                        found.add(source);
                    }
                }
            }
        }
        return found.toArray(new WatchSource[0]);
    }

    /** 豆瓣「去哪儿看」里的推广位不展示，目前主要是咪咕。 */
    private static boolean promotedVendor(JSONObject item) {
        if (item == null) {
            return false;
        }
        if (item.optBoolean("is_ad", false)) {
            return true;
        }
        String id = item.optString("id", item.optString("literal", "")).toLowerCase();
        String title = item.optString("title", item.optString("name", ""));
        String bundle = item.optString("app_bundle_id", "").toLowerCase();
        return id.contains("migu") || bundle.contains("migu") || bundle.contains("cmvideo")
                || title.contains("咪咕") || title.contains("咪视频");
    }

    private static WatchSource vendorOf(JSONObject item) {
        if (item == null) {
            return null;
        }
        String title = item.optString("title", "").trim();
        String id = item.optString("id", "").trim();
        String uri = item.optString("uri", "").trim();
        String url = item.optString("url", "").trim();
        if (title.length() == 0) {
            return null;
        }
        if (uri.length() == 0 && url.length() == 0) {
            return null;
        }
        return new WatchSource(id, title, uri, url, item.optString("app_bundle_id", ""),
                item.optString("icon", ""));
    }

    private static WatchSource linewatchOf(JSONObject item) {
        if (item == null) {
            return null;
        }
        JSONObject source = item.optJSONObject("source");
        String title = source == null ? "" : source.optString("name", "").trim();
        String id = source == null ? "" : source.optString("literal", "").trim();
        String uri = item.optString("source_uri", "").trim();
        String url = item.optString("url", "").trim();
        if (title.length() == 0) {
            return null;
        }
        if (uri.length() == 0 && url.length() == 0) {
            return null;
        }
        String icon = source == null ? "" : source.optString("pic", "");
        if (icon.length() == 0 && source != null) {
            icon = source.optString("icon", "");
        }
        return new WatchSource(id, title, uri, url, "", icon);
    }

    private static LauncherContent.Card cardFromSubject(JSONObject json, String id) {
        try {
            String episodes = "";
            int count = json.optInt("episodes_count", 0);
            if (count > 0) {
                episodes = count + " 集";
            }
            String score = "";
            JSONObject rating = json.optJSONObject("rating");
            if (rating != null) {
                score = FilmMatcher.formatScore(rating.optString("value", ""));
            }
            return new LauncherContent.Card(
                    "", null, false, null, true, 0, null, id,
                    json.optString("year", ""),
                    joinText(json.optJSONArray("countries")),
                    joinNames(json.optJSONArray("directors")),
                    joinNames(json.optJSONArray("actors")),
                    FilmMatcher.plain(json.optString("intro", "")),
                    score,
                    episodes);
        } catch (Exception error) {
            Notice.warn(Notice.ART, "douban detail " + error.getClass().getSimpleName());
            return null;
        }
    }

    /** 豆瓣条目详情（先按剧集取，取不到按电影取）；编号不对或网络失败返回 null。 */
    static JSONObject subjectJson(String subject) {
        if (subject == null || !subject.matches("\\d+")) {
            return null;
        }
        String body = doubanBody("https://m.douban.com/rexxar/api/v2/tv/" + subject);
        if (!body.startsWith("{") || !body.contains("\"intro\"")) {
            String movie = doubanBody("https://m.douban.com/rexxar/api/v2/movie/" + subject);
            if (movie.startsWith("{") && movie.contains("\"intro\"")) {
                body = movie;
            }
        }
        if (!body.startsWith("{")) {
            return null;
        }
        try {
            return new JSONObject(body);
        } catch (Exception error) {
            return null;
        }
    }

    static String[] landscapeForTitle(Context context, String title, String year) {
        String[] empty = new String[0];
        String subject = subjectForTitle(title, year);
        if (subject.length() == 0) {
            return empty;
        }
        String[] posters = landscapePosters(context, "msearch:" + subject);
        return posters == null ? empty : posters;
    }

    /** 按片名和年份在豆瓣找条目编号，找不到返回空串。 */
    static String subjectForTitle(String title, String year) {
        if (title == null || title.trim().length() == 0) {
            return "";
        }
        try {
            String address = "https://movie.douban.com/j/subject_suggest?q=" + URLEncoder.encode(title, "UTF-8");
            String body = request(address,
                    "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/91.0.4472.120 Mobile Safari/537.36",
                    "https://movie.douban.com/", false, 65536).trim();
            if (!body.startsWith("[")) {
                return "";
            }
            return matchSubject(new JSONArray(body), title, year);
        } catch (Exception error) {
            Notice.warn(Notice.ART, "douban suggest " + error.getClass().getSimpleName());
            return "";
        }
    }

    static String matchSubject(JSONArray items, String title, String year) {
        String want = compact(title);
        String wantYear = year == null ? "" : year.trim();
        String sameName = "";
        String first = "";
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String type = item.optString("type", "");
            if (!"movie".equals(type) && !"tv".equals(type)) {
                continue;
            }
            String id = item.optString("id", "");
            if (!id.matches("\\d+")) {
                continue;
            }
            if (first.length() == 0) {
                first = id;
            }
            if (!compact(item.optString("title", "")).equals(want)) {
                continue;
            }
            if (wantYear.length() > 0 && wantYear.equals(item.optString("year", ""))) {
                return id;
            }
            if (sameName.length() == 0) {
                sameName = id;
            }
        }
        return sameName.length() > 0 ? sameName : first;
    }

    static String compact(String text) {
        if (text == null) {
            return "";
        }
        return text.replace(" ", "").replace("　", "").trim();
    }

    /**
     * 横版封面只取一张：最新上传的标准 16:9 海报；海报里没有 16:9 再看剧照，都没有才退到横图。
     * 选过的按豆瓣编号记住，同一部片子不再翻页。
     */
    static String[] landscapePosters(Context context, String id) {
        String[] cached = BACKDROP_CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        String[] empty = new String[0];
        String subject = id.substring("msearch:".length()).trim();
        if (!subject.matches("\\d+")) {
            return empty;
        }
        SharedPreferences prefs = context == null ? null
                : context.getSharedPreferences(LANDSCAPE_PREF, Context.MODE_PRIVATE);
        String url = prefs == null ? "" : prefs.getString(subject, "");
        if (url.length() == 0) {
            Newest covers = newestOf(subject, "covers");
            Newest photos = covers.wide.length() > 0 ? null : newestOf(subject, "photos");
            boolean complete = covers.complete && (photos == null || photos.complete);
            if (covers.wide.length() > 0) {
                url = covers.wide;
            } else if (photos.wide.length() > 0) {
                url = photos.wide;
            } else {
                url = covers.landscape.length() > 0 ? covers.landscape : photos.landscape;
            }
            if (url.length() == 0) {
                return empty;
            }
            if (prefs != null && complete) {
                prefs.edit().putString(subject, url).apply();
            }
        }
        String[] urls = new String[]{url};
        BACKDROP_CACHE.put(id, urls);
        return urls;
    }

    /**
     * list 是 covers（海报）或 photos（全部照片）。剧照页已经返回 500，列表又只按热度排、一页最多 50 张：
     * 先拿第一页知道总数，其余几页并发拉完再挑。
     */
    private static Newest newestOf(final String subject, String list) {
        final Newest pick = new Newest();
        String base = "https://m.douban.com/rexxar/api/v2/movie/" + subject + "/" + list + "?count="
                + PHOTO_PAGE + "&start=";
        int total = pick.offer(doubanBody(base + 0));
        if (total < 0) {
            base = base.replace("/movie/", "/tv/");
            total = pick.offer(doubanBody(base + 0));
        }
        if (total < 0) {
            pick.complete = false;
            return pick;
        }
        final String pageBase = base;
        int pages = Math.min(PHOTO_PAGES_MAX, (total + PHOTO_PAGE - 1) / PHOTO_PAGE);
        if (pages > 1) {
            ExecutorService pool = Executors.newFixedThreadPool(PHOTO_THREADS);
            List<Callable<Void>> jobs = new ArrayList<Callable<Void>>();
            for (int page = 1; page < pages; page++) {
                final int start = page * PHOTO_PAGE;
                jobs.add(new Callable<Void>() {
                    @Override
                    public Void call() {
                        String body = doubanBody(pageBase + start);
                        synchronized (pick) {
                            if (pick.offer(body) < 0) {
                                pick.complete = false;
                            }
                        }
                        return null;
                    }
                });
            }
            try {
                List<Future<Void>> done = pool.invokeAll(jobs, PHOTO_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                for (Future<Void> job : done) {
                    if (job.isCancelled()) {
                        synchronized (pick) {
                            pick.complete = false;
                        }
                    }
                }
            } catch (InterruptedException error) {
                pick.complete = false;
                Thread.currentThread().interrupt();
            } finally {
                pool.shutdownNow();
            }
        }
        synchronized (pick) {
            return pick;
        }
    }

    static boolean sixteenByNine(int width, int height) {
        return width >= 1000 && Math.abs(width * 9 - height * 16) * 200 <= width * 9;
    }

    /** 逐页喂进来，记住最新上传的 16:9 和最新的横图；一张 16:9 都没有才用横图。 */
    static final class Newest {
        private String wide = "";
        private String wideTime = "";
        private String landscape = "";
        private String landscapeTime = "";
        /** 有一页没拿到，挑出来的就不一定是最新的，不记到磁盘。 */
        boolean complete = true;

        /** @return 这一页报的照片总数；不是照片列表返回 -1 */
        int offer(String body) {
            try {
                JSONObject json = new JSONObject(body);
                JSONArray photos = json.optJSONArray("photos");
                if (photos == null) {
                    return -1;
                }
                for (int i = 0; i < photos.length(); i++) {
                    JSONObject photo = photos.optJSONObject(i);
                    JSONObject image = photo == null ? null : photo.optJSONObject("image");
                    JSONObject large = image == null ? null : image.optJSONObject("large");
                    if (large == null) {
                        continue;
                    }
                    int width = large.optInt("width", 0);
                    int height = large.optInt("height", 0);
                    String url = large.optString("url", "");
                    if (width <= height || width < 1000 || url.length() == 0) {
                        continue;
                    }
                    String created = photo.optString("create_time", "");
                    String time = created + "#" + paddedId(photo.optString("id", ""));
                    if (sixteenByNine(width, height)) {
                        if (wide.length() == 0 || time.compareTo(wideTime) > 0) {
                            wide = url;
                            wideTime = time;
                        }
                    } else if (landscape.length() == 0 || time.compareTo(landscapeTime) > 0) {
                        landscape = url;
                        landscapeTime = time;
                    }
                }
                return Math.max(photos.length(), json.optInt("total", photos.length()));
            } catch (Exception error) {
                Notice.warn(Notice.ART, "douban backdrop " + error.getClass().getSimpleName());
                return -1;
            }
        }

        String best() {
            return wide.length() > 0 ? wide : landscape;
        }

        private static String paddedId(String id) {
            StringBuilder padded = new StringBuilder();
            for (int i = id.length(); i < 20; i++) {
                padded.append('0');
            }
            return padded.append(id).toString();
        }
    }

    static String quotedAfter(String html, String token) {
        int start = html.indexOf(token);
        if (start < 0) {
            return "";
        }
        start += token.length();
        int end = html.indexOf('"', start);
        if (end <= start) {
            return "";
        }
        return html.substring(start, end);
    }

    /** 豆瓣封面换成大图。认不出照片编号时保留原地址。 */
    static String largePoster(String cover) {
        if (cover == null || cover.length() == 0) {
            return "";
        }
        Matcher matcher = POSTER_ID.matcher(cover);
        if (!matcher.find()) {
            return cover;
        }
        return "https://img3.doubanio.com/view/photo/l/public/p" + matcher.group(1) + ".jpg";
    }

    private static String bid() {
        String alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        StringBuilder text = new StringBuilder();
        java.util.Random random = new java.util.Random();
        for (int i = 0; i < 11; i++) {
            text.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return text.toString();
    }

    private static String errorText(HttpURLConnection connection) {
        InputStream err = connection.getErrorStream();
        if (err == null) {
            return "";
        }
        try {
            byte[] buffer = new byte[60];
            int read = err.read(buffer);
            if (read <= 0) {
                return "";
            }
            return new String(buffer, 0, read, "UTF-8").replace('\n', ' ').trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    static String doubanBody(String address) {
        return request(address, "api-client/1 com.douban.frodo/7.0", "https://m.douban.com/", false, 262144);
    }

    /** 豆瓣推荐接口只认这套小程序头，用应用头会直接 400。 */
    static String recommendBody(String address) {
        return request(address,
                "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/53.0.2785.143 Safari/537.36 MicroMessenger/7.0.9.501 "
                        + "NetType/WIFI MiniProgramEnv/Windows WindowsWechat",
                "https://servicewechat.com/wx2f9b06c1de1ccfca/84/page-frame.html",
                false, 262144);
    }

    static String request(String address, String agent, String referer, boolean ajax, int maxBytes) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", agent);
            if (referer != null) {
                connection.setRequestProperty("Referer", referer);
            }
            if (ajax) {
                connection.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            }
            connection.setRequestProperty("Cookie", "bid=" + BID);
            int code = connection.getResponseCode();
            if (code != 200) {
                Notice.warn(Notice.ART, "douban " + code + " " + errorText(connection));
                return "";
            }
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1 && total < maxBytes) {
                output.write(buffer, 0, read);
                total += read;
            }
            input.close();
            return output.toString("UTF-8");
        } catch (Exception error) {
            Notice.warn(Notice.ART, "douban detail " + error.getClass().getSimpleName());
            return "";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    // ---- 文案 ----

    static String joinNames(JSONArray array) {
        if (array == null) {
            return "";
        }
        StringBuilder names = new StringBuilder();
        int limit = Math.min(array.length(), 12);
        for (int i = 0; i < limit; i++) {
            JSONObject object = array.optJSONObject(i);
            String name = object == null ? array.optString(i, "") : object.optString("name", "");
            if (name.length() == 0) {
                continue;
            }
            if (names.length() > 0) {
                names.append("、");
            }
            names.append(name);
        }
        return names.toString();
    }

    static String joinText(JSONArray array) {
        if (array == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            String item = array.optString(i, "");
            if (item.length() == 0) {
                continue;
            }
            if (text.length() > 0) {
                text.append("、");
            }
            text.append(item);
        }
        return text.toString();
    }
}
