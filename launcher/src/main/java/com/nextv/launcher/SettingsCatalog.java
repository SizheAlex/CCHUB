package com.nextv.launcher;

/**
 * 系统设置首页只放已经接好的三项。子页按小米设置的层级往下走。
 */
final class SettingsCatalog {
    static final int HOME = 0;
    static final int NETWORK = 1;
    static final int WIFI = 2;
    static final int WIFI_DETAIL = 3;
    static final int GENERAL = 4;
    static final int PLAY = 5;
    static final int SOURCE = 6;
    static final int WIFI_PASSWORD = 7;
    static final int WIFI_ADD = 8;
    static final int DETECT = 9;
    static final int SPEED = 10;
    static final int ETHERNET = 11;

    static final int NET_WIFI = 0;
    static final int NET_ETHERNET = 1;
    static final int NET_DETECT = 2;
    static final int NET_SPEED = 3;

    static final int CAT_NETWORK = 0;
    static final int CAT_GENERAL = 1;
    static final int CAT_PLAY = 2;

    private SettingsCatalog() {
    }

    static int categoryCount() {
        return 3;
    }

    static int titleOf(int category) {
        if (category == CAT_GENERAL) {
            return R.string.settings_general;
        }
        if (category == CAT_PLAY) {
            return R.string.settings_play;
        }
        return R.string.settings_network;
    }

    static int iconOf(int category) {
        if (category == CAT_GENERAL) {
            return R.drawable.ic_settings;
        }
        if (category == CAT_PLAY) {
            return R.drawable.ic_play;
        }
        return R.drawable.ic_wifi;
    }

    static int pageOf(int category) {
        if (category == CAT_GENERAL) {
            return GENERAL;
        }
        if (category == CAT_PLAY) {
            return PLAY;
        }
        return NETWORK;
    }

    static int parentOf(int page) {
        if (page == WIFI_DETAIL || page == WIFI_PASSWORD || page == WIFI_ADD) {
            return WIFI;
        }
        if (page == WIFI || page == DETECT || page == SPEED || page == ETHERNET) {
            return NETWORK;
        }
        if (page == SOURCE) {
            return PLAY;
        }
        return HOME;
    }
}
