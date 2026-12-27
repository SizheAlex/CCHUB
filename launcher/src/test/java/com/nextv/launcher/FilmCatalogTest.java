package com.nextv.launcher;

import org.junit.Test;

import java.net.URLDecoder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FilmCatalogTest {
    @Test
    public void kindsStayInOrder() {
        assertEquals(3, FilmCatalog.kindCount());
        assertEquals("电视剧", FilmCatalog.kindName(FilmCatalog.SERIES));
        assertEquals("电影", FilmCatalog.kindName(FilmCatalog.MOVIE));
        assertEquals("综艺", FilmCatalog.kindName(FilmCatalog.VARIETY));
    }

    @Test
    public void movieUsesRecommendAndSort() throws Exception {
        String url = FilmCatalog.url(FilmCatalog.MOVIE, new int[] {1, 0, 2, 0}, 0);
        assertTrue(url.startsWith("https://frodo.douban.com/api/v2/movie/recommend?"));
        assertTrue(url.contains("sort=S"));
        assertTrue(url.contains("start=0"));
        assertEquals("电影,喜剧", tags(url));
    }

    @Test
    public void seriesAndVarietyKeepTheirTypeTag() throws Exception {
        String series = FilmCatalog.url(FilmCatalog.SERIES, new int[] {6, 5, 0, 1}, 20);
        assertTrue(series.contains("/tv/recommend?"));
        assertTrue(series.contains("start=20"));
        assertEquals("电视剧,古装,日本,2026", tags(series));
        assertTrue(series.contains("sort=T"));

        String variety = FilmCatalog.url(FilmCatalog.VARIETY, new int[] {1, 0, 1, 0}, 0);
        assertEquals("综艺,真人秀", tags(variety));
        assertTrue(variety.contains("sort=R"));
    }

    @Test
    public void pageReadsRecommendItems() throws Exception {
        String json = "{\"total\":2,\"items\":["
                + "{\"type\":\"ad\",\"id\":\"0\",\"title\":\"广告\"},"
                + "{\"id\":\"1291546\",\"title\":\"霸王别姬\",\"year\":\"1993\","
                + "\"pic\":{\"large\":\"https://img.example/a.jpg\"},\"rating\":{\"value\":9.6}}"
                + "]}";
        FilmCatalog.Page page = FilmCatalog.page(json);
        assertEquals(2, page.total);
        assertEquals(1, page.cards.length);
        assertEquals("霸王别姬", page.cards[0].title);
        assertEquals("msearch:1291546", page.cards[0].id);
        assertEquals("1993", page.cards[0].year);
    }

    private static String tags(String url) throws Exception {
        int at = url.indexOf("tags=");
        int end = url.indexOf('&', at);
        return URLDecoder.decode(url.substring(at + 5, end), "UTF-8");
    }
}
