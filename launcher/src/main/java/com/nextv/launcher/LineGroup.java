package com.nextv.launcher;

/**
 * 播放线路的分组。{@code SourceCatalog.PlayLine.group} 存的就是这里的值；
 * 它会写进 PlayHistory 的 sources.json，所以数值一旦发布不能改，只能追加。
 * <p>
 * 加新网盘时：在这里加常量、更新 {@link #isDisk}、{@code FilmMatcher.groupOf}、
 * {@code PickerStyle.tabForGroup / groupForTab}，再无别处。
 */
final class LineGroup {
    /** 直连地址，播放器直接拉流。 */
    static final int DIRECT = 0;
    /** 夸克网盘分享，需先转存到用户自己的网盘。 */
    static final int QUARK = 1;
    /** 百度网盘分享。 */
    static final int BAIDU = 2;
    /** 迅雷网盘。不走夸克转存，选中后仍由源自己解析播放地址。 */
    static final int XUNLEI = 3;

    private LineGroup() {
    }

    /** 需要经网盘转存/授权才能播放的分组。 */
    static boolean isDisk(int group) {
        return group == QUARK || group == BAIDU;
    }

    static String name(int group) {
        switch (group) {
            case DIRECT:
                return "直连";
            case QUARK:
                return "夸克";
            case BAIDU:
                return "百度";
            case XUNLEI:
                return "迅雷";
            default:
                return "未知";
        }
    }
}
