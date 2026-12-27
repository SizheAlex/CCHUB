package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HtmlFilmsTest {
    private static final String PAGE = "<html><body>"
            + "<div class=\"nav\"><a href=\"/home\">首页</a></div>"
            + "<ul class=\"list\">"
            + "<li><a href=\"/v/1\"><img src=\"https://img.example/1.jpg\"><span>漫长的季节</span></a><em>2023</em><b>9.2</b></li>"
            + "<li><a href=\"/v/2\"><img data-src=\"https://img.example/2.jpg\"><span>狂飙</span></a><em>2023</em><b>8.5</b></li>"
            + "<li><a href=\"v/3\"><img src=\"/p/3.jpg\" alt=\"繁花\"><span>繁花</span></a><em>2024</em><b>8.7</b></li>"
            + "</ul>"
            + "<a rel=\"next\" href=\"/hot?page=2\">下一页</a>"
            + "</body></html>";

    @Test
    public void learnsRepeatedCardsAndKeepsTheSameRule() {
        HtmlFilms.Learned learned = HtmlFilms.learn(PAGE, "https://example.com/hot");
        assertEquals(3, learned.hits.length);
        assertEquals("漫长的季节", learned.hits[0].title);
        assertEquals("https://img.example/1.jpg", learned.hits[0].picture);
        assertEquals("https://example.com/v/1", learned.hits[0].link);
        assertEquals("2023", learned.hits[0].year);
        assertEquals("9.2", learned.hits[0].score);
        assertEquals("https://img.example/2.jpg", learned.hits[1].picture);
        assertEquals("https://example.com/p/3.jpg", learned.hits[2].picture);
        assertEquals("rel", learned.next);
        assertTrue(learned.signature.endsWith("li"));
        HtmlFilms.Hit[] again = HtmlFilms.read(PAGE, "https://example.com/hot", learned.signature);
        assertEquals(3, again.length);
        assertEquals("狂飙", again[1].title);
        assertEquals("https://example.com/hot?page=2", HtmlFilms.nextUrl(PAGE, "https://example.com/hot"));
    }

    @Test
    public void loadMoreLinkAndLandscapeCover() {
        String page = "<html><body><ul>"
                + "<li><a href=\"/a\"><img src=\"https://img.example/a.jpg\" width=\"320\" height=\"180\"><span>码头旧事</span></a></li>"
                + "<li><a href=\"/b\"><img src=\"https://img.example/b.jpg\" style=\"aspect-ratio: 16 / 9\"><span>南风邮局</span></a></li>"
                + "</ul><button data-url=\"/more?page=2\">加载更多</button></body></html>";
        HtmlFilms.Learned learned = HtmlFilms.learn(page, "https://example.com/list");
        assertEquals(2, learned.hits.length);
        assertEquals(320, learned.hits[0].width);
        assertEquals(180, learned.hits[0].height);
        assertEquals(16, learned.hits[1].width);
        assertEquals(9, learned.hits[1].height);
        assertEquals(1, HtmlFilms.shape(learned.hits));
        assertEquals("rel", learned.next);
        assertEquals("https://example.com/more?page=2", HtmlFilms.nextUrl(page, "https://example.com/list"));
        String portrait = page.replace("width=\"320\" height=\"180\"", "width=\"200\" height=\"280\"")
                .replace("aspect-ratio: 16 / 9", "width:200px;height:280px");
        assertEquals(-1, HtmlFilms.shape(HtmlFilms.learn(portrait, "https://example.com/list").hits));
        String clicked = "<html><body><a data-url=\"/next\">点击加载更多</a></body></html>";
        assertEquals("https://example.com/next", HtmlFilms.nextUrl(clicked, "https://example.com/list"));
        assertEquals("https://example.com/list?page=2", HtmlFilms.bump("https://example.com/list", 20));
        assertEquals("https://example.com/list?page=3", HtmlFilms.bump("https://example.com/list?page=2", 20));
        assertEquals("https://example.com/a?offset=20&limit=20", HtmlFilms.bump("https://example.com/a?offset=0&limit=20", 20));
        assertEquals("https://example.com/hot/page/3", HtmlFilms.bump("https://example.com/hot/page/2", 10));
    }

    @Test
    public void scriptFeedReadsTwoMoreScreens() {
        String[] titles = {"一屏甲", "一屏乙", "二屏甲", "二屏乙", "三屏甲", "三屏乙", "四屏甲"};
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < titles.length; i++) {
            if (i > 0) {
                list.append(",");
            }
            list.append(item(titles[i], i + 1));
        }
        String html = "<html><body><script>window.__INITIAL_STATE__={\"result\":["
                + item(titles[0], 1) + "," + item(titles[1], 2)
                + "],\"extra\":{\"list\":[" + list + "]}}</script></body></html>";
        HtmlFilms.Hit[] hits = HtmlFilms.scriptFeed(html, "https://m.bilibili.com/", 2);
        assertEquals(6, hits.length);
        assertEquals("一屏甲", hits[0].title);
        assertEquals("三屏乙", hits[5].title);
        assertEquals("http://i1.hdslb.com/bfs/archive/1.jpg", hits[0].picture);
        assertEquals("https://m.bilibili.com/video/BV001", hits[0].link);
        assertEquals(16, hits[0].width);
        assertEquals(9, hits[0].height);
        assertEquals(1, HtmlFilms.shape(hits));
        assertEquals(0, HtmlFilms.scriptFeed(PAGE, "https://example.com/hot", 2).length);
        assertEquals(HtmlFilms.PAGE, HtmlFilms.loadMode(PAGE, "https://example.com/hot"));
        String pulling = "<html><body><button data-url=\"/more\">加载更多</button></body></html>";
        assertEquals(HtmlFilms.MORE, HtmlFilms.loadMode(pulling, "https://example.com/list"));
        String shown = "<html><body>"
                + "<img src=\"http://i1.hdslb.com/bfs/archive/1.jpg\" alt=\"一屏甲\">"
                + "<img src=\"http://i1.hdslb.com/bfs/archive/2.jpg\" alt=\"一屏乙\">"
                + "<script>" + html.substring(html.indexOf("{\"result\"")) + "</script></body></html>";
        HtmlFilms.Plan plan = HtmlFilms.plan(shown, "https://m.bilibili.com/", 2);
        assertEquals(HtmlFilms.MORE, plan.mode);
        assertEquals(HtmlFilms.SCRIPT, plan.signature);
        assertEquals(6, plan.hits.length);
        assertEquals("三屏乙", plan.hits[5].title);
    }

    private static String titles(HtmlFilms.Hit[] hits) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < hits.length; i++) {
            out.append(hits[i].title).append('\n');
        }
        return out.toString();
    }

    private static String item(String title, int index) {
        return "{\"pic\":\"http:\\u002F\\u002Fi1.hdslb.com\\u002Fbfs\\u002Farchive\\u002F" + index
                + ".jpg\",\"title\":\"" + title + "\",\"bvid\":\"BV" + String.format("%03d", index) + "\"}";
    }

    @Test
    public void keepsBannerAndEveryList() {
        String page = "<html><body>"
                + "<div class=\"swiper banner\">"
                + "<div class=\"swiper-slide\"><a href=\"/play/11.html\"><img src=\"https://img.example/b1.jpg\" alt=\"轮播甲\"></a></div>"
                + "<div class=\"swiper-slide\" style=\"background-image:url(https://img.example/b2.jpg)\"><a href=\"/play/12.html\"><span>轮播乙</span></a></div>"
                + "</div>"
                + "<ul class=\"list\">"
                + "<li><a href=\"/vod/21.html\"><img src=\"https://img.example/1.jpg\"><span>列表甲</span></a></li>"
                + "<li><a href=\"/vod/22.html\"><img src=\"https://img.example/2.jpg\"><span>列表乙</span></a></li>"
                + "</ul>"
                + "<div class=\"row\"><div class=\"card\"><a href=\"/x/31\"><img src=\"https://img.example/3.jpg\"><span>另一甲</span></a></div>"
                + "<div class=\"card\"><a href=\"/x/32\"><img src=\"https://img.example/4.jpg\"><span>另一乙</span></a></div></div>"
                + "</body></html>";
        HtmlFilms.Learned learned = HtmlFilms.learn(page, "https://example.com/hot");
        assertEquals(6, learned.hits.length);
        assertEquals("轮播甲", learned.hits[0].title);
        assertEquals("https://img.example/b1.jpg", learned.hits[0].picture);
        assertEquals("https://example.com/play/11.html", learned.hits[0].link);
        assertTrue(learned.hits[0].banner);
        assertEquals("轮播乙", learned.hits[1].title);
        assertEquals("https://img.example/b2.jpg", learned.hits[1].picture);
        assertTrue(titles(learned.hits).contains("列表甲"));
        assertTrue(titles(learned.hits).contains("列表乙"));
        assertTrue(titles(learned.hits).contains("另一甲"));
        assertTrue(titles(learned.hits).contains("另一乙"));
        assertTrue(learned.signature.startsWith("banner"));
        HtmlFilms.Hit[] again = HtmlFilms.read(page, "https://example.com/hot", learned.signature);
        assertEquals(6, again.length);
        assertEquals("11", HtmlFilms.playId(learned.hits[0].link));
        assertEquals("12", HtmlFilms.playId(learned.hits[1].link));
        assertEquals("21", HtmlFilms.playId("https://example.com/vod/21.html"));
        assertEquals("BV1a2b3c4d5e", HtmlFilms.playId("https://m.bilibili.com/video/BV1a2b3c4d5e"));
        assertEquals("ep99", HtmlFilms.playId("https://www.bilibili.com/bangumi/play/ep99"));
        assertEquals("348", HtmlFilms.playId("https://example.com/detail?vod_id=348"));
        assertEquals("1292052", HtmlFilms.playId("https://movie.douban.com/subject/1292052/"));
    }

    @Test
    public void readsQuotedSlidesAndListsHiddenInData() {
        String page = "<html><body>"
                + "<div class=\"slick-slide\"><a href=\"/v/id_aaaabbbbccccdddd.html\" data-x='a>b'>"
                + "<img src=\"https://m.ykimg.com/0584aaa\" alt=\"正片甲\"><span>正片甲</span><span>这是一句更长的宣传语啊</span></a></div>"
                + "<div class=\"slick-slide\"><a href=\"/v/id_bbbbccccddddeeee.html\">"
                + "<img src=\"https://m.ykimg.com/0584bbb\" alt=\"正片乙\"><span>正片乙</span><span>另一句更长的宣传语</span></a></div>"
                + "<script>window.__INITIAL_DATA__={\"list\":["
                + "{\"title\":\"正片甲\",\"img\":\"https://m.ykimg.com/0584aaa\",\"action\":{\"type\":\"JUMP_TO_SHOW\",\"value\":\"aaaabbbbccccdddd\"}},"
                + "{\"title\":\"排行丙\",\"img\":\"https://m.ykimg.com/0584ccc\",\"action\":{\"type\":\"JUMP_TO_SHOW\",\"value\":\"ccccddddeeeeffff\"}},"
                + "{\"title\":\"排行丁\",\"img\":\"https://m.ykimg.com/0584ddd\",\"action\":{\"type\":\"JUMP_TO_SHOW\",\"value\":\"ddddeeeeffffgggg\"}}"
                + "]}</script></body></html>";
        HtmlFilms.Plan plan = HtmlFilms.plan(page, "https://tv.youku.com/", 0);
        assertTrue(titles(plan.hits).contains("正片甲"));
        assertTrue(titles(plan.hits).contains("正片乙"));
        assertTrue(titles(plan.hits).contains("排行丙"));
        assertTrue(titles(plan.hits).contains("排行丁"));
        assertEquals("正片甲", plan.hits[0].title);
        assertEquals("aaaabbbbccccdddd", HtmlFilms.playId(plan.hits[0].link));
        boolean ranked = false;
        for (int i = 0; i < plan.hits.length; i++) {
            if ("排行丙".equals(plan.hits[i].title)) {
                ranked = true;
                assertEquals("https://tv.youku.com/v/id_ccccddddeeeeffff.html", plan.hits[i].link);
                assertEquals("ccccddddeeeeffff", HtmlFilms.playId(plan.hits[i].link));
            }
        }
        assertTrue(ranked);
        String joined = titles(plan.hits);
        assertTrue(!joined.contains("这是一句更长的宣传语啊"));
    }

    @Test
    public void readsTencentChannelBannersAndLists() {
        String page = "<html><body><div class=\"van-swipe-item\">"
                + "<img src=\"//puui.qpic.cn/vupload/0/common_pic_h.png/0\">"
                + "<div class=\"unmod-video__title\">占位甲</div></div>"
                + "<script>window.__PINIA__={\"channel\":{"
                + "\"curChannel\":{\"channelId\":100113,\"channelTag\":\"tv\"},"
                + "\"channelModData\":{\"tv\":["
                + "{\"type\":\"type_83\",\"_tplType\":\"FOCUS\",\"list\":["
                + "{\"title\":\"轮播甲\",\"pic\":\"https://tv.puui.qpic.cn/tv/0/a_pic_1080x607/0\",\"cid\":\"mzc002001plkc0p\",\"vid\":\"\"},"
                + "{\"title\":\"轮播乙\",\"pic\":\"https://tv.puui.qpic.cn/tv/0/b_pic_1080x607/0\",\"cid\":\"mzc00200k186ml9\",\"vid\":\"\"}"
                + "]},"
                + "{\"type\":\"type_253\",\"_tplType\":\"HPICS\",\"list\":["
                + "{\"title\":\"列表甲\",\"pic\":\"https://vcover-hz-pic.puui.qpic.cn/vcover_hz_pic/0/c/0\",\"cid\":\"mzc002006266llu\",\"vid\":\"\"},"
                + "{\"title\":\"列表乙\",\"pic\":\"https://vcover-hz-pic.puui.qpic.cn/vcover_hz_pic/0/d/0\",\"cid\":\"\",\"vid\":\"x0036abcd1\",\"itemId\":\"\"}"
                + "]}"
                + "]},\"channelNext\":{\"tv\":{\"hasNext\":true,\"pageContext\":\"{\\\"page_index\\\":\\\"1\\\"}\"}}"
                + "}}</script></body></html>";
        HtmlFilms.Plan plan = HtmlFilms.plan(page, "https://m.v.qq.com/x/m/channel/figure/tv", 0);
        assertEquals(HtmlFilms.QQ, plan.signature);
        assertEquals(HtmlFilms.MORE, plan.mode);
        assertEquals(4, plan.hits.length);
        assertEquals("轮播甲", plan.hits[0].title);
        assertTrue(plan.hits[0].banner);
        assertEquals("https://tv.puui.qpic.cn/tv/0/a_pic_1080x607/0", plan.hits[0].picture);
        assertEquals("https://m.v.qq.com/x/cover/mzc002001plkc0p.html", plan.hits[0].link);
        assertEquals("mzc002001plkc0p", HtmlFilms.playId(plan.hits[0].link));
        assertEquals("轮播乙", plan.hits[1].title);
        assertTrue(plan.hits[1].banner);
        assertEquals("列表甲", plan.hits[2].title);
        assertEquals("https://m.v.qq.com/x/cover/mzc002006266llu.html", plan.hits[2].link);
        assertEquals("列表乙", plan.hits[3].title);
        assertEquals("x0036abcd1", HtmlFilms.playId(plan.hits[3].link));
        String next = "{\"ret\":0,\"data\":{\"has_next_page\":true,\"next_page_context\":{\"page_index\":\"2\"},"
                + "\"module_list_datas\":[{\"module_datas\":[{\"module_params\":{\"ZT_leaf_type\":\"type_30000\"},"
                + "\"item_data_lists\":{\"item_datas\":["
                + "{\"item_id\":\"mzc002001w361jz\",\"item_params\":{\"title\":\"下一屏甲\",\"image_url\":\"https://vcover-hz-pic.puui.qpic.cn/vcover_hz_pic/0/e/0\",\"cid\":\"mzc002001w361jz\",\"vid\":\"\"}},"
                + "{\"item_id\":\"mzc00200zsqz54y\",\"item_params\":{\"title\":\"下一屏乙\",\"image_url\":\"https://vcover-hz-pic.puui.qpic.cn/vcover_hz_pic/0/f/0\",\"cid\":\"mzc00200zsqz54y\",\"vid\":\"\"}}"
                + "]}}]}]}}";
        HtmlFilms.QqPage more = HtmlFilms.qqPage(next);
        assertEquals(2, more.hits.length);
        assertEquals("下一屏甲", more.hits[0].title);
        assertEquals("mzc002001w361jz", HtmlFilms.playId(more.hits[0].link));
        assertTrue(more.more);
        assertTrue(more.pageContext.contains("page_index"));
    }

    @Test
    public void previewListsTitlesAndConfirmToken() {
        String html = PhoneForm.preview("abc", "片单", new String[]{"漫长的季节", "A<B"});
        assertTrue(html.contains("识别到 2 部"));
        assertTrue(html.contains("漫长的季节"));
        assertTrue(html.contains("A&lt;B"));
        assertTrue(html.contains("name=\"token\" value=\"abc\""));
        assertTrue(html.contains("action=\"/confirm\""));
        assertTrue(PhoneForm.preview("abc", "片单", new String[0]).contains("没有从"));
    }
}
