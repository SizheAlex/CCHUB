package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class WatchSourceOrderTest {
    @Test
    public void displayKeys_keepsSavedOrderAndAppendsNewVendors() {
        DoubanArt.WatchSource[] watches = {
                source("qq", "腾讯视频"),
                source("iqiyi", "爱奇艺"),
                source("youku", "优酷")
        };
        String[] saved = {"vvplay", "id:iqiyi", "id:qq"};
        assertArrayEquals(
                new String[]{"vvplay", "id:iqiyi", "id:qq", "id:youku"},
                WatchSourceOrder.displayKeys(watches, saved));
    }

    @Test
    public void displayKeys_keepsVvplayLastWhenOtherSavedVendorsAreAbsent() {
        DoubanArt.WatchSource[] watches = {
                source("qq", "腾讯视频")
        };
        String[] saved = {"id:iqiyi", "id:miguvideo", "vvplay"};
        assertArrayEquals(
                new String[]{"id:qq", "vvplay"},
                WatchSourceOrder.displayKeys(watches, saved));
    }

    @Test
    public void displayKeys_defaultsToDoubanThenVvplay() {
        DoubanArt.WatchSource[] watches = {
                source("qq", "腾讯视频"),
                source("iqiyi", "爱奇艺")
        };
        assertArrayEquals(
                new String[]{"id:qq", "id:iqiyi", "vvplay"},
                WatchSourceOrder.displayKeys(watches, new String[0]));
    }

    @Test
    public void merge_keepsVendorsMissingFromCurrentTitle() {
        String[] saved = {"id:qq", "id:youku", "id:iqiyi", "vvplay"};
        String[] visible = {"vvplay", "id:iqiyi"};
        assertArrayEquals(
                new String[]{"id:qq", "id:youku", "vvplay", "id:iqiyi"},
                WatchSourceOrder.merge(saved, visible));
    }

    @Test
    public void merge_reordersSharedVendorsWithoutDroppingOthers() {
        String[] saved = {"vvplay", "id:qq"};
        String[] visible = {"id:youku", "id:qq", "id:iqiyi", "vvplay"};
        assertArrayEquals(
                new String[]{"id:youku", "id:qq", "id:iqiyi", "vvplay"},
                WatchSourceOrder.merge(saved, visible));
    }

    @Test
    public void settingsKeys_fillsCatalogAndKeepsSavedOrder() {
        assertArrayEquals(
                new String[]{"id:iqiyi", "id:qq", "id:youku", "id:bilibili", "id:mgtv", "id:newtv", "vvplay"},
                WatchSourceOrder.settingsKeys(new String[0]));
        assertArrayEquals(
                new String[]{"vvplay", "id:qq", "id:iqiyi", "id:youku", "id:bilibili", "id:mgtv", "id:newtv"},
                WatchSourceOrder.settingsKeys(new String[]{"vvplay", "id:qq", "id:miguvideo"}));
    }

    @Test
    public void swap_movesFocusedTileSideways() {
        String[] keys = {"id:qq", "id:iqiyi", "vvplay"};
        assertArrayEquals(
                new String[]{"id:iqiyi", "id:qq", "vvplay"},
                WatchSourceOrder.swap(keys, 0, 1));
        assertEquals("id:qq", WatchSourceOrder.keyOf(source("qq", "腾讯视频")));
    }

    private static DoubanArt.WatchSource source(String id, String title) {
        return new DoubanArt.WatchSource(id, title, "snssdk://x", "", "");
    }
}
