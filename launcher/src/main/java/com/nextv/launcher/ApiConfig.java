package com.nextv.launcher;

/**
 * Dock 侧可调常量（对齐 SystemPanel {@code ApiConfig} 风格：改默认值即可，无需远程下发）。
 */
public final class ApiConfig {

    /**
     * 本地播放历史最多保留条数（落盘 index.json）。超出时丢掉最旧的。
     */
    public static final int HISTORY_STORE_LIMIT = 300;

    /**
     * Dock 横向历史轨道最多展示条数（取最新的前 N 条）。不影响本地完整存储。
     */
    public static final int HISTORY_DISPLAY_LIMIT = 20;

    /**
     * 本地追更/收藏最多保留条数（落盘 play-follow/index.json）。超出时丢掉最旧的。
     */
    public static final int FOLLOW_STORE_LIMIT = 300;

    /**
     * Dock「追更」轨道最多展示条数（取最新的前 N 条）。
     */
    public static final int FOLLOW_DISPLAY_LIMIT = 20;

    /** Pixabay 视频接口的 key（pixabay.com/api/docs）。背景面板的视频列表从这里取。 */
    public static final String PIXABAY_KEY = BuildConfig.PIXABAY_KEY;

    /** 背景面板视频列表的搜索词。 */
    public static final String PIXABAY_QUERY = "航拍城市";

    private ApiConfig() {
    }
}
