package com.nextv.launcher;

import org.junit.Test;

import java.util.ArrayList;

import static org.junit.Assert.assertEquals;

public class InstalledAppsTest {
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

    private static LauncherContent.Card card(String title, String component) {
        return new LauncherContent.Card(title, null, false, null, false, 0, null,
                null, null, null, null, null, null, null, null, component);
    }
}
