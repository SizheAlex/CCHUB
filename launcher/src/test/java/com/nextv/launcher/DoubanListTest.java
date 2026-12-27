package com.nextv.launcher;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DoubanListTest {
    @Test
    public void wishAddressUsesMarkStatus() {
        String api = DoubanList.api("https://movie.douban.com/people/296684283/wish", 0);
        assertEquals("https://m.douban.com/rexxar/api/v2/user/296684283/interests?status=mark&start=0&count=50", api);
        assertEquals("doing", DoubanList.status("do"));
        assertEquals("done", DoubanList.status("collect"));
        assertNull(DoubanList.api("https://example.com/list", 0));
    }

    @Test
    public void interestPageBecomesCards() throws Exception {
        String json = "{\"total\":1,\"interests\":[{\"subject\":{"
                + "\"id\":\"30183785\",\"title\":\"我是大哥大\",\"cover_url\":\"https://img.example/p.jpg\","
                + "\"year\":\"\",\"card_subtitle\":\"2018 / 日本 / 剧情\","
                + "\"directors\":[{\"name\":\"福田雄一\"}],"
                + "\"actors\":[{\"name\":\"贺来贤人\"}],"
                + "\"rating\":{\"value\":9.2}"
                + "}}]}";
        DoubanList.Page page = DoubanList.page(json, true);
        assertEquals(1, page.total);
        assertEquals(1, page.cards.length);
        assertEquals("我是大哥大", page.cards[0].title);
        assertEquals("msearch:30183785", page.cards[0].id);
        assertEquals("2018", page.cards[0].year);
        assertEquals("日本", page.cards[0].area);
        assertEquals("福田雄一", page.cards[0].director);
        assertEquals("https://img.example/p.jpg", page.cards[0].picture);
    }

    @Test
    public void chartItemUsesCoverObjectAndLiveBoard() throws Exception {
        assertTrue(DoubanList.api("https://m.douban.com/subject_collection/movie_hot_gaia", 0)
                .contains("/movie_real_time_hotest/"));
        String json = "{\"total\":1,\"subject_collection_items\":[{"
                + "\"id\":\"37154591\",\"title\":\"泥面人\",\"year\":\"2026\","
                + "\"cover\":{\"url\":\"https://img2.doubanio.com/view/photo/m_ratio_poster/public/p2937582871.jpg\"},"
                + "\"directors\":[\"詹姆斯·瓦特金斯\"],\"actors\":[\"汤姆\"]"
                + "}]}";
        DoubanList.Page page = DoubanList.page(json, false);
        assertEquals("泥面人", page.cards[0].title);
        assertEquals("https://img3.doubanio.com/view/photo/l/public/p2937582871.jpg", page.cards[0].picture);
        assertEquals("詹姆斯·瓦特金斯", page.cards[0].director);
        assertEquals("汤姆", page.cards[0].actor);
    }

    @Test
    public void chartSubtitleSuppliesDirectorAndActors() {
        String[] credits = DoubanList.subtitleCredits("2026 / 中国大陆 / 剧情 古装 / 张黎 / 成毅 林更新");
        assertEquals("张黎", credits[0]);
        assertEquals("成毅、林更新", credits[1]);
        assertEquals("", DoubanList.subtitleCredits("2018 / 日本 / 剧情")[0]);
    }

    @Test
    public void chartAddressBecomesCollectionApi() {
        String api = DoubanList.api("https://m.douban.com/subject_collection/tv_hot", 0);
        assertEquals("https://m.douban.com/rexxar/api/v2/subject_collection/tv_real_time_hotest/items?start=0&count=50", api);
    }

    @Test
    public void rankCollectionKeepsItsOwnId() {
        String api = DoubanList.api("https://m.douban.com/subject_collection/ECQJFZRVQ?type=rank", 0);
        assertEquals("https://m.douban.com/rexxar/api/v2/subject_collection/ECQJFZRVQ/items?start=0&count=50", api);
    }

    @Test
    public void filmRejectsMissingTitle() throws Exception {
        assertNull(DoubanList.film(new JSONObject("{\"id\":\"1\"}")));
    }
}
