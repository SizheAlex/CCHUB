package com.nextv.launcher;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SubscriptionBookTest {
    @Test
    public void addressKeepsSchemeAndFillsHttps() {
        assertEquals("", SubscriptionBook.address("  "));
        assertEquals("https://movie.douban.com/people/296684283/wish",
                SubscriptionBook.address("https://movie.douban.com/people/296684283/wish"));
        assertEquals("http://192.0.2.37/a", SubscriptionBook.address(" http://192.0.2.37/a "));
        assertEquals("https://movie.douban.com/people/296684283/wish",
                SubscriptionBook.address("movie.douban.com/people/296684283/wish"));
    }

    @Test
    public void itemRejectsBlankNameOrAddress() {
        assertNull(SubscriptionBook.item("  ", "https://a"));
        assertNull(SubscriptionBook.item("豆瓣我的想看", "  "));
        SubscriptionBook.Item item = SubscriptionBook.item(" 豆瓣我的想看 ",
                "https://movie.douban.com/people/296684283/wish");
        assertEquals("豆瓣我的想看", item.name);
        assertEquals("https://movie.douban.com/people/296684283/wish", item.url);
    }

    @Test
    public void insertMissingPutsChartsAheadOfExisting() {
        List<SubscriptionBook.Item> items = new ArrayList<SubscriptionBook.Item>();
        items.add(SubscriptionBook.item("豆瓣我的想看", "https://movie.douban.com/people/296684283/wish"));
        List<SubscriptionBook.Item> presets = new ArrayList<SubscriptionBook.Item>();
        presets.add(SubscriptionBook.item("豆瓣热播剧", SubscriptionBook.CHART_TV));
        presets.add(SubscriptionBook.item("豆瓣热播电影", SubscriptionBook.CHART_MOVIE));
        presets.add(SubscriptionBook.item("豆瓣热播综艺", SubscriptionBook.CHART_VARIETY));
        SubscriptionBook.insertMissing(items, presets);
        assertEquals(SubscriptionBook.CHART_TV, items.get(0).url);
        assertEquals(SubscriptionBook.CHART_MOVIE, items.get(1).url);
        assertEquals(SubscriptionBook.CHART_VARIETY, items.get(2).url);
        assertEquals("豆瓣我的想看", items.get(3).name);
        SubscriptionBook.insertMissing(items, presets);
        assertEquals(4, items.size());
    }

    @Test
    public void moveSwapsNeighborsAndStopsAtEnds() {
        List<SubscriptionBook.Item> items = new ArrayList<SubscriptionBook.Item>();
        items.add(SubscriptionBook.item("豆瓣热播剧", "https://a"));
        items.add(SubscriptionBook.item("豆瓣我的想看", "https://movie.douban.com/people/296684283/wish"));
        assertEquals(1, SubscriptionBook.move(items, 0, 1));
        assertEquals("豆瓣我的想看", items.get(0).name);
        assertEquals(0, SubscriptionBook.move(items, 0, -1));
        assertEquals("豆瓣热播剧", items.get(0).name);
    }

    @Test
    public void phoneFormReadsFields() {
        assertEquals("豆瓣我的想看", PhoneForm.field("name=%E8%B1%86%E7%93%A3%E6%88%91%E7%9A%84%E6%83%B3%E7%9C%8B&url=https%3A%2F%2Fa", "name"));
        assertEquals("https://a", PhoneForm.field("name=%E8%B1%86%E7%93%A3%E6%88%91%E7%9A%84%E6%83%B3%E7%9C%8B&url=https%3A%2F%2Fa", "url"));
        assertEquals("", PhoneForm.field("name=", "url"));
        String page = PhoneForm.page(true, "A<B");
        assertTrue(page.contains("A&lt;B"));
        assertTrue(PhoneForm.page(false, null).contains("订阅地址"));
        assertTrue(PhoneForm.sourcePage(false).contains("播放源地址"));
        assertTrue(PhoneForm.sourcePage(true).contains("已保存到电视"));
    }
}
