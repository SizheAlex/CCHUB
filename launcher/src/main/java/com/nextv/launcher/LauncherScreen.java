package com.nextv.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 1920×1080 launcher frame. Owns the page-level state (which section/card is
 * shown, search, shelf, playback) and delegates each visual region to its own
 * helper: {@link MenuColumn}, {@link CardRail}, {@link QuickPanel},
 * {@link ShelfDetail}, {@link BackdropLayer} and {@link StatusBar}.
 */
final class LauncherScreen extends FrameLayout implements PlayScreen {
    private static final long SETTLED_MS = 150L;

    static final Interpolator MOTION = new PathInterpolator(0.16f, 0.84f, 0.2f, 1f);
    /** 横向/列表换焦：起步稍缓，中段把一缩一放送清楚，收尾贴住目标。 */
    static final Interpolator ROW_MOTION = new PathInterpolator(0.22f, 0.0f, 0.16f, 1f);
    static final Interpolator ROW_CHAIN = new PathInterpolator(0.18f, 0.0f, 0.22f, 1f);
    static final long ROW_MS = 300L;
    /** 连按或长按时缩短行程，接上一段还没走完的位移。 */
    static final long ROW_CHAIN_MS = 180L;

    final Fonts fonts = new Fonts(getContext());

    final MenuColumn menu = new MenuColumn(this, fonts);
    final CardRail rail = new CardRail(this, fonts);
    final QuickPanel quick = new QuickPanel(this, fonts);
    final ShelfDetail shelf = new ShelfDetail(this, fonts);
    final BackdropLayer backdrop = new BackdropLayer(this);
    final StatusBar status = new StatusBar(this, fonts);

    int shownSection = -1;
    int shownCard = -1;
    boolean chromeReady;
    private boolean reloadWaiting;
    private int reloadSectionIndex;
    private int reloadCardIndex;
    final Runnable reloadRunner = new Runnable() {
        @Override
        public void run() {
            if (!reloadWaiting || menu.isAnimating() || menu.menuHeld || rail.isAnimating()) {
                return;
            }
            reloadWaiting = false;
            if (reloadSectionIndex != shownSection) {
                return;
            }
            shownCard = reloadCardIndex;
            rail.showSection(LauncherContent.sections()[reloadSectionIndex], reloadCardIndex, false, 0);
        }
    };
    SectionChange sectionChange;
    View leftScrim;
    private View floatShade;
    private boolean floatShadeOn;
    private Bitmap homeWallpaper;
    private boolean wallpaperOn;
    private WallpaperView wallpaperView;
    private boolean wallpaperFading;
    private BackdropVideo video;
    private String videoPath;
    private Bitmap videoStill;
    private String stillPath;
    private boolean stillLoading;
    private boolean stillCopying;
    private boolean videoActive;
    // 旧电视上提交绘制后，系统合成器还可能显示几帧旧窗口。快速返回时撤销这次释放。
    private static final long COVER_COMPOSE_MS = 80L;
    private boolean stopAfterDraw;
    private final Runnable stopCoveredVideo = () -> {
        if (pausesBackdropVideo()) {
            video.play(null, wallpaperView);
        }
    };
    private FrameLayout chromeHost;
    private boolean placingChrome;
    private BackgroundBoard backgroundBoard;
    private BackgroundBoard.Listener backgroundListener;
    private WatchSourceBoard sourceBoard;
    private SettingsBoard settingsBoard;
    private static final long IDLE_FADE_OUT_MS = 800L;
    private static final long IDLE_FADE_IN_MS = 300L;
    private float chromeAlpha = 1f;
    private ValueAnimator idleAnimator;
    private static final int PLAY_FROM_LAUNCHER = 0;
    private static final int PLAY_FROM_SHELF = 1;
    private static final int PLAY_FROM_SEARCH = 2;
    private static final int PLAY_FROM_CATALOG = 3;
    private int playFrom = PLAY_FROM_LAUNCHER;
    private boolean menuBeforePlay;
    private PlayPicker playPicker;
    private View playDim;
    private PlayPicker.GroupWatch playGroupWatch;
    private Runnable playFollowWatch;
    private PlayPicker.RelatedPick playRelatedPick;
    private FrameLayout probeHost;
    private SearchBoard searchBoard;
    private SearchBoard.Pick searchPick;
    private CatalogBoard catalogBoard;
    private CatalogBoard.Pick catalogPick;
    private SubscriptionBoard subscriptions;
    private SubscriptionBoard.Opened feedOpened;
    private SubscriptionBoard.SourceSaved sourceSaved;

    void setFeedOpened(SubscriptionBoard.Opened opened) {
        feedOpened = opened;
    }

    void setSourceSaved(SubscriptionBoard.SourceSaved saved) {
        sourceSaved = saved;
        if (subscriptions != null) {
            subscriptions.setSourceSaved(saved);
        }
    }

    interface SectionChange {
        void onSectionChanged(int section);
    }

    LauncherScreen(Context context) {
        super(context);
        setClipChildren(false);
        PosterLoader.useDiskCache(new java.io.File(context.getCacheDir(), "posters"));
    }

    void present(int sectionIndex, int cardIndex, long nowMillis, boolean animate, int direction, boolean horizontal) {
        present(sectionIndex, cardIndex, nowMillis, animate, direction, horizontal, false);
    }

    void present(int sectionIndex, int cardIndex, long nowMillis, boolean animate, int direction,
                 boolean horizontal, boolean repeat) {
        ensureChrome();
        status.setClock(nowMillis);
        boolean sectionChanged = sectionIndex != shownSection;
        boolean cardChanged = cardIndex != shownCard;
        if (sectionChanged) {
            menu.snapMenu(sectionIndex);
            rail.showSection(LauncherContent.sections()[sectionIndex], cardIndex, animate, direction);
        } else if (cardChanged) {
            rail.moveRow(cardIndex, animate, repeat);
        }
        shownSection = sectionIndex;
        shownCard = cardIndex;
        setContentDescription(LauncherContent.sections()[sectionIndex].zh);
    }

    void reloadSection(int sectionIndex, int cardIndex) {
        if (!chromeReady || sectionIndex != shownSection) {
            return;
        }
        reloadSectionIndex = sectionIndex;
        reloadCardIndex = cardIndex;
        reloadWaiting = true;
        if (menu.isAnimating() || menu.menuHeld || rail.isAnimating()) {
            return;
        }
        scheduleSettled();
    }

    /** 立刻用分区最新 cards 重建轨道（删除历史补位等，不等动画 settle）。 */
    void replaceSection(int sectionIndex, int cardIndex) {
        if (!chromeReady || sectionIndex != shownSection) {
            return;
        }
        removeCallbacks(reloadRunner);
        reloadWaiting = false;
        shownCard = cardIndex;
        rail.showSection(LauncherContent.sections()[sectionIndex], cardIndex, false, 0);
    }

    void scheduleSettled() {
        removeCallbacks(reloadRunner);
        if (!reloadWaiting || menu.isAnimating() || menu.menuHeld || rail.isAnimating()) {
            return;
        }
        postDelayed(reloadRunner, SETTLED_MS);
    }

    private boolean shelfLandscape;

    boolean shelfOpen() {
        return shelf.shelfOpen();
    }

    boolean railAnimating() {
        return rail.isAnimating();
    }

    void setShelfLandscape(boolean landscape) {
        shelfLandscape = landscape;
    }

    boolean shelfLandscape() {
        return shelfLandscape;
    }

    FrameLayout cardHost() {
        return rail.cardHost();
    }

    FrameLayout chromeHost() {
        return chromeHost;
    }

    float menuFocus() {
        return menu.menuFocus();
    }

    float columnReveal() {
        return quick.columnReveal();
    }

    void setClock(long nowMillis) {
        status.setClock(nowMillis);
    }

    void setSectionChange(SectionChange listener) {
        sectionChange = listener;
    }

    void pressMenu(int direction, boolean repeat) {
        ensureChrome();
        menu.press(direction, repeat);
    }

    void releaseMenu() {
        menu.release();
    }

    boolean isQuickOpen() {
        return quick.isOpen();
    }

    boolean isBackgroundSelected() {
        return quick.isBackgroundSelected();
    }

    boolean isSettingsSelected() {
        return quick.isSettingsSelected();
    }

    void setBackgroundRow() {
        quick.setBackgroundRow();
    }

    void setBackgroundListener(BackgroundBoard.Listener listener) {
        backgroundListener = listener;
        if (backgroundBoard != null) {
            backgroundBoard.setListener(listener);
        }
    }

    void showBackgroundBoard() {
        ensureChrome();
        if (backgroundBoard == null) {
            backgroundBoard = new BackgroundBoard(this, fonts);
            backgroundBoard.setListener(backgroundListener);
        }
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        status.setClockVisible(false);
        backgroundBoard.open();
        syncCoveredBackdrop();
    }

    void hideBackgroundBoard() {
        if (backgroundBoard == null || !backgroundBoard.isOpen()) {
            return;
        }
        backgroundBoard.close();
        menu.setMenuVisible(true);
        rail.setHostVisibility(VISIBLE);
        status.setClockVisible(true);
        syncCoveredBackdrop();
    }

    boolean isBackgroundBoardOpen() {
        return backgroundBoard != null && backgroundBoard.isOpen();
    }

    void showSettingsBoard() {
        ensureChrome();
        if (settingsBoard == null) {
            settingsBoard = new SettingsBoard(this, fonts);
        }
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        status.setClockVisible(false);
        settingsBoard.open();
        syncCoveredBackdrop();
    }

    void hideSettingsBoard() {
        if (settingsBoard == null || !settingsBoard.isOpen()) {
            return;
        }
        settingsBoard.close();
        menu.setMenuVisible(true);
        rail.setHostVisibility(VISIBLE);
        status.setClockVisible(true);
        syncCoveredBackdrop();
    }

    boolean isSettingsBoardOpen() {
        return settingsBoard != null && settingsBoard.isOpen();
    }

    void refreshSettingsBoard() {
        if (settingsBoard != null) {
            settingsBoard.refresh();
        }
    }

    /** @return false 时调用方关掉系统设置 */
    boolean onSettingsKey(int keyCode, int repeat) {
        return settingsBoard != null && settingsBoard.onKey(keyCode, repeat);
    }

    void showSourceBoard() {
        ensureChrome();
        if (sourceBoard == null) {
            sourceBoard = new WatchSourceBoard(this, fonts);
        }
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        status.setClockVisible(false);
        sourceBoard.open();
    }

    void hideSourceBoard() {
        if (sourceBoard == null || !sourceBoard.isOpen()) {
            return;
        }
        sourceBoard.close();
        menu.setMenuVisible(true);
        rail.setHostVisibility(VISIBLE);
        status.setClockVisible(true);
    }

    boolean isSourceBoardOpen() {
        return sourceBoard != null && sourceBoard.isOpen();
    }

    /** @return false 时调用方关掉播放源优先级面板 */
    boolean onSourceKey(int keyCode, int repeat) {
        return sourceBoard != null && sourceBoard.onKey(keyCode, repeat);
    }

    /** @return false 时调用方关掉背景面板 */
    boolean onBackgroundKey(int keyCode, int repeat) {
        return backgroundBoard != null && backgroundBoard.onKey(keyCode, repeat);
    }

    void toggleQuickPanel() {
        ensureChrome();
        quick.toggle();
    }

    void closeQuickPanel() {
        quick.close();
    }

    void pressQuick(int direction, boolean repeat) {
        quick.press(direction, repeat);
    }

    void releaseQuick() {
        quick.release();
    }

    private void ensureChrome() {
        if (chromeReady) {
            return;
        }
        setBackgroundColor(Color.TRANSPARENT);
        video = new BackdropVideo(getContext());
        video.setListener(new BackdropVideo.Listener() {
            @Override
            public void onVideoLive(boolean live) {
                syncVideoHole();
                syncWallpaperView();
                if (live) {
                    captureVideoStill();
                }
                invalidate();
            }
        });
        addView(video.view(), new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        wallpaperView = new WallpaperView(getContext());
        addView(wallpaperView, new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        chromeHost = new FrameLayout(getContext());
        chromeHost.setClipChildren(false);
        addView(chromeHost, new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        placingChrome = true;
        floatShade = ShadeView.leftRight(getContext(), 0x99000000, 0x40000000, Color.TRANSPARENT);
        floatShade.setLayerType(LAYER_TYPE_HARDWARE, null);
        floatShade.setVisibility(floatShadeOn ? VISIBLE : GONE);
        addView(floatShade, new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        leftScrim = ShadeView.leftRight(getContext(), 0x99000000, Color.TRANSPARENT);
        leftScrim.setLayerType(LAYER_TYPE_HARDWARE, null);
        addView(leftScrim, new LayoutParams(452, DesignScaleLayout.DESIGN_HEIGHT));
        applyWallpaper(true);

        rail.attach();
        menu.attach();
        shelf.ensureShelf();
        status.addStatus();
        placingChrome = false;
        quick.attachScrim();
        quick.addQuickPanel();
        chromeReady = true;
        rail.prepareFirstSwitch();
    }

    @Override
    public void addView(View child, int index, android.view.ViewGroup.LayoutParams params) {
        if (placingChrome && chromeHost != null && child != chromeHost) {
            if (index < 0) {
                chromeHost.addView(child, params);
            } else {
                chromeHost.addView(child, index, params);
            }
            return;
        }
        super.addView(child, index, params);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        rail.prepareFirstSwitch();
    }

    void setSearchPick(SearchBoard.Pick pick) {
        searchPick = pick;
        if (searchBoard != null) {
            searchBoard.setPick(pick);
        }
    }

    void setCatalogPick(CatalogBoard.Pick pick) {
        catalogPick = pick;
        if (catalogBoard != null) {
            catalogBoard.setPick(pick);
        }
    }

    void showSearch() {
        ensureChrome();
        if (searchBoard == null) {
            searchBoard = new SearchBoard(getContext());
            addView(searchBoard, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        if (searchPick != null) {
            searchBoard.setPick(searchPick);
        }
        if (searchBoard.getVisibility() != VISIBLE) {
            searchBoard.open();
        }
        raiseSearch();
        syncCoveredBackdrop();
    }

    void hideSearch() {
        if (searchBoard != null) {
            searchBoard.close();
        }
        rail.setHostVisibility(VISIBLE);
        if (chromeReady) {
            menu.setMenuVisible(true);
            syncColumnScrim();
            status.setStatusVisible(true);
        }
        backdrop.clearBackdrop();
        syncCoveredBackdrop();
    }

    boolean isSearchOpen() {
        return searchBoard != null && searchBoard.isOpen();
    }

    boolean onSearchKey(int keyCode, int repeat) {
        return searchBoard != null && searchBoard.onKey(keyCode, repeat);
    }

    void showCatalog() {
        ensureChrome();
        if (catalogBoard == null) {
            catalogBoard = new CatalogBoard(getContext());
            addView(catalogBoard, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        if (catalogPick != null) {
            catalogBoard.setPick(catalogPick);
        }
        if (!catalogBoard.isOpen()) {
            catalogBoard.open();
        }
        raiseCatalog();
        syncCoveredBackdrop();
    }

    void hideCatalog() {
        if (catalogBoard != null) {
            catalogBoard.close();
        }
        rail.setHostVisibility(VISIBLE);
        if (chromeReady) {
            menu.setMenuVisible(true);
            syncColumnScrim();
            status.setStatusVisible(true);
        }
        backdrop.clearBackdrop();
        syncCoveredBackdrop();
    }

    boolean isCatalogOpen() {
        return catalogBoard != null && catalogBoard.isOpen();
    }

    boolean onCatalogKey(int keyCode, int repeat) {
        return catalogBoard != null && catalogBoard.onKey(keyCode, repeat);
    }

    void raiseCatalog() {
        if (catalogBoard == null || !catalogBoard.isOpen()) {
            return;
        }
        catalogBoard.bringToFront();
        menu.setMenuVisible(false);
        leftScrim.setAlpha(0f);
        status.setStatusVisible(false);
        rail.setHostVisibility(GONE);
        syncCoveredBackdrop();
    }

    void raiseSearch() {
        if (searchBoard == null || searchBoard.getVisibility() != VISIBLE) {
            return;
        }
        searchBoard.bringToFront();
        menu.setMenuVisible(false);
        leftScrim.setAlpha(0f);
        status.setStatusVisible(false);
        rail.setHostVisibility(GONE);
        syncCoveredBackdrop();
    }

    void showShelf(int index) {
        ensureChrome();
        shelf.showShelf(index);
        syncCoveredBackdrop();
    }

    void showNamedShelf(String title) {
        ensureChrome();
        rail.setHostVisibility(VISIBLE);
        shelf.showNamed(title);
        syncCoveredBackdrop();
    }

    void closeSubscriptionBoard() {
        if (subscriptions != null) {
            subscriptions.close();
        }
    }

    void showSubscriptions() {
        ensureChrome();
        if (subscriptions == null) {
            subscriptions = new SubscriptionBoard(this, fonts);
            subscriptions.setOpened(new SubscriptionBoard.Opened() {
                @Override
                public void onOpen(String name, String url) {
                    if (feedOpened != null) {
                        feedOpened.onOpen(name, url);
                    }
                }
            });
            subscriptions.setSourceSaved(new SubscriptionBoard.SourceSaved() {
                @Override
                public void onSourceSaved(String url) {
                    if (sourceSaved != null) {
                        sourceSaved.onSourceSaved(url);
                    }
                }
            });
        }
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        status.setClockVisible(false);
        subscriptions.open();
        syncCoveredBackdrop();
    }

    void hideSubscriptions() {
        if (subscriptions != null) {
            subscriptions.close();
        }
        if (!chromeReady || shelfOpen()) {
            syncCoveredBackdrop();
            return;
        }
        LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards =
                LauncherContent.subscriptionHome(getContext());
        menu.setMenuVisible(true);
        rail.setHostVisibility(VISIBLE);
        status.setClockVisible(true);
        if (shownSection == LauncherContent.SUBSCRIPTION) {
            reloadSection(shownSection, shownCard);
        }
        syncCoveredBackdrop();
    }

    /** 订阅封面画好了：还停在影视仓首页就换上带封面的卡片。 */
    void refreshSubscriptionBoard() {
        if (subscriptions != null && subscriptions.isOpen()) {
            subscriptions.refreshCovers();
        }
    }

    void refreshSubscriptionCovers() {
        if (!chromeReady || shelfOpen() || isSubscriptionOpen()) {
            refreshSubscriptionBoard();
            return;
        }
        LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards =
                LauncherContent.subscriptionHome(getContext());
        if (shownSection == LauncherContent.SUBSCRIPTION) {
            reloadSection(shownSection, shownCard);
        }
    }

    boolean isSubscriptionOpen() {
        return subscriptions != null && subscriptions.isOpen();
    }

    /** @return false 时调用方关掉订阅列表 */
    boolean onSubscriptionKey(int keyCode) {
        return subscriptions != null && subscriptions.onKey(keyCode);
    }

    void moveShelf(int index) {
        shelf.moveShelf(index);
    }

    void hideShelf() {
        shelfLandscape = false;
        shelf.hideShelf();
        syncCoveredBackdrop();
    }

    @Override
    public void setPlayChecking(boolean checking) {
        shelf.setPlayChecking(checking);
    }

    void showShelfInfo(LauncherContent.Card card) {
        shelf.showShelfInfo(card);
    }

    void holdBackdrop() {
        backdrop.holdBackdrop();
    }

    @Override
    public String landscapeCover(String id) {
        return backdrop.landscapeCover(id);
    }

    void showBackdrop(String id, String[] urls) {
        backdrop.showBackdrop(id, urls);
    }

    TextView label(String text, int sizePx, Typeface typeface, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sizePx);
        view.setIncludeFontPadding(false);
        view.setSingleLine(true);
        return view;
    }

    static LayoutParams params(int x, int y, int width, int height) {
        LayoutParams layout = new LayoutParams(width, height);
        layout.leftMargin = x;
        layout.topMargin = y;
        return layout;
    }

    static float lerp(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    /** 打开时铺背景（图片或视频）并收起半透明遮罩；关闭时只留遮罩。 */
    void applyWallpaper(boolean on) {
        wallpaperOn = on;
        syncColumnScrim();
        syncShade();
        syncVideo();
        invalidate();
    }

    boolean wallpaperOn() {
        return wallpaperOn;
    }

    /** 背景视频的本地路径；null 表示用背景图。 */
    void setBackdropVideo(String path) {
        if (path == null ? videoPath == null : path.equals(videoPath)) {
            return;
        }
        videoPath = path;
        stillPath = null;
        if (videoStill != null) {
            wallpaperView.setPicture(null);
            PosterFace.recycle(videoStill);
            videoStill = null;
        }
        applyWallpaper(wallpaperOn);
    }

    /** 界面在前台时才播背景视频，离开就释放解码器。 */
    void setVideoActive(boolean active) {
        videoActive = active;
        syncVideo();
    }

    /**
     * 空闲时收起整个界面（栏目、卡片、时钟、渐变遮罩），只留背景图或背景视频。
     * 不动各个子 View 自己的 alpha（菜单、快捷面板都在用），只在绘制时统一乘一个系数。
     */
    void setIdle(boolean idle) {
        float to = idle ? 0f : 1f;
        if (idleAnimator != null) {
            idleAnimator.cancel();
            idleAnimator = null;
        }
        if (chromeAlpha == to) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(chromeAlpha, to);
        animator.setDuration(idle ? IDLE_FADE_OUT_MS : IDLE_FADE_IN_MS);
        animator.setInterpolator(MOTION);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                chromeAlpha = (float) animation.getAnimatedValue();
                applyChromeAlpha();
            }
        });
        idleAnimator = animator;
        applyChromeAlpha();
        animator.start();
    }

    private void applyChromeAlpha() {
        if (chromeHost == null) {
            return;
        }
        if (chromeAlpha <= 0f || coversHome()) {
            chromeHost.setAlpha(chromeAlpha <= 0f ? 0f : chromeHost.getAlpha());
            chromeHost.setVisibility(INVISIBLE);
            chromeHost.setLayerType(LAYER_TYPE_NONE, null);
            return;
        }
        chromeHost.setVisibility(VISIBLE);
        chromeHost.setAlpha(chromeAlpha);
        int layer = chromeAlpha < 1f ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
        if (chromeHost.getLayerType() != layer) {
            chromeHost.setLayerType(layer, null);
        }
    }

    boolean isIdle() {
        return chromeAlpha < 1f;
    }

    /** 视频背景的静帧：视频还没播起来（开机、刚切回来）时先铺它，不露黑。 */
    private void loadStill() {
        final String path = videoPath;
        if (path == null || stillLoading || path.equals(stillPath)) {
            return;
        }
        stillLoading = true;
        Tasks.io("backdrop-still", () -> {
            Bitmap still = VideoStill.load(path);
            post(() -> {
                stillLoading = false;
                if (path.equals(videoPath)) {
                    stillPath = path;
                    videoStill = still;
                    if (still != null) {
                        homeWallpaper = null;
                    }
                } else {
                    PosterFace.recycle(still);
                }
                // 取帧期间页面、视频或前台状态都可能已改变，按当前状态决定是否起播。
                syncVideo();
            });
        });
    }

    private void syncVideo() {
        if (video == null) {
            return;
        }
        boolean enabled = wallpaperOn && videoActive && videoPath != null;
        boolean covered = pausesBackdropVideo();
        removeCallbacks(stopCoveredVideo);
        // SurfaceView 的隐藏会立即移除独立图层，但新页面要到下一次绘制才盖住透明窗口。
        // 先让新页面提交画面，避免菜单下方短暂露出系统桌面或黑底。
        stopAfterDraw = enabled && covered && video.view().getVisibility() == VISIBLE;
        if (stopAfterDraw) {
            invalidate();
        } else {
            boolean show = enabled && !covered && !playHasPicture();
            if (show) {
                loadStill();
            }
            // 首次从文件取帧结束后才启动播放器，避免在硬件上同时占用两路解码器。
            video.play(show && videoPath.equals(stillPath) ? videoPath : null, wallpaperView);
        }
        syncVideoHole();
        syncWallpaperView();
    }

    private void syncWallpaperView() {
        if (wallpaperView == null) {
            return;
        }
        boolean show = wallpaperOn && !coversWallpaper();
        boolean live = video != null && video.live();
        if (show && live && wallpaperView.getVisibility() == VISIBLE) {
            fadeWallpaperOut();
            return;
        }
        if (!show || live) {
            wallpaperFading = false;
            wallpaperView.animate().cancel();
            wallpaperView.setAlpha(1f);
            wallpaperView.setVisibility(INVISIBLE);
            return;
        }
        wallpaperFading = false;
        wallpaperView.animate().cancel();
        wallpaperView.setAlpha(1f);
        // 封面还在准备时不把内置图片当成视频的第一帧。正常返回首页直接复用 videoStill。
        if (videoPath != null && !videoPath.equals(stillPath)) {
            return;
        }
        if (videoStill == null && homeWallpaper == null) {
            homeWallpaper = BitmapFactory.decodeResource(getResources(), R.drawable.bg_home);
        }
        wallpaperView.showPicture(videoStill != null ? videoStill : homeWallpaper);
    }

    /** 视频首帧已经在底下，静帧再淡出，避免中间露黑。 */
    private void fadeWallpaperOut() {
        if (wallpaperFading) {
            return;
        }
        wallpaperFading = true;
        wallpaperView.animate().cancel();
        wallpaperView.animate().alpha(0f).setDuration(600L).setInterpolator(MOTION)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        wallpaperFading = false;
                        if (video != null && video.live() && !pausesBackdropVideo()) {
                            wallpaperView.setVisibility(INVISIBLE);
                            wallpaperView.setAlpha(1f);
                        }
                    }
                }).start();
    }

    private boolean coversHome() {
        boolean playCovering = playPageOpen() && (playDim == null || playDim.getVisibility() != VISIBLE);
        return playCovering || isCatalogOpen() || isSearchOpen();
    }

    /** 文件取帧失败但视频层可读时，再从正在播放的画面补一张封面。 */
    private void captureVideoStill() {
        if (stillCopying || videoStill != null || videoPath == null || !videoPath.equals(stillPath)
                || video == null || !video.canCapture()) {
            return;
        }
        SurfaceView surface = video.view();
        if (surface.getWidth() <= 0 || surface.getHeight() <= 0) {
            return;
        }
        stillCopying = true;
        final String path = videoPath;
        float scale = Math.min(1f, Math.min(DesignScaleLayout.DESIGN_WIDTH / (float) surface.getWidth(),
                DesignScaleLayout.DESIGN_HEIGHT / (float) surface.getHeight()));
        final Bitmap copy = Bitmap.createBitmap(Math.round(surface.getWidth() * scale),
                Math.round(surface.getHeight() * scale), Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, copy, result -> {
                if (result != PixelCopy.SUCCESS || !path.equals(videoPath) || !VideoStill.hasPicture(copy)) {
                    stillCopying = false;
                    copy.recycle();
                    if (!path.equals(videoPath)) {
                        captureVideoStill();
                    }
                    return;
                }
                Tasks.io("backdrop-still-save", () -> {
                    VideoStill.save(path, copy);
                    post(() -> {
                        stillCopying = false;
                        if (!path.equals(videoPath) || videoStill != null) {
                            copy.recycle();
                            captureVideoStill();
                            return;
                        }
                        videoStill = copy;
                        syncWallpaperView();
                    });
                });
            }, getHandler());
        } catch (IllegalArgumentException error) {
            stillCopying = false;
            copy.recycle();
            Notice.warn(Notice.ART, "backdrop still copy", error);
        }
    }

    /** 架子、片库、搜索、订阅和播放页已经铺满画面，底下的壁纸和视频不用再画。 */
    private boolean coversWallpaper() {
        return coversHome() || (shelfOpen() && backdrop.covering()) || isSubscriptionOpen()
                || isSettingsBoardOpen();
    }

    /** 背景面板底下还要留静帧，打开时先停掉视频解码，避免和列表翻滚抢资源。 */
    private boolean pausesBackdropVideo() {
        return coversWallpaper() || isBackgroundBoardOpen();
    }

    void syncCoveredBackdrop() {
        syncVideo();
        applyChromeAlpha();
        invalidate();
    }

    private void syncVideoHole() {
        if (!(getParent() instanceof DesignScaleLayout)) {
            return;
        }
        boolean hole = video != null && video.live() && wallpaperOn && videoPath != null && !pausesBackdropVideo();
        ((DesignScaleLayout) getParent()).setVideoHole(hole);
    }

    /** 浮在别的画面上时，左深右浅压暗底下，让栏目文字看得清。 */
    void setFloatShade(boolean on) {
        floatShadeOn = on;
        syncShade();
    }

    /** 视频背景明暗不定（云层、雪地很亮），同样压一层渐变。 */
    private void syncShade() {
        if (floatShade != null) {
            boolean videoShown = wallpaperOn && videoPath != null;
            floatShade.setVisibility(floatShadeOn || videoShown ? VISIBLE : GONE);
        }
    }

    void syncColumnScrim() {
        if (leftScrim != null) {
            leftScrim.setAlpha(wallpaperOn ? 0f : columnReveal());
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        canvas.save();
        canvas.clipRect(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT);
        super.dispatchDraw(canvas);
        canvas.restore();
        if (stopAfterDraw) {
            stopAfterDraw = false;
            postOnAnimationDelayed(stopCoveredVideo, COVER_COMPOSE_MS);
        }
    }

    @Override
    public void showFilm(LauncherContent.Card card) {
        if (playPicker != null) {
            playPicker.showFilm(card);
        }
    }

    public void showPlay(String title) {
        ensureChrome();
        // 详情页里再打开一部推荐片时，返回路径仍按第一次进来的入口算。
        if (!playVisible()) {
            if (isCatalogOpen()) {
                playFrom = PLAY_FROM_CATALOG;
                catalogBoard.noteCoveredByPlayback();
            } else if (isSearchOpen()) {
                playFrom = PLAY_FROM_SEARCH;
                searchBoard.noteCoveredByPlayback();
            } else if (shelfOpen()) {
                playFrom = PLAY_FROM_SHELF;
            } else {
                playFrom = PLAY_FROM_LAUNCHER;
            }
        } else if (isCatalogOpen()) {
            catalogBoard.noteCoveredByPlayback();
        } else if (isSearchOpen()) {
            searchBoard.noteCoveredByPlayback();
        }
        if (playPicker == null) {
            playPicker = new PlayPicker(getContext(), fonts.regular, fonts.medium);
            addView(playPicker, new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        }
        playPicker.setGroupWatch(playGroupWatch);
        playPicker.setFollowWatch(playFollowWatch);
        playPicker.setRelatedPick(playRelatedPick);
        playPicker.reset(title);
        playPicker.setVisibility(VISIBLE);
        playPicker.bringToFront();
        menuBeforePlay = menu.menuVisible();
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        shelf.showShelfInfo(null);
        shelf.coverChrome();
        backdrop.holdBackdrop();
        backdrop.ensureBackdrop();
        backdrop.fadeBackdrop(null);
        status.setStatusVisible(false);
        raisePlayChrome();
        syncCoveredBackdrop();
    }

    @Override
    public void openSourceList() {
        if (playPicker != null) {
            playPicker.openForChoice();
        }
        syncCoveredBackdrop();
    }

    /**
     * Home 键压在自家播放上：首页浮在仍在播放的画面上，画面压一层遮罩。
     * 关掉时首页收起，回到播放页。
     */
    void floatOverPlay(boolean on) {
        if (playPicker == null) {
            return;
        }
        if (on) {
            playFrom = PLAY_FROM_LAUNCHER;
            playPicker.hideChrome();
            playPicker.setTranslationZ(-2f);
            if (playDim == null) {
                playDim = new View(getContext());
                playDim.setBackgroundColor(0xB3000000);
                playDim.setTranslationZ(-1f);
                addView(playDim, params(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
            }
            playDim.setVisibility(VISIBLE);
            rail.setHostVisibility(VISIBLE);
            menu.setMenuVisible(true);
            syncColumnScrim();
            backdrop.clearBackdrop();
            status.setStatusVisible(true);
            syncCoveredBackdrop();
            return;
        }
        unfloatPlay();
        menu.setMenuVisible(false);
        rail.setHostVisibility(GONE);
        status.setStatusVisible(false);
        raisePlayChrome();
        playPicker.showChrome();
    }

    private void unfloatPlay() {
        if (playPicker != null) {
            playPicker.setTranslationZ(0f);
        }
        if (playDim != null) {
            playDim.setVisibility(GONE);
        }
    }

    @Override
    public boolean hidePlay() {
        unfloatPlay();
        if (playPicker != null) {
            playPicker.hideChrome();
            playPicker.hidePlaybackBar();
            playPicker.setFullscreen(false);
            playPicker.clearPlaying();
            playPicker.setVisibility(GONE);
        }
        syncCoveredBackdrop();
        int from = playFrom;
        playFrom = PLAY_FROM_LAUNCHER;
        if (from == PLAY_FROM_CATALOG && restoreCatalog()) {
            return true;
        }
        if (from == PLAY_FROM_SEARCH && restoreSearch()) {
            return true;
        }
        if (from == PLAY_FROM_SHELF || shelfOpen()) {
            menu.setMenuVisible(menuBeforePlay);
            shelf.restoreShelfSurface();
            syncCoveredBackdrop();
            return false;
        }
        rail.setHostVisibility(VISIBLE);
        menu.setMenuVisible(true);
        syncColumnScrim();
        backdrop.clearBackdrop();
        status.setStatusVisible(true);
        return false;
    }

    private boolean restoreCatalog() {
        if (catalogBoard == null || !catalogBoard.resumeAfterPlayback()) {
            return false;
        }
        rail.setHostVisibility(GONE);
        shelf.coverChrome();
        raiseCatalog();
        return true;
    }

    private boolean restoreSearch() {
        if (searchBoard == null || !searchBoard.resumeAfterPlayback()) {
            return false;
        }
        rail.setHostVisibility(GONE);
        shelf.coverChrome();
        raiseSearch();
        return true;
    }

    boolean playPageOpen() {
        return playPicker != null && playPicker.getVisibility() == VISIBLE;
    }

    void setPlayGroupWatch(PlayPicker.GroupWatch watch) {
        playGroupWatch = watch;
        if (playPicker != null) {
            playPicker.setGroupWatch(watch);
        }
    }

    void setPlayFollowWatch(Runnable watch) {
        playFollowWatch = watch;
        if (playPicker != null) {
            playPicker.setFollowWatch(watch);
        }
    }

    void setRelatedPick(PlayPicker.RelatedPick pick) {
        playRelatedPick = pick;
        if (playPicker != null) {
            playPicker.setRelatedPick(pick);
        }
    }

    @Override
    public void showPlayLines(SourceCatalog.PlayLine[] lines, boolean done) {
        if (playPicker != null && playPicker.getVisibility() == VISIBLE) {
            playPicker.setLines(lines, done);
        }
    }

    @Override
    public android.view.ViewGroup playWindow() {
        return playPicker == null ? null : (android.view.ViewGroup) playPicker.window();
    }

    @Override
    public SourceCatalog.PlayLine playSelection() {
        return playPicker == null ? null : playPicker.selection();
    }

    @Override
    public SourceCatalog.Episode playEpisode() {
        return playPicker == null ? null : playPicker.playEpisode();
    }

    @Override
    public boolean confirmPlay() {
        return playPicker != null && playPicker.confirm();
    }

    boolean sourcesOpen() {
        return playPicker != null && playPicker.sourcesOpen();
    }

    @Override
    public boolean takeListOpened() {
        return playPicker != null && playPicker.takeListOpened();
    }

    @Override
    public boolean takeSourceSwitch() {
        return playPicker != null && playPicker.takeSourceSwitch();
    }

    @Override
    public boolean takePlayRequest() {
        return playPicker != null && playPicker.takePlayRequest();
    }

    @Override
    public boolean closePlayPanel() {
        return playPicker != null && playPicker.closePanel();
    }

    boolean sourcePanelOpen() {
        return playPicker != null && playPicker.sourcePanelOpen();
    }

    /** 详情页返回键：焦点不在播放按钮时先退回去。 */
    boolean retreatPlayFocus() {
        return playPicker != null && playPicker.retreatToPlay();
    }

    @Override
    public int playSourceGroup() {
        return playPicker == null ? -1 : playPicker.sourceGroup();
    }

    @Override
    public boolean playChosenWatch() {
        return playPicker != null && playPicker.openChosenWatch();
    }

    @Override
    public boolean hasWatchSources() {
        return playPicker != null && playPicker.hasWatchSources();
    }

    @Override
    public boolean hasChosenWatch() {
        return playPicker != null && playPicker.chosenWatchSource() != null;
    }

    @Override
    public String chosenWatchTitle() {
        if (playPicker == null) {
            return "";
        }
        DoubanArt.WatchSource source = playPicker.chosenWatchSource();
        return source == null || source.title == null ? "" : source.title;
    }

    @Override
    public boolean watchScanDone() {
        return playPicker == null || playPicker.watchScanDone();
    }

    @Override
    public boolean playLinesDone() {
        return playPicker == null || playPicker.playLinesDone();
    }

    @Override
    public boolean hasNetworkSources() {
        return playPicker != null && playPicker.hasNetworkSources();
    }

    @Override
    public boolean preferNetworkSource() {
        return playPicker != null && playPicker.preferNetworkSource();
    }

    @Override
    public PlayHistory.Source preferredNetworkLine() {
        return playPicker == null ? null : playPicker.preferredNetworkLine();
    }

    @Override
    public void runAfterWatchScan(Runnable next) {
        if (playPicker == null) {
            if (next != null) {
                next.run();
            }
            return;
        }
        playPicker.runAfterWatchScan(next);
    }

    @Override
    public boolean takeStar() {
        return playPicker != null && playPicker.takeStar();
    }

    @Override
    public void noteSourceConnected() {
        if (playPicker != null) {
            playPicker.noteSourceConnected();
        }
        syncCoveredBackdrop();
    }

    @Override
    public void noteSourceFailed(boolean playbackStopped) {
        if (playPicker != null) {
            playPicker.noteSourceFailed(playbackStopped);
        }
    }

    boolean closeSources() {
        return playPicker != null && playPicker.closeSources();
    }

    @Override
    public boolean showDirectGroup() {
        return playPicker != null && playPicker.showDirectGroup();
    }

    boolean playChromeVisible() {
        return playPicker != null && playPicker.chromeVisible();
    }

    void showPlayChrome() {
        if (playPicker != null) {
            playPicker.showChrome();
        }
        syncCoveredBackdrop();
    }

    @Override
    public void hidePlayChrome() {
        if (playPicker != null) {
            playPicker.hideChrome();
        }
        syncCoveredBackdrop();
    }

    boolean playNeedsQuark() {
        return playPicker != null && playPicker.needsQuark();
    }

    @Override
    public String playTitle() {
        return playPicker == null ? "" : playPicker.title();
    }

    @Override
    public void reloadSaved() {
        if (playPicker != null) {
            playPicker.reloadSaved();
        }
    }

    void movePlay(int keyCode) {
        if (playPicker != null) {
            playPicker.move(keyCode);
        }
    }

    void seekPlay(int direction, int repeat) {
        if (playPicker != null) {
            playPicker.seekBy(direction, repeat);
        }
    }

    void togglePlayPause() {
        if (playPicker != null) {
            playPicker.togglePlayback();
        }
    }

    @Override
    public void focusPlayLine(SourceCatalog.PlayLine line) {
        if (playPicker != null) {
            playPicker.focusLine(line);
        }
    }

    @Override
    public void focusPlayEpisode(int index) {
        if (playPicker != null) {
            playPicker.focusEpisode(index);
        }
    }

    @Override
    public int playEpisodeIndex() {
        return playPicker == null ? 0 : playPicker.episodeIndex();
    }

    @Override
    public int playingEpisodeIndex() {
        return playPicker == null ? -1 : playPicker.playingEpisodeIndex();
    }

    @Override
    public String playingEpisodeName() {
        return playPicker == null ? "" : playPicker.playingEpisodeName();
    }

    @Override
    public boolean playVisible() {
        return playPicker != null && playPicker.getVisibility() == VISIBLE;
    }

    @Override
    public boolean playHasPicture() {
        return SourceCatalog.hasPicture(playWindow());
    }

    @Override
    public long playPosition() {
        android.view.ViewGroup window = playWindow();
        return window == null ? 0L : SourceCatalog.position(window);
    }

    @Override
    public FrameLayout authHost() {
        return this;
    }

    @Override
    public android.view.ViewGroup probeWindow() {
        if (probeHost == null) {
            probeHost = new FrameLayout(getContext());
            probeHost.setAlpha(0.01f);
            addView(probeHost, params(0, 0, 8, 8));
        }
        return probeHost;
    }

    @Override
    public void notePlaying(SourceCatalog.Episode item) {
        if (playPicker != null) {
            playPicker.notePlaying(item);
        }
    }

    @Override
    public void clearPlaying() {
        if (playPicker != null) {
            playPicker.clearPlaying();
        }
    }

    @Override
    public boolean isPlaying(SourceCatalog.Episode item) {
        return playPicker != null && playPicker.isPlaying(item);
    }

    @Override
    public void setPlayMessage(String message) {
        if (playPicker != null) {
            playPicker.setMessage(message);
        }
    }

    private void raisePlayChrome() {
        if (playPicker != null) {
            playPicker.bringToFront();
        }
        shelf.raiseChrome();
        status.raise();
    }
}
