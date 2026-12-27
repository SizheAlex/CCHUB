package com.nextv.launcher;

import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 播放流程对界面的全部要求。{@link PlaybackController}、{@link ProbeFlow}、{@link DiskFlow} 只经这个接口碰 UI，
 * 真机上由 {@link LauncherScreen} 实现，纯 JVM 单测里用记录型的桩实现，播放状态机因此可以脱离 View 跑。
 * <p>
 * 这里的方法就是控制器原来直接调的那些，只是声明出来；{@code LauncherScreen} 不改任何实现。
 */
interface PlayScreen {

    // ---- 播放页开关与内容 ----

    void showPlay(String title);

    /** 详情页用的年份、地区、导演、演员、集数和海报。 */
    void showFilm(LauncherContent.Card card);

    /** 打开播放源列表，停在那里等用户选。 */
    void openSourceList();

    /** @return 播放页是从搜索结果进来的，关掉后回到搜索 */
    boolean hidePlay();

    boolean playVisible();

    String playTitle();

    void showPlayLines(SourceCatalog.PlayLine[] lines, boolean done);

    void reloadSaved();

    void setPlayMessage(String message);

    void setPlayChecking(boolean checking);

    void hidePlayChrome();

    // ---- 光标与选择 ----

    void focusPlayLine(SourceCatalog.PlayLine line);

    void focusPlayEpisode(int index);

    SourceCatalog.PlayLine playSelection();

    SourceCatalog.Episode playEpisode();

    int playEpisodeIndex();

    /** 用户在播放页按了确认键：返回 true 表示被列表/星标/换源这类操作消费掉了。 */
    boolean confirmPlay();

    boolean takeListOpened();

    boolean takeSourceSwitch();

    boolean takeStar();

    /** 刚才的确认是不是「要播放」：播放按钮、确认某个地址或某一集。追更、占位、排序都不算。 */
    boolean takePlayRequest();

    /** 「播放源选择」面板开着就关掉，返回是否关了。 */
    boolean closePlayPanel();

    /** 用户在「播放源选择」里选定的分类（LineGroup），没选是 -1，交给播放器自己寻源。 */
    int playSourceGroup();

    /**
     * CCHub：用已选的豆瓣「去哪儿看」跳转电视 App。
     * @return true 已跳转；false 尚未选择或打不开
     */
    boolean playChosenWatch();

    /** 豆瓣是否扫到过至少一个可看平台。 */
    boolean hasWatchSources();

    /** 用户是否已经在侧栏选定过可看平台。 */
    boolean hasChosenWatch();

    /** 已选平台显示名；未选为空串。 */
    String chosenWatchTitle();

    /** 豆瓣「去哪儿看」是否已扫完（无论有没有平台）。 */
    boolean watchScanDone();

    /** VVPlay lines 是否已扫完（未装 VVPlay 时在跳过扫源后也为 true）。 */
    boolean playLinesDone();

    /** 侧栏是否已有至少一条 VVPlay 网络源。 */
    boolean hasNetworkSources();

    /** 用户是否在侧栏明确选了网络源（此时按播放走 VVPlay，而不是豆瓣导流）。 */
    boolean preferNetworkSource();

    /** 侧栏已选中的 VVPlay 网络源；没选过返回 null。扫源未完成时也可返回已出现的那一条。 */
    PlayHistory.Source preferredNetworkLine();

    /**
     * CCHub：豆瓣「去哪儿看」扫完后再跑 {@code next}（通常是 VVPlay lines）。
     * 非 CCHub 或豆瓣已结束时立刻执行。
     */
    void runAfterWatchScan(Runnable next);

    // ---- 正在播什么 ----

    void notePlaying(SourceCatalog.Episode item);

    void clearPlaying();

    boolean isPlaying(SourceCatalog.Episode item);

    int playingEpisodeIndex();

    String playingEpisodeName();

    long playPosition();

    /** 解码器已经给出画面格式。还没有时，黑屏不能当成已经在播。 */
    boolean playHasPicture();

    void noteSourceConnected();

    void noteSourceFailed(boolean playbackStopped);

    /** 切回直连分组；返回 true 表示确实切了。 */
    boolean showDirectGroup();

    // ---- 播放器窗口与资源 ----

    ViewGroup playWindow();

    ViewGroup probeWindow();

    /** 网盘授权二维码挂在哪个容器上。 */
    FrameLayout authHost();

    String landscapeCover(String id);
}
