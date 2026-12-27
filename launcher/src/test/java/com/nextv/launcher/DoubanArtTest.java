package com.nextv.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** 只测不发网络请求的纯函数；formatScore / episodeLabel / plain 实际落在 FilmMatcher，一并在这里覆盖。 */
public class DoubanArtTest {

    // ---- Newest ----

    private static String photo(int width, int height, String url, String created, String id) {
        return "{\"id\":\"" + id + "\",\"create_time\":\"" + created + "\",\"image\":{\"large\":{\"width\":"
                + width + ",\"height\":" + height + ",\"url\":\"" + url + "\"}}}";
    }

    private static String page(int total, String... photos) {
        StringBuilder body = new StringBuilder("{\"total\":" + total + ",\"photos\":[");
        for (int i = 0; i < photos.length; i++) {
            body.append(i > 0 ? "," : "").append(photos[i]);
        }
        return body.append("]}").toString();
    }

    @Test
    public void newest_picksLatestSixteenByNineAcrossPages() {
        DoubanArt.Newest pick = new DoubanArt.Newest();
        assertEquals(4, pick.offer(page(4,
                photo(1600, 900, "older", "2015-01-01 10:00:00", "300"),
                photo(1600, 1066, "newer-3x2", "2024-01-01 10:00:00", "100"))));
        pick.offer(page(4,
                photo(1600, 899, "newest", "2020-06-01 08:00:00", "200"),
                photo(900, 1600, "portrait", "2025-01-01 10:00:00", "50")));
        assertEquals("newest", pick.best());
    }

    @Test
    public void newest_sameTimeFallsBackToLargerId() {
        DoubanArt.Newest pick = new DoubanArt.Newest();
        pick.offer(page(2,
                photo(1600, 900, "later-id", "2018-07-01 13:48:40", "2526679795"),
                photo(1600, 900, "first-id", "2018-07-01 13:48:40", "999")));
        assertEquals("later-id", pick.best());
    }

    @Test
    public void newest_withoutSixteenByNineUsesLatestLandscape() {
        DoubanArt.Newest pick = new DoubanArt.Newest();
        pick.offer(page(3,
                photo(1600, 1066, "late", "2019-01-01 00:00:00", "2"),
                photo(1200, 747, "early", "2011-01-01 00:00:00", "1"),
                photo(800, 450, "small", "2025-01-01 00:00:00", "0")));
        assertEquals("late", pick.best());
    }

    @Test
    public void newest_brokenPageReportsMinusOne() {
        DoubanArt.Newest pick = new DoubanArt.Newest();
        assertEquals(-1, pick.offer("{}"));
        assertEquals(-1, pick.offer("not json"));
        assertEquals(-1, pick.offer(""));
        assertEquals("", pick.best());
    }

    @Test
    public void sixteenByNine_toleratesHalfPercent() {
        assertTrue(DoubanArt.sixteenByNine(1600, 900));
        assertTrue(DoubanArt.sixteenByNine(1920, 1078));
        assertFalse(DoubanArt.sixteenByNine(1600, 1066));
        assertFalse(DoubanArt.sixteenByNine(1920, 800));
        assertFalse(DoubanArt.sixteenByNine(960, 540));
    }

    // ---- quotedAfter ----

    @Test
    public void quotedAfter_extractsUntilQuote() {
        assertEquals("12345", DoubanArt.quotedAfter("<div data-id=\"12345\" class=\"x\">", "data-id=\""));
    }

    @Test
    public void quotedAfter_missingTokenOrEmptyValue() {
        assertEquals("", DoubanArt.quotedAfter("<div>", "data-id=\""));
        assertEquals("", DoubanArt.quotedAfter("data-id=\"\"", "data-id=\""));
        assertEquals("", DoubanArt.quotedAfter("data-id=\"unterminated", "data-id=\""));
    }

    // ---- compact ----

    @Test
    public void compact_removesHalfAndFullWidthSpaces() {
        assertEquals("流浪地球2", DoubanArt.compact(" 流浪 地球　2 "));
        assertEquals("", DoubanArt.compact(null));
        assertEquals("ab", DoubanArt.compact("a　 b"));
    }

    // ---- matchSubject ----

    private static JSONArray suggest(String... rows) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(rows[i]);
        }
        return new JSONArray(json.append(']').toString());
    }

    private static String row(String type, String id, String title, String year) {
        return "{\"type\":\"" + type + "\",\"id\":\"" + id + "\",\"title\":\"" + title + "\",\"year\":\"" + year + "\"}";
    }

    @Test
    public void matchSubject_prefersTitleAndYear() throws Exception {
        JSONArray items = suggest(row("movie", "1", "花木兰", "1998"), row("movie", "2", "花木兰", "2020"));
        assertEquals("2", DoubanArt.matchSubject(items, "花木兰", "2020"));
    }

    @Test
    public void matchSubject_fallsBackToSameNameThenFirst() throws Exception {
        JSONArray items = suggest(row("tv", "7", "别的片", "2020"), row("movie", "8", "花 木兰", "1998"));
        assertEquals("8", DoubanArt.matchSubject(items, "花木兰", "2021"));
        assertEquals("7", DoubanArt.matchSubject(items, "没有的片", ""));
    }

    @Test
    public void matchSubject_skipsNonFilmAndBadIds() throws Exception {
        JSONArray items = suggest(row("celebrity", "9", "花木兰", "2020"), row("movie", "abc", "花木兰", "2020"),
                "null", row("movie", "10", "花木兰", "2020"));
        assertEquals("10", DoubanArt.matchSubject(items, "花木兰", "2020"));
        assertEquals("", DoubanArt.matchSubject(new JSONArray(), "花木兰", "2020"));
    }

    // ---- joinNames / joinText ----

    @Test
    public void joinNames_limitsToTwelveAndSkipsBlank() throws Exception {
        StringBuilder json = new StringBuilder("[{\"name\":\"\"},{\"x\":1}");
        for (int i = 1; i <= 14; i++) {
            json.append(",{\"name\":\"n").append(i).append("\"}");
        }
        String joined = DoubanArt.joinNames(new JSONArray(json.append(']').toString()));
        assertEquals("n1、n2、n3、n4、n5、n6、n7、n8、n9、n10", joined);
        assertEquals("", DoubanArt.joinNames(null));
    }

    @Test
    public void joinText_joinsStrings() throws Exception {
        assertEquals("中国大陆、美国", DoubanArt.joinText(new JSONArray("[\"中国大陆\",\"\",\"美国\"]")));
        assertEquals("", DoubanArt.joinText(null));
    }

    // ---- 文案（FilmMatcher）----

    @Test
    public void formatScore_acceptsScoreLikeText() {
        assertEquals("8.5 分", FilmMatcher.formatScore("8.5"));
        assertEquals("7 分", FilmMatcher.formatScore("豆瓣评分7"));
        assertEquals("9.2 分", FilmMatcher.formatScore(" 9.2分 "));
    }

    @Test
    public void formatScore_rejectsEpisodesRangeAndNoise() {
        assertEquals("", FilmMatcher.formatScore("更新至12集"));
        assertEquals("", FilmMatcher.formatScore("0"));
        assertEquals("", FilmMatcher.formatScore("12.5"));
        assertEquals("", FilmMatcher.formatScore("第8期"));
        assertEquals("", FilmMatcher.formatScore(null));
    }

    @Test
    public void episodeLabel_normalises() {
        assertEquals("24 集", FilmMatcher.episodeLabel("共24集全"));
        assertEquals("12 集", FilmMatcher.episodeLabel("12集"));
        assertEquals("更新至 5 集", FilmMatcher.episodeLabel("更新至5集"));
        assertEquals("全集", FilmMatcher.episodeLabel("全集"));
        assertEquals("", FilmMatcher.episodeLabel("HD"));
        assertEquals("", FilmMatcher.episodeLabel(null));
    }

    @Test
    public void largePoster_dropsThe120PixelCrop() {
        String cover = "https://qnmob3-sign.doubanio.com/view/photo/large/public/p2886376181.jpg"
                + "?sa_cv=abc&imageView2/0/q/80/w/9999/h/120/format/jpg";
        assertEquals("https://img3.doubanio.com/view/photo/l/public/p2886376181.jpg",
                DoubanArt.largePoster(cover));
        assertEquals("https://img.example/p.jpg", DoubanArt.largePoster("https://img.example/p.jpg"));
        assertEquals("", DoubanArt.largePoster(null));
    }

    @Test
    public void plain_stripsHtmlAndInvisibleChars() {
        assertEquals("张三 & 李四", FilmMatcher.plain("<p>张三\u200b &amp;&nbsp;李四</p>"));
        assertEquals("a < b > c", FilmMatcher.plain("a &lt; b\n\n&gt;   c\ufeff"));
        assertEquals("", FilmMatcher.plain(null));
    }

    @Test
    public void kindOf_splitsMovieSeriesAndVariety() throws Exception {
        assertEquals(FilmCatalog.MOVIE, DoubanArt.kindOf(new JSONObject(
                "{\"subtype\":\"movie\",\"episodes_count\":0}")));
        assertEquals(FilmCatalog.SERIES, DoubanArt.kindOf(new JSONObject(
                "{\"subtype\":\"tv\",\"is_tv\":true,\"genres\":[\"剧情\"]}")));
        assertEquals(FilmCatalog.VARIETY, DoubanArt.kindOf(new JSONObject(
                "{\"subtype\":\"tv\",\"genres\":[\"脱口秀\",\"喜剧\"]}")));
        assertEquals(-1, DoubanArt.kindOf(null));
    }

    @Test
    public void parseRecommendations_keepsLimitAndDropsBadRows() {
        String body = "["
                + "{\"id\":\"11\",\"title\":\"甲\",\"year\":\"2020\"},"
                + "{\"id\":\"x\",\"title\":\"坏\"},"
                + "{\"id\":\"22\",\"title\":\"乙\",\"card_subtitle\":\"2021 / 剧情\"}"
                + "]";
        LauncherContent.Card[] cards = DoubanArt.parseRecommendations(body, 1);
        assertEquals(1, cards.length);
        assertEquals("甲", cards[0].title);
        assertEquals("msearch:11", cards[0].id);
        LauncherContent.Card[] two = DoubanArt.parseRecommendations(body, 10);
        assertEquals(2, two.length);
        assertEquals("乙", two[1].title);
        assertEquals("2021", two[1].year);
        assertEquals(0, DoubanArt.parseRecommendations("{}", 10).length);
    }

    @Test
    public void parseRelatedHtml_readsMobileSubjectRecList() {
        String html = "<section class=\"subject-rec\"><h2>喜欢这部电影的人也喜欢</h2><div class=\"bd\"><ul>"
                + "<li><a href=\"/movie/subject/1292064?from=rec\">"
                + "<img data-src=\"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p479682972.jpg\""
                + " alt=\"楚门的世界\"><h3>楚门的世界</h3></a></li>"
                + "<li><a href=\"/movie/subject/1292365?from=rec\">"
                + "<img data-src=\"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p2597919477.jpg\""
                + " alt=\"活着\"><h3>活着</h3></a></li>"
                + "</ul></div></section>";
        LauncherContent.Card[] cards = DoubanArt.parseRelatedHtml(html, 10);
        assertEquals(2, cards.length);
        assertEquals("楚门的世界", cards[0].title);
        assertEquals("msearch:1292064", cards[0].id);
        assertEquals("https://img3.doubanio.com/view/photo/l/public/p479682972.jpg", cards[0].picture);
        assertEquals("活着", cards[1].title);
        assertEquals(1, DoubanArt.parseRelatedHtml(html, 1).length);
        assertEquals(0, DoubanArt.parseRelatedHtml("<html></html>", 10).length);
    }

    @Test
    public void parseWatchSources_hidesMiguPromotion() throws Exception {
        JSONObject json = new JSONObject("{\"vendors\":["
                + "{\"id\":\"iqiyi\",\"title\":\"爱奇艺\",\"uri\":\"iqiyi://x\",\"is_ad\":false},"
                + "{\"id\":\"miguvideo\",\"title\":\"咪咕视频\",\"uri\":\"miguvideo://x\",\"is_ad\":true},"
                + "{\"id\":\"qq\",\"title\":\"腾讯视频\",\"uri\":\"txvideo://x\",\"is_ad\":false}"
                + "]}");
        DoubanArt.WatchSource[] watches = DoubanArt.parseWatchSources(json);
        assertEquals(2, watches.length);
        assertEquals("爱奇艺", watches[0].title);
        assertEquals("腾讯视频", watches[1].title);
    }

    @Test
    public void parseRelatedHtml_readsDesktopRecommendations() {
        String html = "<div id=\"recommendations\"><div class=\"recommendations-bd\">"
                + "<dl><dt><a href=\"https://movie.douban.com/subject/1292064/?from=subject-page\">"
                + "<img src=\"https://img3.doubanio.com/view/photo/s_ratio_poster/public/p479682972.webp\""
                + " alt=\"楚门的世界\"></a></dt>"
                + "<dd><a href=\"https://movie.douban.com/subject/1292064/?from=subject-page\">楚门的世界</a>"
                + "<span class=\"subject-rate\">9.4</span></dd></dl>"
                + "</div></div><h2>我不是药神的短评</h2>";
        LauncherContent.Card[] cards = DoubanArt.parseRelatedHtml(html, 10);
        assertEquals(1, cards.length);
        assertEquals("楚门的世界", cards[0].title);
        assertEquals("msearch:1292064", cards[0].id);
        assertEquals("9.4 分", cards[0].score);
    }
}
