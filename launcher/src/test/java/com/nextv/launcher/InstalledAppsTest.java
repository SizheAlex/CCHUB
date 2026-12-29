package com.nextv.launcher;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;

public class InstalledAppsTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void packageOf_readsPackageFromComponent() {
        LauncherContent.Card card = new LauncherContent.Card("奇异果", null, false, null, false, 0, null,
                null, null, null, null, null, null, null, null, "com.tcl.qiyiguo/.Main");
        assertEquals("com.tcl.qiyiguo", InstalledApps.packageOf(card));
        assertEquals("", InstalledApps.packageOf(new LauncherContent.Card("空", null, false)));
    }

    @Test
    public void sortByOpens_withoutContextKeepsNameOrder() {
        ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        cards.add(card("腾讯视频", "com.ktcp.csvideo/.Main"));
        cards.add(card("爱奇艺", "com.tcl.qiyiguo/.Main"));
        InstalledApps.sortByOpens(null, cards);
        assertEquals("爱奇艺", cards.get(0).title);
        assertEquals("腾讯视频", cards.get(1).title);
    }

    @Test
    public void sortByOpens_userAppsStayAheadOfSystemApps() throws Exception {
        FakeContext context = new FakeContext(folder.newFolder("files"));
        InstalledApps.recordOpen(context, "com.xiaomi.mitv.settings");
        InstalledApps.recordOpen(context, "com.xiaomi.mitv.settings");
        InstalledApps.recordOpen(context, "com.ktcp.csvideo");
        ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
        cards.add(card("设置", "com.xiaomi.mitv.settings/.Main"));
        cards.add(card("日历", "com.xiaomi.mitv.calendar/.Main"));
        cards.add(card("腾讯视频", "com.ktcp.csvideo/.Main"));
        cards.add(card("爱奇艺", "com.tcl.qiyiguo/.Main"));
        HashSet<String> system = new HashSet<String>();
        system.add("com.xiaomi.mitv.settings");
        system.add("com.xiaomi.mitv.calendar");
        InstalledApps.sortByOpens(context, cards, system);
        assertEquals("腾讯视频", cards.get(0).title);
        assertEquals("爱奇艺", cards.get(1).title);
        assertEquals("日历", cards.get(2).title);
        assertEquals("设置", cards.get(3).title);
    }

    private static LauncherContent.Card card(String title, String component) {
        return new LauncherContent.Card(title, null, false, null, false, 0, null,
                null, null, null, null, null, null, null, null, component);
    }
}
