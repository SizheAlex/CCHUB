package com.nextv.launcher;

import org.json.JSONObject;

import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 搜索结果的去重、排序、归类：纯字符串逻辑，不依赖 TVBox 也不依赖 Android，可直接跑 JUnit。
 * 由内核（SourceBridge / LineCollector）和 DoubanArt 调用。
 */
final class FilmMatcher {
    private static final Pattern NUMBER = Pattern.compile("(\\d+(?:\\.\\d+)?)");
    private static final Pattern TOTAL_EPISODES = Pattern.compile("^共?(\\d+)集全?$");
    private static final Pattern UPDATING_EPISODES = Pattern.compile("^更新至(\\d+)集$");
    private static final Pattern YEAR = Pattern.compile("(19|20)\\d{2}");
    /** 第N季/部、season N、S3、分隔开的罗马数字、单独的罗马数字。组 1–5 分别是这几类的季数。 */
    private static final Pattern SEASON_WORD = Pattern.compile(
            "(?:第\\s*(\\d{1,2}|[一二三四五六七八九十]{1,3})\\s*[季部]"
                    + "|season\\s*(\\d{1,2})"
                    + "|(?<![a-z])s\\s*(\\d{1,2})"
                    + "|(?:^|[\\s·・,，.。:：\\-—_])(xii|xi|viii|vii|iii|ii|iv|vi|ix)"
                    + "|([ⅡⅢⅣⅤⅥⅦⅧⅨⅩⅠ]))\\s*$");
    private static final Pattern TRAILING_NUMBER = Pattern.compile("(\\d{1,2})\\s*$");
    private static final Pattern SQUARE = Pattern.compile("【[^】]*】");
    private static final Pattern BRACKET = Pattern.compile("\\[[^\\]]*]");
    private static final Pattern PAREN_CN = Pattern.compile("（[^）]*）");
    private static final Pattern PAREN = Pattern.compile("\\([^)]*\\)");
    private static final Pattern QUALITY = Pattern.compile("(?i)(4k|1080p|720p|hd|蓝光|国语|粤语|中字|完结)");
    private static final Pattern UPDATED = Pattern.compile("更新至\\d+集");
    private static final Pattern GAPS = Pattern.compile("[\\s·・,，.。:：\\-—_]");

    private FilmMatcher() {
    }

    // ---- 分类匹配 ----

    static int score(String sortName, String sortId, String[] tokens) {
        int best = 0;
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            if (token.length() == 0) {
                continue;
            }
            if (token.equals(sortName) || token.equals(sortId)) {
                return 100;
            }
            if (token.length() >= 2 && sortName.contains(token)) {
                best = Math.max(best, 50 + token.length());
            }
        }
        return best;
    }

    static String[] tokens(String category) {
        if ("豆瓣热播剧".equals(category) || "电视剧".equals(category)) {
            return new String[]{"电视剧", "连续剧", "剧集", "热播剧", "电视", "tv_hot"};
        }
        if ("豆瓣热播电影".equals(category) || "电影".equals(category)) {
            return new String[]{"电影", "热门电影", "hot_gaia"};
        }
        if ("动漫".equals(category)) {
            return new String[]{"动漫", "动画", "番剧"};
        }
        if ("豆瓣热播综艺".equals(category) || "综艺".equals(category)) {
            return new String[]{"综艺", "show_hot"};
        }
        if ("体育".equals(category)) {
            return new String[]{"体育", "赛事"};
        }
        if ("少儿".equals(category)) {
            return new String[]{"少儿", "儿童", "亲子"};
        }
        if ("纪录片".equals(category)) {
            return new String[]{"纪录片", "纪录", "记录"};
        }
        return new String[]{category};
    }

    static String filmBucket(JSONObject item) {
        String blob = item.optString("type_name") + item.optString("vod_remarks") + item.optString("vod_name");
        if (blob.contains("动漫") || blob.contains("动画") || blob.contains("番")) {
            return "动漫";
        }
        if (blob.contains("剧")) {
            return "电视剧";
        }
        return "其他";
    }

    // ---- 站点排序 ----

    /**
     * 0 runs first: instant-play and scrape sites, which are the direct links.
     * 2 runs last: 4K and netdisk search sites, which come back as Quark or Baidu.
     */
    static int siteRank(String name, String key, String api) {
        String text = (name == null ? "" : name) + " "
                + (key == null ? "" : key) + " "
                + (api == null ? "" : api);
        if (text.contains("秒播") || text.contains("采集")) {
            return 0;
        }
        String lower = text.toLowerCase();
        if (text.contains("盘") || text.contains("分享")
                || containsAny(lower, "夸克", "夸父", "quark", "百度", "baidu", "网盘", "4k")) {
            return 2;
        }
        return 1;
    }

    static boolean skipSite(String name) {
        if (name == null) {
            return false;
        }
        return name.contains("直播") || name.contains("听书") || name.contains("音乐")
                || name.contains("电台") || name.contains("儿歌") || name.contains("体育");
    }

    // ---- 同片判定 ----

    /**
     * 同一部：清洗后的片名相同，季相同，并且年份没有对冲。
     * 没有分季标记和「第一季 / 第一部」都是第 1 季；第二季及以后各自独立。
     * 年份只在两边都写了而且不同的时候才拆开。
     */
    static boolean sameFilm(String title, String candidate, String year, String candidateYear) {
        Work wanted = work(title);
        Work found = work(candidate);
        if (wanted.name.length() < 2 || found.name.length() < 2 || !wanted.name.equals(found.name)) {
            return false;
        }
        if (wanted.season != found.season) {
            return false;
        }
        String left = workYear(title, year);
        String right = workYear(candidate, candidateYear);
        return left.length() == 0 || right.length() == 0 || left.equals(right);
    }

    /**
     * 搜索结果要不要收成一张封面：清洗后的片名和季相同。
     * 两边都是干净片名而且年份不同，那是两部片子，封面都留着。
     * 一边只是带画质、更新、码率的站点标题，会和干净封面找到同一批源，收成一张。
     */
    static boolean sameWatch(String title, String year, String candidate, String candidateYear) {
        Work wanted = work(title);
        Work found = work(candidate);
        if (wanted.name.length() < 2 || found.name.length() < 2 || !wanted.name.equals(found.name)) {
            return false;
        }
        if (wanted.season != found.season) {
            return false;
        }
        String left = workYear(title, year);
        String right = workYear(candidate, candidateYear);
        if (left.length() == 0 || right.length() == 0 || left.equals(right)) {
            return true;
        }
        return catalogTitle(title) || catalogTitle(candidate);
    }

    /**
     * 搜索结果收成一张封面：清洗后的片名、季、年份都相同。
     * 年份都空也算同一年。缺一边的年份，或年份不同，两张都留。
     */
    static boolean sameEdition(String title, String year, String candidate, String candidateYear) {
        Work wanted = work(title);
        Work found = work(candidate);
        if (wanted.name.length() < 2 || found.name.length() < 2 || !wanted.name.equals(found.name)) {
            return false;
        }
        if (wanted.season != found.season) {
            return false;
        }
        return workYear(title, year).equals(workYear(candidate, candidateYear));
    }

    /**
     * 网络源搜索要不要收成一张海报。
     * 豆瓣编号都有而且相同，直接收；编号都有但不一样，拆开。
     * 否则清洗后的片名、季、年份都要相同，年份两边都得写出来。
     * 两边都标了类型、一个是电影一个是剧集，拆开。一边没标类型，不因此拆开。
     */
    static boolean samePoster(String title, String year, String kind, String doubanId,
                              String otherTitle, String otherYear, String otherKind, String otherDoubanId) {
        String leftId = doubanId == null ? "" : doubanId.trim();
        String rightId = otherDoubanId == null ? "" : otherDoubanId.trim();
        if (leftId.length() > 0 && rightId.length() > 0) {
            return leftId.equals(rightId);
        }
        Work wanted = work(title);
        Work found = work(otherTitle);
        if (wanted.name.length() < 2 || found.name.length() < 2 || !wanted.name.equals(found.name)) {
            return false;
        }
        if (wanted.season != found.season) {
            return false;
        }
        String leftYear = workYear(title, year);
        String rightYear = workYear(otherTitle, otherYear);
        if (leftYear.length() == 0 || rightYear.length() == 0 || !leftYear.equals(rightYear)) {
            return false;
        }
        return !kindSplits(kind, otherKind);
    }

    /** 搜索卡片上的豆瓣编号。只有 msearch:数字 才算，站点自己的 vod_id 不算。 */
    static String doubanOf(String cardId) {
        if (cardId == null || !cardId.startsWith("msearch:")) {
            return "";
        }
        String id = cardId.substring("msearch:".length()).trim();
        return id.matches("\\d+") && !"0".equals(id) ? id : "";
    }

    /** 站点分类里写明的电影或剧集。没写、或者写的是综艺动漫，返回空，不参与拆分。 */
    static String searchKind(String typeName) {
        if (typeName == null) {
            return "";
        }
        String text = typeName.trim();
        if (text.length() == 0) {
            return "";
        }
        boolean movie = text.contains("电影");
        boolean series = text.contains("电视剧") || text.contains("连续剧") || text.contains("剧集")
                || "剧".equals(text);
        if (movie && !series) {
            return "movie";
        }
        if (series && !movie) {
            return "series";
        }
        return "";
    }

    private static boolean kindSplits(String kind, String other) {
        String left = kind == null ? "" : kind;
        String right = other == null ? "" : other;
        return ("movie".equals(left) && "series".equals(right))
                || ("series".equals(left) && "movie".equals(right));
    }

    /** 网盘搜索只认片名和季。分享标题上的年份经常和正片对不上，不能因此把链接丢掉。 */
    static boolean sameShow(String title, String candidate) {
        Work wanted = work(title);
        Work found = work(candidate);
        return wanted.name.length() >= 2 && wanted.name.equals(found.name) && wanted.season == found.season;
    }

    /** 站点拼出来的标题。这种封面和正片封面打开的是同一批源。 */
    static boolean catalogTitle(String title) {
        if (title == null || title.length() == 0) {
            return false;
        }
        return SQUARE.matcher(title).find()
                || BRACKET.matcher(title).find()
                || QUALITY.matcher(title).find()
                || UPDATED.matcher(title).find()
                || title.contains("高码")
                || title.contains("码率")
                || title.contains("字幕")
                || title.contains("广告");
    }

    /**
     * 搜索排序。0 是关键词本身，1 是同一作品的其他季，2 以关键词开头，3 包含关键词，4 其余。
     */
    static int searchRank(String query, String title) {
        Work wanted = work(query);
        Work found = work(title);
        if (wanted.name.length() >= 2 && wanted.name.equals(found.name)) {
            return wanted.season == found.season ? 0 : 1;
        }
        String needle = compact(bare(query));
        String name = compact(bare(title));
        if (needle.length() >= 2 && name.startsWith(needle)) {
            return 2;
        }
        if (needle.length() >= 2 && name.contains(needle)) {
            return 3;
        }
        return 4;
    }

    /** 片名和搜索词最长的一段连续重合，用来区分没有整词命中的结果。 */
    static int matchSpan(String query, String title) {
        return overlap(compact(bare(query)), compact(bare(title)));
    }

    private static int overlap(String needle, String name) {
        int best = 0;
        int limit = needle.length();
        int nameLength = name.length();
        for (int i = 0; i < limit; i++) {
            for (int j = 0; j < nameLength; j++) {
                if (needle.charAt(i) != name.charAt(j)) {
                    continue;
                }
                int span = 1;
                while (i + span < limit && j + span < nameLength
                        && needle.charAt(i + span) == name.charAt(j + span)) {
                    span++;
                }
                if (span > best) {
                    best = span;
                }
                if (best == limit) {
                    return best;
                }
            }
        }
        return best;
    }

    /** 越小越接近搜索词。排序和源结果取舍都用这一次算好的分数。 */
    static int searchScore(String query, String title) {
        int rank = searchRank(query, title);
        int span = matchSpan(query, title);
        int season = rank <= 1 ? seasonOf(title) : 0;
        int length = title == null ? 0 : title.length();
        int queryLength = query == null ? 0 : query.length();
        return rank * 1000000 - span * 1000 + season * 20 + Math.abs(length - queryLength);
    }

    static int seasonOf(String title) {
        return work(title).season;
    }

    /** 同一部作品的不同季。没有季标记和「第一季」都算第 1 季。 */
    static boolean sameSeries(String left, String right) {
        Work one = work(left);
        Work other = work(right);
        return one.name.length() >= 2 && one.name.equals(other.name);
    }

    static String coreName(String name) {
        return compact(bare(name));
    }

    /** 卡片上的年份优先；没有时用标题里写出的年份。 */
    static String workYear(String title, String year) {
        String explicit = yearOf(year);
        if (explicit.length() > 0) {
            return explicit;
        }
        return yearOf(title);
    }

    private static Work work(String name) {
        String value = bare(name).toLowerCase();
        Cut cut = cutSeason(value);
        String kept = compact(cut.rest);
        if (kept.length() < 2) {
            return new Work(compact(value), 1);
        }
        return new Work(kept, cut.season);
    }

    private static String bare(String name) {
        if (name == null) {
            return "";
        }
        String value = name;
        value = SQUARE.matcher(value).replaceAll("");
        value = BRACKET.matcher(value).replaceAll("");
        value = PAREN_CN.matcher(value).replaceAll("");
        value = PAREN.matcher(value).replaceAll("");
        value = QUALITY.matcher(value).replaceAll("");
        value = UPDATED.matcher(value).replaceAll("");
        value = YEAR.matcher(value).replaceAll("");
        return value;
    }

    private static String compact(String value) {
        if (value == null || value.length() == 0) {
            return "";
        }
        return GAPS.matcher(value).replaceAll("").toLowerCase();
    }

    private static Cut cutSeason(String value) {
        Matcher word = SEASON_WORD.matcher(value);
        if (word.find()) {
            int season = seasonNumber(word);
            if (season > 0) {
                return new Cut(value.substring(0, word.start()), season);
            }
        }
        Matcher digit = TRAILING_NUMBER.matcher(value);
        if (digit.find() && digit.start() > 0 && !isAsciiDigit(value.charAt(digit.start() - 1))) {
            int season = Integer.parseInt(digit.group(1));
            if (season > 0) {
                return new Cut(value.substring(0, digit.start()), season);
            }
        }
        return new Cut(value, 1);
    }

    private static int seasonNumber(Matcher word) {
        if (word.group(1) != null) {
            String text = word.group(1);
            if (text.charAt(0) >= '0' && text.charAt(0) <= '9') {
                return Integer.parseInt(text);
            }
            return chineseNumber(text);
        }
        if (word.group(2) != null) {
            return Integer.parseInt(word.group(2));
        }
        if (word.group(3) != null) {
            return Integer.parseInt(word.group(3));
        }
        if (word.group(4) != null) {
            return romanNumber(word.group(4));
        }
        return romanNumber(word.group(5));
    }

    private static int chineseNumber(String text) {
        int ten = text.indexOf('十');
        if (ten < 0) {
            return text.length() == 1 ? cdigit(text.charAt(0)) : 0;
        }
        if (ten > 1) {
            return 0;
        }
        int high = ten == 0 ? 1 : cdigit(text.charAt(0));
        if (high <= 0) {
            return 0;
        }
        if (ten == text.length() - 1) {
            return high * 10;
        }
        if (ten != text.length() - 2) {
            return 0;
        }
        int low = cdigit(text.charAt(ten + 1));
        return low <= 0 ? 0 : high * 10 + low;
    }

    private static int cdigit(char c) {
        String digits = "一二三四五六七八九";
        int index = digits.indexOf(c);
        return index < 0 ? 0 : index + 1;
    }

    private static int romanNumber(String text) {
        if (text == null) {
            return 0;
        }
        if ("ii".equals(text) || "Ⅱ".equals(text)) {
            return 2;
        }
        if ("iii".equals(text) || "Ⅲ".equals(text)) {
            return 3;
        }
        if ("iv".equals(text) || "Ⅳ".equals(text)) {
            return 4;
        }
        if ("v".equals(text) || "Ⅴ".equals(text)) {
            return 5;
        }
        if ("vi".equals(text) || "Ⅵ".equals(text)) {
            return 6;
        }
        if ("vii".equals(text) || "Ⅶ".equals(text)) {
            return 7;
        }
        if ("viii".equals(text) || "Ⅷ".equals(text)) {
            return 8;
        }
        if ("ix".equals(text) || "Ⅸ".equals(text)) {
            return 9;
        }
        if ("x".equals(text) || "Ⅹ".equals(text)) {
            return 10;
        }
        if ("xi".equals(text)) {
            return 11;
        }
        if ("xii".equals(text)) {
            return 12;
        }
        if ("Ⅰ".equals(text)) {
            return 1;
        }
        return 0;
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static final class Work {
        final String name;
        final int season;

        Work(String name, int season) {
            this.name = name;
            this.season = season;
        }
    }

    private static final class Cut {
        final String rest;
        final int season;

        Cut(String rest, int season) {
            this.rest = rest;
            this.season = season;
        }
    }

    static String yearOf(String value) {
        if (value == null || value.length() == 0) {
            return "";
        }
        Matcher matcher = YEAR.matcher(value);
        return matcher.find() ? matcher.group() : "";
    }

    // ---- 线路分组 ----

    /** 旗标末尾的分集号摘掉，留下源名。「4K 原画 01」和「4K 原画 02」是同一条源。 */
    static String sourceFlag(String flag) {
        return splitFlag(flag).name;
    }

    /** 旗标末尾的分集序号。没有分集号时是 -1。 */
    static int flagEpisode(String flag) {
        return splitFlag(flag).episode;
    }

    private static FlagSplit splitFlag(String raw) {
        String flag = raw == null ? "" : raw.trim();
        if (flag.length() == 0) {
            return new FlagSplit("", -1);
        }
        Matcher numbered = FLAG_NUMBER.matcher(flag);
        if (numbered.matches()) {
            return new FlagSplit("", Integer.parseInt(numbered.group(1)));
        }
        Matcher chapter = FLAG_CHAPTER.matcher(flag);
        if (chapter.matches()) {
            return new FlagSplit("", Integer.parseInt(chapter.group(1)));
        }
        Matcher bareChapter = FLAG_BARE_CHAPTER.matcher(flag);
        if (bareChapter.matches()) {
            return new FlagSplit("", Integer.parseInt(bareChapter.group(1)));
        }
        Matcher ep = FLAG_EP.matcher(flag);
        if (ep.matches()) {
            return new FlagSplit("", Integer.parseInt(ep.group(1)));
        }
        Matcher tail = FLAG_TAIL.matcher(flag);
        if (tail.matches()) {
            String name = tail.group(1).trim();
            if (name.length() > 0) {
                return new FlagSplit(name, Integer.parseInt(tail.group(2)));
            }
        }
        return new FlagSplit(flag, -1);
    }

    private static final class FlagSplit {
        final String name;
        final int episode;

        FlagSplit(String name, int episode) {
            this.name = name;
            this.episode = episode;
        }
    }

    private static final Pattern FLAG_NUMBER = Pattern.compile("^(\\d{1,4})$");
    private static final Pattern FLAG_CHAPTER = Pattern.compile("^第\\s*(\\d{1,4})\\s*[集话期]$");
    private static final Pattern FLAG_BARE_CHAPTER = Pattern.compile("^(\\d{1,4})\\s*[集话期]$");
    private static final Pattern FLAG_EP = Pattern.compile("(?i)^e(?:p)?[\\s\\-_.]*(\\d{1,4})$");
    private static final Pattern FLAG_TAIL = Pattern.compile("(?i)^(.*?)(?:[\\s\\-_.·]+)(?:第\\s*)?(\\d{1,4})\\s*(?:集|话|期)?$");

    static int groupOf(String flag, String name, String url) {
        String label = flag == null ? "" : flag.toLowerCase();
        String title = name == null ? "" : name.toLowerCase();
        String link = url == null ? "" : url.toLowerCase();
        if (ucDisk(label) || ucDisk(title) || ucLink(link)) {
            return -1;
        }
        String both = label + " " + link;
        if (label.contains("夸克") || label.contains("夸父") || label.contains("quark")
                || both.contains("pan.quark") || both.contains("quark.cn")) {
            return LineGroup.QUARK;
        }
        if (label.contains("百度") || label.contains("baidu") || link.contains("pan.baidu") || link.contains("baidu.com")) {
            return LineGroup.BAIDU;
        }
        if (xunlei(label, link)) {
            return LineGroup.XUNLEI;
        }
        if (otherDisk(label, link)) {
            return -1;
        }
        return LineGroup.DIRECT;
    }

    /** UC 网盘不进夸父，也不进直连。只认独立的 UC 标记，避免误伤普通英文单词。 */
    static boolean ucDisk(String value) {
        if (value == null || value.length() == 0) {
            return false;
        }
        if (value.contains("uc网盘") || value.contains("uc云盘") || value.contains("uc云")) {
            return true;
        }
        for (int i = 0; i + 1 < value.length(); i++) {
            if (value.charAt(i) != 'u' || value.charAt(i + 1) != 'c') {
                continue;
            }
            boolean left = i == 0 || !isAsciiLetterOrDigit(value.charAt(i - 1));
            boolean right = i + 2 >= value.length() || !isAsciiLetterOrDigit(value.charAt(i + 2));
            if (left && right) {
                return true;
            }
        }
        return false;
    }

    static boolean ucLink(String link) {
        if (link == null || !(link.startsWith("http://") || link.startsWith("https://"))) {
            return false;
        }
        return link.contains("://drive.uc.cn") || link.contains("://pan.uc.cn")
                || link.contains(".uc.cn/") || link.contains("://uc.cn/");
    }

    static boolean isAsciiLetterOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    static boolean isDanmaku(String label, String link) {
        String name = plain(label).toLowerCase();
        String url = plain(link).toLowerCase();
        return name.contains("弹幕") || name.contains("彈幕") || url.contains("弹幕") || url.contains("彈幕")
                || name.contains("danmu") || name.contains("danmaku")
                || url.contains("danmu") || url.contains("danmaku") || url.contains("bullet");
    }

    static boolean xunlei(String label, String link) {
        if (containsAny(label, "迅雷", "xunlei", "thunder")) {
            return true;
        }
        return containsAny(link, "xunlei.com", "thunder://", "pan.xunlei");
    }

    static boolean otherDisk(String label, String link) {
        if (containsAny(label, "115", "阿里", "aliyun", "alipan",
                "天翼", "123", "移动", "pikpak", "磁力")) {
            return true;
        }
        return containsAny(link, "115.com", "anxia.com", "aliyundrive", "alipan.com", "aliyuncs.com",
                "cloud189.cn", "189.cn", "123pan.com", "123684.com",
                "caiyun.139.com", "yun.139.com", "pikpak", "magnet:", "ed2k://");
    }

    static boolean containsAny(String value, String... tokens) {
        if (value == null || value.length() == 0) {
            return false;
        }
        for (int i = 0; i < tokens.length; i++) {
            if (value.contains(tokens[i])) {
                return true;
            }
        }
        return false;
    }

    static String addressKey(String url) {
        String value = url == null ? "" : url.trim();
        try {
            value = URLDecoder.decode(value, "UTF-8");
        } catch (Throwable ignored) {
        }
        int hash = value.indexOf('#');
        if (hash >= 0) {
            value = value.substring(0, hash);
        }
        int query = value.indexOf('?');
        if (query >= 0) {
            String head = value.substring(0, query).toLowerCase();
            if (head.contains("quark") || head.contains("baidu") || head.contains("/s/")) {
                value = value.substring(0, query);
            }
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    // ---- 文案整理（spider 结果与豆瓣资料共用）----

    static String formatScore(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (text.contains("集")) {
            return "";
        }
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) {
            return "";
        }
        if (!(text.contains("评分") || text.endsWith("分") || text.matches("\\d+(?:\\.\\d+)?"))) {
            return "";
        }
        try {
            double value = Double.parseDouble(matcher.group(1));
            if (value <= 0 || value > 10) {
                return "";
            }
        } catch (NumberFormatException ignored) {
            return "";
        }
        return matcher.group(1) + " 分";
    }

    static String episodeLabel(String note) {
        if (note == null || note.length() == 0 || !note.contains("集")) {
            return "";
        }
        Matcher count = TOTAL_EPISODES.matcher(note);
        if (count.matches()) {
            return count.group(1) + " 集";
        }
        Matcher updating = UPDATING_EPISODES.matcher(note);
        if (updating.matches()) {
            return "更新至 " + updating.group(1) + " 集";
        }
        return note;
    }

    static String plain(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\u200b", "")
                .replace("\u200c", "")
                .replace("\u200d", "")
                .replace("\ufeff", "")
                .replace("\u2060", "")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
