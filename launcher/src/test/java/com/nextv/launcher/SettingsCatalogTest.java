package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SettingsCatalogTest {
    @Test
    public void homeHasNetworkGeneralAndPlay() {
        assertEquals(3, SettingsCatalog.categoryCount());
        assertEquals(R.string.settings_network, SettingsCatalog.titleOf(SettingsCatalog.CAT_NETWORK));
        assertEquals(R.string.settings_general, SettingsCatalog.titleOf(SettingsCatalog.CAT_GENERAL));
        assertEquals(R.string.settings_play, SettingsCatalog.titleOf(SettingsCatalog.CAT_PLAY));
        assertEquals(SettingsCatalog.NETWORK, SettingsCatalog.pageOf(SettingsCatalog.CAT_NETWORK));
        assertEquals(SettingsCatalog.GENERAL, SettingsCatalog.pageOf(SettingsCatalog.CAT_GENERAL));
        assertEquals(SettingsCatalog.PLAY, SettingsCatalog.pageOf(SettingsCatalog.CAT_PLAY));
    }

    @Test
    public void backWalksWifiAndSourceToHome() {
        assertEquals(SettingsCatalog.WIFI, SettingsCatalog.parentOf(SettingsCatalog.WIFI_DETAIL));
        assertEquals(SettingsCatalog.WIFI, SettingsCatalog.parentOf(SettingsCatalog.WIFI_PASSWORD));
        assertEquals(SettingsCatalog.WIFI, SettingsCatalog.parentOf(SettingsCatalog.WIFI_ADD));
        assertEquals(SettingsCatalog.NETWORK, SettingsCatalog.parentOf(SettingsCatalog.WIFI));
        assertEquals(SettingsCatalog.NETWORK, SettingsCatalog.parentOf(SettingsCatalog.DETECT));
        assertEquals(SettingsCatalog.NETWORK, SettingsCatalog.parentOf(SettingsCatalog.SPEED));
        assertEquals(SettingsCatalog.NETWORK, SettingsCatalog.parentOf(SettingsCatalog.ETHERNET));
        assertEquals(SettingsCatalog.HOME, SettingsCatalog.parentOf(SettingsCatalog.NETWORK));
        assertEquals(SettingsCatalog.PLAY, SettingsCatalog.parentOf(SettingsCatalog.SOURCE));
        assertEquals(SettingsCatalog.HOME, SettingsCatalog.parentOf(SettingsCatalog.PLAY));
        assertEquals(SettingsCatalog.HOME, SettingsCatalog.parentOf(SettingsCatalog.GENERAL));
    }
}
