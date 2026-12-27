package com.nextv.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class FilmMatcherTest {

    // ---- sameFilm ----

    @Test
    public void sameFilm_exactChinese() {
        assertTrue(FilmMatcher.sameFilm("流浪地球", "流浪地球", "", ""));
    }

    @Test
    public void sameFilm_ignoresDecorationAndCase() {
        assertTrue(FilmMatcher.sameFilm("Breaking Bad", "【4K】breaking  bad (2008) 中字", "2008", "2008"));
    }

    @Test
    public void sameFilm_yearMismatchRejects() {
        assertFalse(FilmMatcher.sameFilm("花木兰", "花木兰", "2020", "1998"));
    }

    @Test
    public void sameFilm_missingYearIsLenient() {
        assertTrue(FilmMatcher.sameFilm("花木兰", "花木兰", "2020", ""));
        assertTrue(FilmMatcher.sameFilm("花木兰", "花木兰", "", "上映于1998年"));
    }

    @Test
    public void searchRank_putsTheQueryAheadOfOtherSeasons() {
        assertEquals(0, FilmMatcher.searchRank("凡人修仙传", "凡人修仙传"));
        assertEquals(0, FilmMatcher.searchRank("凡人修仙传", "【4K】凡人修仙传"));
        assertEquals(1, FilmMatcher.searchRank("凡人修仙传", "凡人修仙传第三季"));
        assertEquals(4, FilmMatcher.searchRank("凡人修仙传", "仙逆"));
        assertTrue(FilmMatcher.matchSpan("凡人修仙传", "凡人修仙") > FilmMatcher.matchSpan("凡人修仙传", "仙逆"));
    }

    @Test
    public void sameSeries_keepsLaterSeasonsApart() {
        assertTrue(FilmMatcher.sameSeries("凡人修仙传", "凡人修仙传第三季"));
        assertTrue(FilmMatcher.sameSeries("凡人修仙传", "凡人修仙传"));
        assertFalse(FilmMatcher.sameFilm("凡人修仙传", "凡人修仙传第三季", "2020", "2024"));
        assertFalse(FilmMatcher.sameSeries("凡人修仙传", "仙逆"));
    }

    @Test
    public void sameFilm_seasonsStayApart() {
        assertFalse(FilmMatcher.sameFilm("鱿鱼游戏", "鱿鱼游戏第三季", "2021", ""));
        assertFalse(FilmMatcher.sameFilm("鱿鱼游戏", "鱿鱼游戏 第3季", "", ""));
        assertFalse(FilmMatcher.sameFilm("鱿鱼游戏", "鱿鱼游戏S3", "", ""));
        assertFalse(FilmMatcher.sameFilm("庆余年", "庆余年第二季", "", ""));
        assertFalse(FilmMatcher.sameFilm("庆余年", "庆余年第二季幕后花絮特辑", "", ""));
        assertFalse(FilmMatcher.sameFilm("流浪地球", "流浪地球2", "", ""));
        assertFalse(FilmMatcher.sameFilm("a", "a", "", ""));
    }

    @Test
    public void sameFilm_sameSeasonMatchesAcrossSpellings() {
        assertTrue(FilmMatcher.sameFilm("庆余年", "庆余年第一季", "", ""));
        assertTrue(FilmMatcher.sameFilm("庆余年第二季", "【4K】庆余年 第2季", "", ""));
        assertTrue(FilmMatcher.sameFilm("鱿鱼游戏第三季", "鱿鱼游戏 第3季", "", "2025"));
        assertTrue(FilmMatcher.sameFilm("鱿鱼游戏", "【4K】鱿鱼游戏 1080P", "2021", ""));
        assertTrue(FilmMatcher.sameFilm("007", "007", "", ""));
        assertTrue(FilmMatcher.sameFilm("流浪地球2", "流浪地球 2", "", ""));
    }

    @Test
    public void sameFilm_yearInTitleStillSplitsRemakes() {
        assertFalse(FilmMatcher.sameFilm("花木兰", "花木兰（1998）", "2020", ""));
    }

    @Test
    public void sameWatch_foldsCatalogCoversAndKeepsDistinctFilms() {
        assertTrue(FilmMatcher.sameWatch("牧神记", "2024", "牧神记2026 【更109集】【4K】【高码率】", ""));
        assertTrue(FilmMatcher.sameWatch("牧神记", "2024", "【4K】牧神记", ""));
        assertTrue(FilmMatcher.sameWatch("牧神记", "2024", "牧神记", ""));
        assertFalse(FilmMatcher.sameWatch("牧神记", "2024", "牧神记", "2020"));
        assertFalse(FilmMatcher.sameWatch("花木兰", "2020", "花木兰（1998）", ""));
        assertFalse(FilmMatcher.sameWatch("凡人修仙传", "2020", "凡人修仙传第三季", ""));
        assertFalse(FilmMatcher.sameWatch("牧神记", "2026", "仙逆", "2026"));
    }

    @Test
    public void sameEdition_mergesOnlyTheSameNameSeasonAndYear() {
        assertTrue(FilmMatcher.sameEdition("西部世界 第一季", "2016", "西部世界第一季", "2016"));
        assertTrue(FilmMatcher.sameEdition("牧神记", "2024", "【4K】牧神记", "2024"));
        assertTrue(FilmMatcher.sameEdition("牧神记", "", "牧神记", ""));
        assertFalse(FilmMatcher.sameEdition("牧神记", "2024", "牧神记", "2020"));
        assertFalse(FilmMatcher.sameEdition("牧神记", "2024", "牧神记", ""));
        assertFalse(FilmMatcher.sameEdition("牧神记", "2024", "【4K】牧神记", "2026"));
        assertFalse(FilmMatcher.sameEdition("花木兰", "2020", "花木兰（1998）", ""));
        assertFalse(FilmMatcher.sameEdition("凡人修仙传", "2020", "凡人修仙传第三季", "2020"));
        assertFalse(FilmMatcher.sameEdition("牧神记", "2026", "仙逆", "2026"));
    }

    @Test
    public void samePoster_mergesDoubanIdAndSameEditionOnly() {
        assertTrue(FilmMatcher.samePoster("花木兰", "2020", "movie", "123", "花木兰", "1998", "series", "123"));
        assertFalse(FilmMatcher.samePoster("花木兰", "2020", "", "123", "花木兰", "2020", "", "456"));
        assertTrue(FilmMatcher.samePoster("牧神记", "2024", "", "", "【4K】牧神记", "2024", "", ""));
        assertTrue(FilmMatcher.samePoster("庆余年", "2019", "", "", "庆余年第一季", "2019", "", ""));
        assertFalse(FilmMatcher.samePoster("庆余年", "2019", "", "", "庆余年第二季", "2019", "", ""));
        assertFalse(FilmMatcher.samePoster("牧神记", "", "", "", "牧神记", "", "", ""));
        assertFalse(FilmMatcher.samePoster("牧神记", "2024", "", "", "牧神记", "", "", ""));
        assertFalse(FilmMatcher.samePoster("花木兰", "2020", "", "", "花木兰", "1998", "", ""));
        assertFalse(FilmMatcher.samePoster("花木兰", "2020", "", "", "花木兰（1998）", "", "", ""));
        assertFalse(FilmMatcher.samePoster("流浪地球", "2019", "", "", "流浪地球2", "2019", "", ""));
        assertFalse(FilmMatcher.samePoster("无间道", "2002", "movie", "", "无间道", "2002", "series", ""));
        assertTrue(FilmMatcher.samePoster("无间道", "2002", "movie", "", "无间道", "2002", "", ""));
        assertTrue(FilmMatcher.samePoster("无间道", "2002", "movie", "", "无间道", "2002", "movie", ""));
    }

    @Test
    public void searchKind_readsMovieAndSeriesOnly() {
        assertEquals("movie", FilmMatcher.searchKind("电影"));
        assertEquals("series", FilmMatcher.searchKind("电视剧"));
        assertEquals("series", FilmMatcher.searchKind("连续剧"));
        assertEquals("", FilmMatcher.searchKind("综艺"));
        assertEquals("", FilmMatcher.searchKind("动漫"));
        assertEquals("", FilmMatcher.searchKind(""));
        assertEquals("", FilmMatcher.doubanOf("2046"));
        assertEquals("1291546", FilmMatcher.doubanOf("msearch:1291546"));
        assertEquals("", FilmMatcher.doubanOf("msearch:0"));
    }

    @Test
    public void sameShow_keepsDiskSharesWhenTheYearDiffers() {
        assertTrue(FilmMatcher.sameShow("牧神记", "牧神记2026 【4K】"));
        assertTrue(FilmMatcher.sameShow("花木兰", "花木兰（1998）"));
        assertFalse(FilmMatcher.sameShow("凡人修仙传", "凡人修仙传第三季"));
        assertFalse(FilmMatcher.sameShow("牧神记", "仙逆"));
    }

    // ---- coreName ----

    @Test
    public void coreName_stripsBracketsAndTags() {
        assertEquals("狂飙", FilmMatcher.coreName("【首发】狂飙[国语] (2023)"));
        assertEquals("狂飙", FilmMatcher.coreName("狂飙（完结）"));
    }

    @Test
    public void coreName_stripsQualityAndYearAndSeparators() {
        assertEquals("thematrix", FilmMatcher.coreName("The Matrix 1999 1080P 蓝光"));
        assertEquals("三体", FilmMatcher.coreName("三体·更新至12集 - 2023"));
    }

    @Test
    public void coreName_keepsSeasonSuffix() {
        assertEquals("庆余年第二季", FilmMatcher.coreName("庆余年 第二季"));
    }

    @Test
    public void coreName_nullIsEmpty() {
        assertEquals("", FilmMatcher.coreName(null));
    }

    // ---- yearOf ----

    @Test
    public void yearOf_findsFourDigitYear() {
        assertEquals("2021", FilmMatcher.yearOf("2021"));
        assertEquals("1994", FilmMatcher.yearOf("上映：1994-09-10"));
    }

    @Test
    public void yearOf_noYear() {
        assertEquals("", FilmMatcher.yearOf("1850"));
        assertEquals("", FilmMatcher.yearOf(""));
        assertEquals("", FilmMatcher.yearOf(null));
    }

    @Test
    public void yearOf_firstMatchWins() {
        assertEquals("2010", FilmMatcher.yearOf("2010-2012"));
    }

    // ---- groupOf ----

    @Test
    public void sourceFlag_stripsEpisodeSuffixOnly() {
        assertEquals("4K 夸克原画", FilmMatcher.sourceFlag("4K 夸克原画 01"));
        assertEquals("4K 夸克原画", FilmMatcher.sourceFlag("4K 夸克原画 02"));
        assertEquals(1, FilmMatcher.flagEpisode("4K 夸克原画 01"));
        assertEquals("", FilmMatcher.sourceFlag("第01集"));
        assertEquals("", FilmMatcher.sourceFlag("01"));
        assertEquals("线路1", FilmMatcher.sourceFlag("线路1"));
        assertEquals(-1, FilmMatcher.flagEpisode("线路1"));
        assertEquals(-1, FilmMatcher.flagEpisode("4K 夸克原画"));
    }

    @Test
    public void groupOf_direct() {
        assertEquals(0, FilmMatcher.groupOf("秒播", "第1集", "https://cdn.example.com/a.m3u8"));
    }

    @Test
    public void groupOf_quark() {
        assertEquals(1, FilmMatcher.groupOf("夸克网盘", "第1集", "https://pan.quark.cn/s/abc"));
        assertEquals(1, FilmMatcher.groupOf("Quark", "", ""));
        assertEquals(1, FilmMatcher.groupOf("", "", "https://PAN.QUARK.CN/s/x"));
    }

    @Test
    public void groupOf_baidu() {
        assertEquals(2, FilmMatcher.groupOf("百度", "", ""));
        assertEquals(2, FilmMatcher.groupOf("", "", "https://pan.baidu.com/s/1abc"));
    }

    @Test
    public void groupOf_xunlei() {
        assertEquals(3, FilmMatcher.groupOf("迅雷", "", ""));
        assertEquals(3, FilmMatcher.groupOf("xunlei", "", "https://pan.xunlei.com/s/abc"));
        assertEquals(3, FilmMatcher.groupOf("", "", "thunder://aa"));
    }

    @Test
    public void groupOf_ucAndOtherDisksDropped() {
        assertEquals(-1, FilmMatcher.groupOf("UC网盘", "", "https://pan.quark.cn/s/abc"));
        assertEquals(-1, FilmMatcher.groupOf("", "uc", ""));
        assertEquals(-1, FilmMatcher.groupOf("", "", "https://drive.uc.cn/s/abc"));
        assertEquals(-1, FilmMatcher.groupOf("阿里云盘", "", ""));
        assertEquals(-1, FilmMatcher.groupOf("", "", "magnet:?xt=urn:btih:abc"));
        // "uc" inside an English word is not UC disk.
        assertEquals(0, FilmMatcher.groupOf("Deluxe", "Lucky", "https://x.com/produce.mp4"));
    }

    // ---- tokens ----

    @Test
    public void tokens_knownCategories() {
        assertArrayEquals(new String[]{"电视剧", "连续剧", "剧集", "热播剧", "电视", "tv_hot"}, FilmMatcher.tokens("电视剧"));
        assertArrayEquals(FilmMatcher.tokens("电视剧"), FilmMatcher.tokens("豆瓣热播剧"));
        assertArrayEquals(new String[]{"电影", "热门电影", "hot_gaia"}, FilmMatcher.tokens("豆瓣热播电影"));
        assertArrayEquals(new String[]{"综艺", "show_hot"}, FilmMatcher.tokens("综艺"));
    }

    @Test
    public void tokens_unknownCategoryIsItself() {
        assertArrayEquals(new String[]{"恐怖"}, FilmMatcher.tokens("恐怖"));
    }

    @Test
    public void tokens_caseSensitive() {
        assertArrayEquals(new String[]{"TV"}, FilmMatcher.tokens("TV"));
    }

    // ---- score ----

    @Test
    public void score_exactNameOrId() {
        String[] tokens = FilmMatcher.tokens("电视剧");
        assertEquals(100, FilmMatcher.score("电视剧", "2", tokens));
        assertEquals(100, FilmMatcher.score("热门", "tv_hot", tokens));
    }

    @Test
    public void score_partialMatchPrefersLongerToken() {
        String[] tokens = FilmMatcher.tokens("电视剧");
        assertEquals(53, FilmMatcher.score("国产连续剧", "9", tokens));
        assertEquals(52, FilmMatcher.score("华语电视", "9", tokens));
        assertEquals(53, FilmMatcher.score("电视剧集", "9", tokens));
    }

    @Test
    public void score_noMatch() {
        assertEquals(0, FilmMatcher.score("动漫", "4", FilmMatcher.tokens("电影")));
    }

    @Test
    public void score_singleCharTokenNeedsExactMatch() {
        assertEquals(0, FilmMatcher.score("剧集", "1", new String[]{"剧"}));
        assertEquals(100, FilmMatcher.score("剧", "1", new String[]{"剧"}));
        assertEquals(0, FilmMatcher.score("剧", "1", new String[]{""}));
    }

    // ---- filmBucket / skipSite / siteRank ----

    @Test
    public void filmBucket_byBlob() throws Exception {
        assertEquals("动漫", FilmMatcher.filmBucket(new JSONObject("{\"type_name\":\"日本动画\"}")));
        assertEquals("电视剧", FilmMatcher.filmBucket(new JSONObject("{\"vod_name\":\"国产剧\"}")));
        assertEquals("其他", FilmMatcher.filmBucket(new JSONObject("{\"vod_name\":\"电影\"}")));
    }

    @Test
    public void siteRank_orders() {
        assertEquals(0, FilmMatcher.siteRank("秒播站", "mb", "https://x"));
        assertEquals(2, FilmMatcher.siteRank("夸克搜索", null, null));
        assertEquals(2, FilmMatcher.siteRank("4K资源", "k", "api"));
        assertEquals(1, FilmMatcher.siteRank("普通源", "p", "https://x"));
        assertTrue(FilmMatcher.skipSite("体育直播"));
        assertFalse(FilmMatcher.skipSite(null));
    }
}
