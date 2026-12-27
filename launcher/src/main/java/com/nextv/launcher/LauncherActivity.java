package com.nextv.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;

public final class LauncherActivity extends Activity {
    /** {@link HomeActivity} 转来的 Home 键：回首页。 */
    static final String EXTRA_HOME_KEY = "nextv.home_key";
    /** {@link HomeActivity} 判断出下面压着别的应用。 */
    static final String EXTRA_OVER_APP = "nextv.over_app";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LauncherScreen screen;
    private int section = LauncherContent.HISTORY;
    private int cardIndex;
    private int appsGeneration;
    private int shelfIndex;
    private int shelfGeneration;
    private String feedUrl;
    private String feedTitle;
    private int feedHomeCard;
    private int detailGeneration;
    private boolean openedCategory;
    /** 架子横滑停稳后再换背景和补详情，避免每按一次就淡入淡出整屏图。 */
    private boolean shelfDetailQuiet;
    private final Runnable shelfDetailWhenIdle = new Runnable() {
        @Override
        public void run() {
            if (!openedCategory || section != LauncherContent.SUBSCRIPTION) {
                return;
            }
            if (screen != null && screen.railAnimating()) {
                shelfDetailQuiet = false;
                handler.postDelayed(this, 32L);
                return;
            }
            if (!shelfDetailQuiet) {
                shelfDetailQuiet = true;
                handler.postDelayed(this, 640L);
                return;
            }
            shelfDetailQuiet = false;
            loadFocusedDetail();
        }
    };
    private PlaybackController controller;
    /** 历史轨道：确认键按下后等抬起再打开，长按则弹删除。 */
    private boolean historyConfirmArmed;
    private boolean historyConfirmLongPressed;
    private boolean packageWatchRegistered;
    /** 按 Home 叠在别的应用上：透明窗口下面就是那个应用，根层返回键把它让回前台。 */
    private boolean overApp;
    /** 自家正在播放时按 Home：首页浮在播放画面上，根层返回键回到播放。 */
    private boolean dockOverPlay;
    private static final long FADE_IN_MS = 260L;
    private static final long FADE_OUT_MS = 200L;
    /** 等不到窗口显示回调时的兜底。 */
    private static final long FADE_WAIT_MS = 250L;
    private boolean fadePending;
    private DesignScaleLayout root;
    /** 窗口整个被别的应用盖住过（onStop 之后还没回来）。 */
    private boolean hidden;
    /** 正在淡出回到下面的应用，期间不再接按键。 */
    private boolean leaving;
    private String historyStamp;
    private String followStamp;
    private final Runnable loadAppsLater = new Runnable() {
        @Override
        public void run() {
            loadApps();
        }
    };
    private final BroadcastReceiver packageWatch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            String action = intent.getAction();
            if (Intent.ACTION_PACKAGE_REMOVED.equals(action)
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                // 升级卸载阶段会先 REMOVED 再 ADDED，这里跳过，等 REPLACED/ADDED。
                return;
            }
            handler.removeCallbacks(loadAppsLater);
            handler.postDelayed(loadAppsLater, 400L);
        }
    };

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private static boolean isDirection(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    /** 我们自己处理的键。其它的（音量、静音、电源…）一律交给系统，别吞。 */
    /** 当前 Dock 正被别的应用整个盖住。Activity 被系统回收后仍要保留，Home 才能继续浮在那个应用上。 */
    private static volatile boolean covered;

    static boolean covered() {
        return covered;
    }

    @Override
    protected void onStart() {
        super.onStart();
        covered = false;
    }

    private static final long IDLE_MS = 60000L;
    /** 唤醒用的那一下按键（按下到抬起）整个吞掉，不让它顺带移动焦点。 */
    private boolean swallowWake;

    private final Runnable idleHide = new Runnable() {
        @Override
        public void run() {
            if (canIdle()) {
                screen.setIdle(true);
            } else {
                handler.postDelayed(this, IDLE_MS);
            }
        }
    };

    /** 只有停在首页本身、没有浮在别的画面上、也没开着任何面板时才收起界面。 */
    private boolean canIdle() {
        return !hidden && !leaving && !overApp && !dockOverPlay && hasWindowFocus() && atRoot();
    }

    /** 首页栏目列表本身，没有打开任何子页面或面板。 */
    private boolean atRoot() {
        return !controller.isOpen() && !openedCategory
                && !screen.isQuickOpen() && !screen.isBackgroundBoardOpen()
                && !screen.isSourceBoardOpen()
                && !screen.isSubscriptionOpen() && !screen.isSearchOpen()
                && !screen.isCatalogOpen() && !screen.shelfOpen();
    }

    private void restartIdle() {
        handler.removeCallbacks(idleHide);
        handler.postDelayed(idleHide, IDLE_MS);
    }

    private void wake() {
        screen.setIdle(false);
        restartIdle();
    }

    private static boolean ours(int keyCode) {
        return isConfirm(keyCode) || isDirection(keyCode)
                || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU;
    }

    private final Runnable clock = new Runnable() {
        @Override
        public void run() {
            screen.setClock(System.currentTimeMillis());
            handler.postDelayed(this, 30000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        try {
            Class.forName("me.jessyan.autosize.AutoSize")
                    .getMethod("cancelAdapt", Activity.class)
                    .invoke(null, this);
        } catch (Throwable ignored) {
        }
        super.onCreate(savedInstanceState);
        LauncherContent.init(this);
        TvHistoryCatcher.install(this);
        section = isHome(getIntent()) ? LauncherContent.HISTORY : LauncherContent.rememberedSection(this);
        Window window = getWindow();
        window.setFormat(PixelFormat.TRANSLUCENT);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        overApp = getIntent().getBooleanExtra(EXTRA_OVER_APP, false);
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        root = new DesignScaleLayout(this);
        screen = new LauncherScreen(this);
        FeedCover.onChanged(new Runnable() {
            @Override
            public void run() {
                if (!openedCategory) {
                    screen.refreshSubscriptionCovers();
                }
            }
        });
        screen.setFeedOpened(new SubscriptionBoard.Opened() {
            @Override
            public void onOpen(String name, String url) {
                openFeed(name, url);
            }
        });
        screen.setBackgroundListener(new BackgroundBoard.Listener() {
            @Override
            public void onBackdropChanged() {
                applyBackdrop();
                screen.setBackgroundRow();
            }
        });
        controller = new PlaybackController(this, screen, handler, refreshHistory);
        screen.setPlayFollowWatch(refreshFollow);
        screen.setSearchPick(new SearchBoard.Pick() {
            @Override
            public void onPick(LauncherContent.Card card) {
                openSearchFilm(card);
            }
        });
        screen.setCatalogPick(new CatalogBoard.Pick() {
            @Override
            public void onPick(LauncherContent.Card card) {
                openSearchFilm(card);
            }
        });
        screen.setRelatedPick(new PlayPicker.RelatedPick() {
            @Override
            public void onPick(LauncherContent.Card card) {
                openSearchFilm(card);
            }
        });
        screen.setSectionChange(new LauncherScreen.SectionChange() {
            @Override
            public void onSectionChanged(int next) {
                if (section == LauncherContent.HISTORY && next != LauncherContent.HISTORY && !dockOverPlay) {
                    controller.cancelProbe();
                }
                if (section == LauncherContent.SUBSCRIPTION && next != LauncherContent.SUBSCRIPTION) {
                    restoreRecommend();
                    screen.hideSearch();
                    screen.hideCatalog();
                }
                section = next;
                cardIndex = 0;
                openedCategory = false;
                LauncherContent.rememberSection(LauncherActivity.this, section);
                if (next == LauncherContent.FOLLOW) {
                    refreshFollow.run();
                }
            }
        });
        SourceCatalog.setDiskLoggedIn(new Runnable() {
            @Override
            public void run() {
                if (!controller.isOpen() || controller.isDiskArmed() || !screen.sourcesOpen() || !screen.playNeedsQuark()) {
                    return;
                }
                controller.choosePlay();
            }
        });
        screen.setPlayGroupWatch(new PlayPicker.GroupWatch() {
            @Override
            public void onGroup(int group) {
                if (!screen.playNeedsQuark() || !controller.isOpen()) {
                    return;
                }
                SourceCatalog.diskAuth(LauncherActivity.this, screen, false, new SourceCatalog.AuthListener() {
                    @Override
                    public void onReady() {
                    }

                    @Override
                    public void onCancel() {
                    }

                    @Override
                    public void onError(String message) {
                        Notice.alert(LauncherActivity.this, message);
                    }
                });
            }
        });
        root.addView(screen, new ViewGroup.LayoutParams(
                DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        render(false, 0, false);
        applyBackdrop();
        if (overApp) {
            hidden = true;
            fadeIn();
        }
        refreshHistory.run();
        refreshFollow.run();
        PlayFollow.refreshStatus(this, null, () -> {
            if (!isDestroyed()) {
                refreshFollow.run();
            }
        });
        showConfigRow();
        ensureKernel();
        registerPackageWatch();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_OVER_APP)) {
            boolean over = intent.getBooleanExtra(EXTRA_OVER_APP, false);
            // 自己正显示在最前面时，下面不可能压着别的应用。前台窗口的判断偶尔会被系统浮层带偏，不能信。
            if (!over || hidden) {
                overApp = over;
            }
        }
        if (isHome(intent) && !hidden && !overApp && !dockOverPlay && atRoot()) {
            // 已经停在首页栏目列表：再按 Home 进全屏动态壁纸；全屏时再按就回来。
            if (screen.isIdle()) {
                wake();
            } else {
                handler.removeCallbacks(idleHide);
                screen.setIdle(true);
            }
            applyBackdrop();
        } else if (isHome(intent)) {
            wake();
            goHome();
        } else {
            wake();
            applyBackdrop();
        }
        if ((overApp && hidden) || leaving) {
            fadeIn();
        }
    }

    /** 浮在应用上一律透明并压一层左深右浅的渐变；平时铺背景面板里选的图片或视频。 */
    private void applyBackdrop() {
        screen.setBackdropVideo(HomeBackdrop.playing(this));
        boolean on = !overApp;
        if (on != screen.wallpaperOn()) {
            screen.applyWallpaper(on);
        }
        screen.setFloatShade(overApp || dockOverPlay);
    }

    private static boolean isHome(Intent intent) {
        return intent != null && intent.getBooleanExtra(EXTRA_HOME_KEY, false);
    }

    /** 遥控器 Home 键：不论停在哪一层，都收起来回到首页第一张卡片。 */
    private void goHome() {
        clearHistoryConfirm();
        SourceCatalog.diskAuthDismiss();
        if (controller.isOpen()) {
            screen.closePlayPanel();
        } else {
            controller.cancelProbe();
        }
        if (screen.isQuickOpen()) {
            screen.closeQuickPanel();
        }
        if (screen.isSubscriptionOpen()) {
            screen.hideSubscriptions();
        }
        screen.hideBackgroundBoard();
        screen.hideSourceBoard();
        if (screen.isCatalogOpen()) {
            screen.hideCatalog();
        }
        if (screen.isSearchOpen()) {
            screen.hideSearch();
        }
        if (openedCategory) {
            restoreRecommend();
        }
        if (overApp) {
            // 下面是别的应用：详情页或自家播放都收掉，首页浮在那个应用上，返回键回到应用。
            if (dockOverPlay) {
                dockOverPlay = false;
                screen.floatOverPlay(false);
            }
            if (controller.isOpen()) {
                controller.close();
            }
        } else if (controller.isOpen() && !dockOverPlay) {
            dockOverPlay = true;
            screen.floatOverPlay(true);
        }
        screen.releaseMenu();
        section = LauncherContent.HISTORY;
        cardIndex = 0;
        openedCategory = false;
        LauncherContent.rememberSection(this, section);
        render(false, 0, false);
        applyBackdrop();
    }

    /**
     * 从后台被 Home 叫出来时淡入，避免整屏硬切。
     * 系统要等窗口切换就绪才真正显示，太早开播动画就看不到；先透明候着，等显示出来再淡入。
     */
    private void fadeIn() {
        leaving = false;
        root.animate().cancel();
        handler.removeCallbacks(startFade);
        if (!hidden) {
            startFade.run();
            return;
        }
        root.setAlpha(0f);
        fadePending = true;
        handler.postDelayed(startFade, FADE_WAIT_MS);
    }

    private final Runnable startFade = new Runnable() {
        @Override
        public void run() {
            fadePending = false;
            handler.removeCallbacks(this);
            root.animate().alpha(1f).setDuration(FADE_IN_MS).setInterpolator(LauncherScreen.MOTION)
                    .withLayer().start();
        }
    };

    @Override
    public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        if (fadePending) {
            startFade.run();
        }
    }

    /** 浮层里按返回：收起首页，回到下面的播放或应用。 */
    private boolean leaveDock() {
        if (dockOverPlay) {
            dockOverPlay = false;
            screen.floatOverPlay(false);
            applyBackdrop();
            return true;
        }
        if (overApp) {
            leaving = true;
            root.animate().cancel();
            root.animate().alpha(0f).setDuration(FADE_OUT_MS).setInterpolator(LauncherScreen.MOTION)
                    .withLayer().withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (leaving) {
                                moveTaskToBack(true);
                            }
                        }
                    }).start();
            return true;
        }
        return false;
    }

    /** 浮在播放上时要打开别的内容，先把下面那部片子关掉。 */
    private void dropFloatingPlay() {
        if (!dockOverPlay) {
            return;
        }
        dockOverPlay = false;
        controller.cancelProbe();
        controller.close();
        refreshFollow.run();
        applyBackdrop();
    }

    @Override
    protected void onStop() {
        // 离开 CCHub 去了别的应用。之后若是应用退出回到这里，就按平时的背景显示；
        // 若是按 Home 回来，HomeActivity 会重新告诉我们下面压着应用。
        overApp = false;
        hidden = true;
        covered = true;
        leaving = false;
        // 只在真被别的应用盖住时才停背景视频；按 Home 时的短暂 pause 停了会黑一下。
        screen.setVideoActive(false);
        screen.setIdle(false);
        fadePending = false;
        handler.removeCallbacks(startFade);
        root.animate().cancel();
        root.setAlpha(1f);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean wasHidden = hidden;
        hidden = false;
        screen.quick.refreshHome();
        applyBackdrop();
        screen.setVideoActive(true);
        // 收 Home 时系统只是短暂 pause 一下，全屏壁纸状态要保留。
        if (wasHidden) {
            wake();
        } else if (!screen.isIdle()) {
            restartIdle();
        }
        handler.removeCallbacks(clock);
        handler.post(clock);
        loadApps();
        ensureKernel();
        refreshHistory.run();
        refreshFollow.run();
        controller.onResume();
    }

    @Override
    protected void onPause() {
        LauncherContent.rememberSection(this, section);
        handler.removeCallbacks(clock);
        handler.removeCallbacks(idleHide);
        swallowWake = false;
        controller.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // 被别的应用盖住后回收时，covered 留给 Home 判断；真正回到 Dock 时由 onStart 清掉。
        FeedCover.onChanged(null);
        unregisterPackageWatch();
        handler.removeCallbacksAndMessages(null);
        SourceCatalog.setDiskLoggedIn(null);
        controller.onDestroy();
        if (screen != null) {
            screen.hideSubscriptions();
        }
        super.onDestroy();
    }

    private void registerPackageWatch() {
        if (packageWatchRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(packageWatch, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(packageWatch, filter);
        }
        packageWatchRegistered = true;
    }

    private void unregisterPackageWatch() {
        if (!packageWatchRegistered) {
            return;
        }
        try {
            unregisterReceiver(packageWatch);
        } catch (Throwable ignored) {
        }
        packageWatchRegistered = false;
    }

    /** 网盘源弹出的扫码页会顺手关掉当前界面。播放过程中留在这里。 */
    private boolean holdLauncher() {
        return controller.isOpen() || SourceCatalog.diskAuthVisible();
    }

    /** 作为桌面根任务时，finish 一律拦住，避免返回键关掉 Dock。 */
    private boolean holdFinish() {
        return holdLauncher() || isTaskRoot();
    }

    @Override
    public void finish() {
        if (holdFinish()) {
            Notice.info(Notice.SHELL, "hold finish");
            return;
        }
        super.finish();
    }

    @Override
    public void finishAffinity() {
        if (holdFinish()) {
            Notice.info(Notice.SHELL, "hold finish");
            return;
        }
        super.finishAffinity();
    }

    @Override
    public void finishAndRemoveTask() {
        if (holdFinish()) {
            Notice.info(Notice.SHELL, "hold finish");
            return;
        }
        super.finishAndRemoveTask();
    }

    @Override
    public void onBackPressed() {
        // Dock 注册为 HOME 后，返回键不应退出桌面。
    }

    @Override
    public void startActivity(Intent intent, Bundle options) {
        if (refuseLeave(intent)) {
            return;
        }
        super.startActivity(intent, options);
    }

    @Override
    public void startActivityForResult(Intent intent, int requestCode, Bundle options) {
        if (refuseLeave(intent)) {
            return;
        }
        super.startActivityForResult(intent, requestCode, options);
    }

    private boolean refuseLeave(Intent intent) {
        if (!holdLauncher() || intent == null) {
            return false;
        }
        android.content.ComponentName who = intent.getComponent();
        String name = who == null ? "" : who.getClassName();
        if (name.endsWith("LauncherActivity")) {
            return false;
        }
        String pkg = who != null ? who.getPackageName() : "";
        if (pkg.length() == 0) {
            pkg = intent.getPackage() == null ? "" : intent.getPackage();
        }
        // 详情页 hold 是为了防网盘扫码把界面 finish 掉；VVPlay / 站外影视 App 回跳必须放行。
        if (allowFilmLeave(pkg, intent.getAction())) {
            return false;
        }
        Notice.info(Notice.SHELL, "hold leave " + (name.length() == 0 ? intent.getAction() : name));
        return true;
    }

    /** 允许离开 Dock 去播正片的包名 / Action（与历史、追更、豆瓣「去哪儿看」一致）。 */
    private static boolean allowFilmLeave(String pkg, String action) {
        if (PlayerApp.PACKAGE.equals(pkg)) {
            return true;
        }
        if (TvHistoryCatcher.isKtcpPackage(pkg)
                || TvHistoryCatcher.PKG_QIYI.equals(pkg)
                || TvHistoryCatcher.PKG_CIBN.equals(pkg)
                || TvHistoryCatcher.PKG_YST.equals(pkg)
                || TvHistoryCatcher.PKG_MGTV.equals(pkg)
                || TvHistoryCatcher.PKG_MGTV_TV.equals(pkg)
                || TvHistoryCatcher.PKG_NEWTV.equals(pkg)
                || "cn.miguvideo.migutv".equals(pkg)
                || "com.cmcc.cmvideo".equals(pkg)) {
            return true;
        }
        return TvHistoryCatcher.ACTION_KTCP_DETAIL.equals(action)
                || TvHistoryCatcher.ACTION_QIYI_DETAIL.equals(action)
                || TvHistoryCatcher.ACTION_MGTV_DETAIL.equals(action)
                || TvHistoryCatcher.ACTION_NEWTV_SPLASH.equals(action)
                || "com.xiaodianshi.tv.yst.uri".equals(action);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (!ours(keyCode)) {
            return super.dispatchKeyEvent(event);
        }
        if (leaving) {
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (screen.isIdle() && event.getRepeatCount() == 0) {
                swallowWake = true;
                wake();
                return true;
            }
            restartIdle();
        }
        if (swallowWake) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                swallowWake = false;
            }
            return true;
        }
        boolean playing = controller.isOpen() && !dockOverPlay;
        if (playing && SourceCatalog.diskAuthVisible()) {
            if (!screen.sourcesOpen()) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK
                        && event.getRepeatCount() == 0) {
                    SourceCatalog.diskAuthCancel();
                }
                return true;
            }
            boolean confirm = isConfirm(keyCode);
            boolean direction = isDirection(keyCode);
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                    && keyCode == KeyEvent.KEYCODE_BACK) {
                SourceCatalog.diskAuthCancel();
                screen.setPlayMessage("");
                if (screen.closeSources()) {
                    controller.switchSource();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN && (direction || (confirm && !screen.playNeedsQuark()))) {
                SourceCatalog.diskAuthConceal();
                screen.setPlayMessage("");
            } else if (!confirm || controller.isDiskArmed()) {
                // 已经在等扫码了，再按确认只会多挂一个等待者。
                return true;
            }
        }
        if (screen.isSubscriptionOpen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && !screen.onSubscriptionKey(keyCode)) {
                screen.hideSubscriptions();
            }
            return true;
        }
        if (screen.isBackgroundBoardOpen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && !screen.onBackgroundKey(keyCode, event.getRepeatCount())) {
                screen.hideBackgroundBoard();
            }
            return true;
        }
        if (screen.isSourceBoardOpen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && !screen.onSourceKey(keyCode, event.getRepeatCount())) {
                screen.hideSourceBoard();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (playing) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    if (screen.sourcesOpen()) {
                        if (screen.closeSources()) {
                            controller.switchSource();
                        }
                    }
                    screen.showPlayChrome();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                screen.releaseMenu();
                screen.toggleQuickPanel();
            }
            return true;
        }
        if (screen.isQuickOpen()) {
            return handleQuickKey(event);
        }
        if (playing) {
            return handlePlayKey(event);
        }
        if (dockOverPlay && isConfirm(keyCode)
                && event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            dropFloatingPlay();
        }
        if (screen.isCatalogOpen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && !screen.onCatalogKey(keyCode, event.getRepeatCount())) {
                screen.hideCatalog();
            }
            return true;
        }
        if (screen.isSearchOpen()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && !screen.onSearchKey(keyCode, event.getRepeatCount())) {
                leaveSearch();
            }
            return true;
        }
        if ((section == LauncherContent.HISTORY || section == LauncherContent.FOLLOW)
                && isConfirm(keyCode)
                && !playing && !screen.isQuickOpen()) {
            return handleHistoryConfirm(event);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            int direction = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            if (openedCategory && section == LauncherContent.SUBSCRIPTION) {
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                clearHistoryConfirm();
                screen.pressMenu(direction, event.getRepeatCount() > 0);
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                screen.releaseMenu();
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && handleKey(keyCode, event.getRepeatCount() > 0)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleHistoryConfirm(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                historyConfirmArmed = true;
                historyConfirmLongPressed = false;
                return true;
            }
            if (historyConfirmArmed && !historyConfirmLongPressed) {
                historyConfirmLongPressed = true;
                historyConfirmArmed = false;
                confirmDeleteHistory();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (historyConfirmArmed && !historyConfirmLongPressed) {
                clearHistoryConfirm();
                verifyDirect();
                return true;
            }
            clearHistoryConfirm();
            return true;
        }
        return true;
    }

    private void clearHistoryConfirm() {
        historyConfirmArmed = false;
        historyConfirmLongPressed = false;
    }

    private void confirmDeleteHistory() {
        final boolean follow = section == LauncherContent.FOLLOW;
        int sectionIndex = follow ? LauncherContent.FOLLOW : LauncherContent.HISTORY;
        LauncherContent.Card[] row = LauncherContent.sections()[sectionIndex].cards;
        if (cardIndex < 0 || cardIndex >= row.length) {
            return;
        }
        final LauncherContent.Card card = row[cardIndex];
        if (card == null || card.id == null || card.id.length() == 0) {
            return;
        }
        String title = card.title == null || card.title.length() == 0
                ? card.id : card.title;
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(follow ? R.string.follow_delete_title : R.string.history_delete_title)
                .setMessage(Text.of(this,
                        follow ? R.string.follow_delete_message : R.string.history_delete_message, title))
                .setPositiveButton(R.string.dialog_ok, (d, which) -> {
                    if (follow) {
                        TvHistorySync.notifyFollowDeleted(this, card);
                        PlayFollow.remove(this, card.id, () -> {
                            Notice.brief(this, Text.of(this, R.string.follow_deleted));
                            refreshFollow.run();
                        });
                    } else {
                        TvHistorySync.notifyHistoryDeleted(this, card);
                        PlayHistory.remove(this, card.id, () -> {
                            Notice.brief(this, Text.of(this, R.string.history_deleted));
                            refreshHistory.run();
                        });
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        dialog.show();
    }

    private boolean handleQuickKey(KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (screen.quick.isHomeSelected() && (isConfirm(keyCode)
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                boolean enable = isConfirm(keyCode) ? !HomeMode.enabled(this)
                        : keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
                HomeMode.setEnabled(this, enable);
                screen.quick.refreshHome();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            int direction = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                screen.pressQuick(direction, event.getRepeatCount() > 0);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                screen.releaseQuick();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && isConfirm(keyCode)) {
            if (screen.isConfigSelected()) {
                editConfigAddress();
                return true;
            }
            if (screen.isBackgroundSelected()) {
                screen.closeQuickPanel();
                screen.showBackgroundBoard();
                return true;
            }
            if (screen.isSourceSelected()) {
                screen.closeQuickPanel();
                screen.showSourceBoard();
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_BACK) {
            screen.closeQuickPanel();
        }
        return true;
    }

    private void showConfigRow() {
        String url = SourceConfig.url(this);
        screen.setConfigRow(url, Text.of(this, url.length() == 0 ? R.string.config_unset : R.string.config_saved));
    }

    private boolean kernelReady;
    private boolean kernelFetching;

    /** 每次单独打开都拉取右上角的内核地址。这一轮已经成功就不再重复。 */
    private void ensureKernel() {
        if (kernelReady || kernelFetching) {
            return;
        }
        String url = SourceConfig.url(this);
        if (url.length() == 0) {
            return;
        }
        fetchConfig(url);
    }

    private void fetchConfig(final String url) {
        kernelFetching = true;
        screen.setConfigRow(url, Text.of(this, R.string.config_fetching));
        Tasks.io("kernel-config", new Runnable() {
            @Override
            public void run() {
                final KernelSource.Loaded loaded = KernelSource.fetch(LauncherActivity.this, url);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        kernelFetching = false;
                        if (isFinishing()) {
                            return;
                        }
                        if (loaded.ok) {
                            kernelReady = true;
                            screen.setConfigRow(url, Text.of(LauncherActivity.this, R.string.config_fetched));
                            Notice.info(Notice.KERNEL, "kernel ready sites " + loaded.sites);
                            Notice.brief(LauncherActivity.this, Text.of(LauncherActivity.this, R.string.kernel_ready));
                            return;
                        }
                        kernelReady = false;
                        screen.setConfigRow(url, loaded.error);
                        Notice.brief(LauncherActivity.this, loaded.error);
                    }
                });
            }
        });
    }

    private void openSubscriptionCard() {
        if (cardIndex < 0 || cardIndex >= LauncherContent.sections()[section].cards.length) {
            return;
        }
        String title = LauncherContent.sections()[section].cards[cardIndex].title;
        if (Text.of(this, R.string.search_films).equals(title)) {
            screen.showSearch();
            return;
        }
        if (LauncherContent.manageSubscriptionTitle().equals(title)) {
            screen.showSubscriptions();
            return;
        }
        if (Text.of(this, R.string.godown_all).equals(title)) {
            screen.showCatalog();
            return;
        }
        LauncherContent.Card card = LauncherContent.sections()[section].cards[cardIndex];
        if (card.feed != null && card.feed.length() > 0) {
            feedHomeCard = cardIndex;
            feedUrl = card.feed;
            feedTitle = card.title;
            openedCategory = true;
            screen.setShelfLandscape(false);
            screen.showNamedShelf(card.title);
            loadFeed();
            return;
        }
    }

    private void loadShelf() {
        final int request = ++shelfGeneration;
        final String category = LauncherContent.shelf()[shelfIndex];
        SourceCatalog.videos(this, category, new SourceCatalog.VideoListener() {
            @Override
            public void onVideos(LauncherContent.Card[] cards) {
                if (request != shelfGeneration || !openedCategory || section != LauncherContent.SUBSCRIPTION) {
                    return;
                }
                LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards = cards;
                cardIndex = 0;
                screen.reloadSection(LauncherContent.SUBSCRIPTION, 0);
                loadFocusedDetail();
            }

            @Override
            public void onError(String message) {
                if (request != shelfGeneration || !openedCategory) {
                    return;
                }
                Notice.brief(LauncherActivity.this, message);
            }
        });
    }

    private void openFeed(String title, String url) {
        screen.closeSubscriptionBoard();
        feedHomeCard = cardIndex;
        LauncherContent.Card[] home = LauncherContent.subscriptionHome(this);
        for (int i = 0; i < home.length; i++) {
            if (url.equals(home[i].feed)) {
                feedHomeCard = i;
            }
        }
        feedUrl = url;
        feedTitle = title;
        section = LauncherContent.SUBSCRIPTION;
        openedCategory = true;
        screen.setShelfLandscape(false);
        screen.showNamedShelf(title);
        loadFeed();
    }

    private void loadFeed() {
        final int request = ++shelfGeneration;
        final String url = feedUrl;
        Tasks.io("subscription-feed", new Runnable() {
            @Override
            public void run() {
                final PageScan.Loaded loaded = PageScan.open(LauncherActivity.this, url);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (request != shelfGeneration || !openedCategory || url == null || !url.equals(feedUrl)) {
                            return;
                        }
                        if (loaded.cards.length == 0) {
                            Notice.brief(LauncherActivity.this, Text.of(LauncherActivity.this, R.string.subscription_empty));
                        }
                        screen.setShelfLandscape(loaded.landscape);
                        LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards = loaded.cards;
                        cardIndex = 0;
                        screen.reloadSection(LauncherContent.SUBSCRIPTION, 0);
                        loadFocusedDetail();
                    }
                });
            }
        });
    }

    private void leaveSearch() {
        screen.hideSearch();
        if (section == LauncherContent.SUBSCRIPTION) {
            render(false, 0, false);
        }
    }

    private void restoreRecommend() {
        controller.cancelProbe();
        shelfGeneration++;
        detailGeneration++;
        int back = feedUrl != null ? feedHomeCard : 2;
        feedUrl = null;
        feedTitle = null;
        LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards = LauncherContent.subscriptionHome(this);
        openedCategory = false;
        handler.removeCallbacks(shelfDetailWhenIdle);
        shelfDetailQuiet = false;
        cardIndex = Math.max(0, Math.min(back, LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards.length - 1));
        screen.hideShelf();
    }

    private void editConfigAddress() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(SourceConfig.url(this));
        input.setHint("https://");
        input.setSelection(input.getText().length());
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.config_address)
                .setView(input)
                .setPositiveButton(R.string.dialog_ok, (d, which) -> {
                    String url = input.getText().toString().trim();
                    SourceConfig.save(this, url);
                    if (url.length() == 0) {
                        showConfigRow();
                        return;
                    }
                    fetchConfig(url);
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        dialog.setOnShowListener(d -> input.requestFocus());
        dialog.show();
    }

    private boolean handleKey(int keyCode, boolean repeat) {
        int cardCount = LauncherContent.sections()[section].cards.length;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                clearHistoryConfirm();
                if (cardIndex < cardCount - 1) {
                    controller.cancelProbe();
                    cardIndex += 1;
                    render(true, 0, true, repeat);
                    scheduleShelfDetail();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                clearHistoryConfirm();
                if (cardIndex > 0) {
                    controller.cancelProbe();
                    cardIndex -= 1;
                    render(true, 0, true, repeat);
                    scheduleShelfDetail();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (repeat) {
                    return true;
                }
                if (section == LauncherContent.APPLICATIONS) {
                    openInstalledApp();
                } else if (section == LauncherContent.SUBSCRIPTION && !openedCategory) {
                    openSubscriptionCard();
                } else if (openedCategory && section == LauncherContent.SUBSCRIPTION) {
                    verifyDirect();
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!dockOverPlay && controller.isProbing()) {
                    controller.cancelProbe();
                    return true;
                }
                if (openedCategory && section == LauncherContent.SUBSCRIPTION) {
                    restoreRecommend();
                    screen.reloadSection(LauncherContent.SUBSCRIPTION, cardIndex);
                    return true;
                }
                // 首页根层：浮层时让回下面的播放或应用，否则吞掉返回键，避免关掉 Dock。
                leaveDock();
                return true;
            default:
                return false;
        }
    }

    private boolean handlePlayKey(KeyEvent event) {
        int keyCode = event.getKeyCode();
        boolean confirm = isConfirm(keyCode);
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (screen.closePlayPanel()) {
                return true;
            }
            if (screen.retreatPlayFocus()) {
                return true;
            }
            if (screen.playChromeVisible() && screen.playHasPicture()) {
                screen.hidePlayChrome();
                return true;
            }
            if (controller.close()) {
                refreshFollow.run();
                return true;
            }
            LauncherContent.Card[] row = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
            if (openedCategory && cardIndex >= 0 && cardIndex < row.length) {
                screen.showShelfInfo(row[cardIndex]);
            }
            return true;
        }
        if (!screen.playChromeVisible()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                screen.seekPlay(-1, event.getRepeatCount());
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                screen.seekPlay(1, event.getRepeatCount());
            } else if (confirm && event.getRepeatCount() == 0) {
                screen.togglePlayPause();
            }
            return true;
        }
        if (confirm) {
            if (event.getRepeatCount() == 0) {
                controller.choosePlay();
            }
            return true;
        }
        if (isDirection(keyCode)) {
            screen.movePlay(keyCode);
        }
        return true;
    }

    // =============================================================================================
    // 从首页卡片进入播放。播放流程本身在 PlaybackController 里。
    // =============================================================================================

    private void verifyDirect() {
        if (controller.isProbing()) {
            return;
        }
        LauncherContent.Card[] row = LauncherContent.sections()[section].cards;
        if (cardIndex < 0 || cardIndex >= row.length) {
            return;
        }
        final LauncherContent.Card card = row[cardIndex];
        if (card.id == null || card.id.length() == 0 || card.title == null || card.title.length() == 0) {
            if (section != LauncherContent.HISTORY && section != LauncherContent.FOLLOW) {
                Notice.brief(this, Text.of(this, R.string.card_not_ready));
            }
            return;
        }
        if ((section == LauncherContent.HISTORY || section == LauncherContent.FOLLOW) && ownFilm(card)) {
            boolean history = section == LauncherContent.HISTORY;
            controller.begin(card, history, history);
            return;
        }
        if ((section == LauncherContent.HISTORY || section == LauncherContent.FOLLOW)
                && openExternalHistory(card)) {
            return;
        }
        boolean history = section == LauncherContent.HISTORY;
        controller.begin(card, history, history);
    }

    /** 本应用自己的片子。历史里记的是播放器入口，详情页仍留在 CCHub。 */
    private static boolean ownFilm(LauncherContent.Card card) {
        if (card == null) {
            return false;
        }
        if (card.id != null && card.id.startsWith("nextv:")) {
            return true;
        }
        if (PlayerApp.PACKAGE.equals(card.component)) {
            return true;
        }
        return card.feed != null && card.feed.contains("com.nextv.launcher.FilmPlay");
    }

    /** 站外历史（酷喵 / 小电视 / 奇异果 / 极光 / 芒果 / 央视频）用 deeplink 回跳，不走 Dock 内核搜片。 */
    private boolean openExternalHistory(LauncherContent.Card card) {
        if (card == null) {
            return false;
        }
        boolean external = (card.id != null && (card.id.startsWith("cibn:")
                || card.id.startsWith("yst:")
                || card.id.startsWith("qiyi:")
                || card.id.startsWith("ktcp:")
                || card.id.startsWith("mgtv:")
                || card.id.startsWith("newtv:")
                || card.id.startsWith("migu:")))
                || (card.component != null && card.component.length() > 0 && card.component.indexOf('/') < 0
                && card.feed != null && card.feed.length() > 0);
        if (!external) {
            return false;
        }
        if (ExternalFilmOpen.openCard(this, card)) {
            return true;
        }
        Notice.brief(this, Text.of(this, section == LauncherContent.FOLLOW
                ? R.string.follow_open_failed : R.string.history_open_failed));
        return true;
    }

    private void openSearchFilm(LauncherContent.Card card) {
        if (controller.isProbing()) {
            return;
        }
        if (card == null || card.title == null || card.title.length() == 0) {
            Notice.brief(this, Text.of(this, R.string.card_not_ready));
            return;
        }
        if (card.id == null || card.id.length() == 0) {
            card = new LauncherContent.Card(card.title, card.source, card.fresh, card.artwork, card.wide,
                    card.plateColor, card.picture, card.title, card.year, card.area, card.director,
                    card.actor, card.brief, card.score, card.episodes).withHits(card.hits);
        }
        // 详情页留在 CCHub。按下播放之后，画面才交给播放器。
        controller.begin(card, true, false);
    }

    private void openInstalledApp() {
        LauncherContent.Card[] row = LauncherContent.sections()[section].cards;
        if (cardIndex < 0 || cardIndex >= row.length) {
            return;
        }
        String flat = row[cardIndex].component;
        ComponentName name = flat == null ? null : ComponentName.unflattenFromString(flat);
        if (name == null) {
            return;
        }
        if (PlayerApp.PACKAGE.equals(name.getPackageName())) {
            if (!PlayerApp.open(this)) {
                Notice.brief(this, Text.of(this, R.string.app_open_failed));
                return;
            }
            // 打开 VVPlay 应用列表入口（PlayerGate），不是 CCHUB 桌面。
            Intent launch = getPackageManager().getLaunchIntentForPackage(PlayerApp.PACKAGE);
            if (launch == null) {
                Notice.brief(this, Text.of(this, R.string.app_open_failed));
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                startActivity(launch);
            } catch (Throwable error) {
                Notice.warn(Notice.SHELL, "open player " + error.getClass().getSimpleName());
                Notice.brief(this, Text.of(this, R.string.app_open_failed));
                return;
            }
            Notice.info(Notice.SHELL, "open player " + PlayerApp.PACKAGE);
            InstalledApps.recordOpen(this, PlayerApp.PACKAGE);
            moveTaskToBack(true);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.setComponent(name);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "open app " + error.getClass().getSimpleName());
            Notice.brief(this, Text.of(this, R.string.app_open_failed));
            return;
        }
        Notice.info(Notice.SHELL, "open app " + name.getPackageName());
        InstalledApps.recordOpen(this, name.getPackageName());
        moveTaskToBack(true);
    }

    private void loadApps() {
        final int generation = ++appsGeneration;
        final String focused = focusedAppComponent();
        Tasks.io("installed-apps", new Runnable() {
            @Override
            public void run() {
                final LauncherContent.Card[] apps = InstalledApps.load(LauncherActivity.this);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != appsGeneration || isFinishing()) {
                            return;
                        }
                        LauncherContent.sections()[LauncherContent.APPLICATIONS].cards = apps;
                        if (section != LauncherContent.APPLICATIONS) {
                            return;
                        }
                        cardIndex = indexOfApp(apps, focused, cardIndex);
                        screen.replaceSection(section, cardIndex);
                    }
                });
            }
        });
    }

    private String focusedAppComponent() {
        if (section != LauncherContent.APPLICATIONS) {
            return null;
        }
        LauncherContent.Card[] row = LauncherContent.sections()[LauncherContent.APPLICATIONS].cards;
        if (row == null || cardIndex < 0 || cardIndex >= row.length || row[cardIndex] == null) {
            return null;
        }
        return row[cardIndex].component;
    }

    private static int indexOfApp(LauncherContent.Card[] apps, String component, int fallback) {
        if (apps == null || apps.length == 0) {
            return 0;
        }
        if (component != null && component.length() > 0) {
            for (int i = 0; i < apps.length; i++) {
                if (apps[i] != null && component.equals(apps[i].component)) {
                    return i;
                }
            }
        }
        return Math.max(0, Math.min(fallback, apps.length - 1));
    }

    private void scheduleShelfDetail() {
        handler.removeCallbacks(shelfDetailWhenIdle);
        if (!openedCategory || section != LauncherContent.SUBSCRIPTION) {
            loadFocusedDetail();
            return;
        }
        screen.holdBackdrop();
        shelfDetailQuiet = false;
        LauncherContent.Card[] row = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
        if (cardIndex >= 0 && cardIndex < row.length) {
            screen.showShelfInfo(row[cardIndex]);
        }
        handler.post(shelfDetailWhenIdle);
    }

    private void loadFocusedDetail() {
        if (!openedCategory || section != LauncherContent.SUBSCRIPTION) {
            return;
        }
        LauncherContent.Card[] row = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
        if (cardIndex < 0 || cardIndex >= row.length) {
            return;
        }
        final LauncherContent.Card card = row[cardIndex];
        if (card.id == null || card.id.length() == 0) {
            return;
        }
        final int request = ++detailGeneration;
        final int index = cardIndex;
        final String id = card.id;
        screen.holdBackdrop();
        if (feedUrl != null && id.startsWith("msearch:")) {
            Tasks.io("subscription-backdrop", new Runnable() {
                @Override
                public void run() {
                    final String[] urls = DoubanArt.landscapePosters(LauncherActivity.this, id);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (request != detailGeneration || !openedCategory || cardIndex != index) {
                                return;
                            }
                            screen.showBackdrop(id, urls == null ? new String[0] : urls);
                        }
                    });
                }
            });
            return;
        }
        SourceCatalog.detail(this, id, new SourceCatalog.VideoListener() {
            @Override
            public void onVideos(LauncherContent.Card[] cards) {
                if (request != detailGeneration || !openedCategory || cardIndex != index || cards.length == 0) {
                    return;
                }
                LauncherContent.Card[] current = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
                if (index >= current.length || current[index].id == null || !id.equals(current[index].id)) {
                    return;
                }
                current[index] = current[index].enrich(cards[0]);
                screen.showShelfInfo(current[index]);
            }

            @Override
            public void onError(String message) {
            }
        });
        SourceCatalog.backdrops(this, id, new SourceCatalog.BackdropListener() {
            @Override
            public void onBackdrops(String[] urls) {
                if (request != detailGeneration || !openedCategory || cardIndex != index) {
                    return;
                }
                LauncherContent.Card[] current = LauncherContent.sections()[LauncherContent.SUBSCRIPTION].cards;
                if (index >= current.length || current[index].id == null || !id.equals(current[index].id)) {
                    return;
                }
                screen.showBackdrop(id, urls);
            }
        });
    }

    private void render(boolean animate, int direction, boolean horizontal) {
        render(animate, direction, horizontal, false);
    }

    private void render(boolean animate, int direction, boolean horizontal, boolean repeat) {
        screen.present(section, cardIndex, System.currentTimeMillis(), animate, direction, horizontal, repeat);
    }


    private final Runnable refreshHistory = new Runnable() {
        @Override
        public void run() {
            // load() 会从本地总历史里按 ApiConfig.HISTORY_DISPLAY_LIMIT 取最新前 N 条补位。
            LauncherContent.Card[] cards = PlayHistory.load(LauncherActivity.this);
            LauncherContent.sections()[LauncherContent.HISTORY].cards = cards;
            if (section != LauncherContent.HISTORY || (controller.isOpen() && !dockOverPlay)) {
                historyStamp = null;
                return;
            }
            // 重建整排卡片要几十毫秒，按 Home 时会拖慢出现；内容没变就留着现有的。
            String stamp = stamp(cards);
            if (stamp.equals(historyStamp)) {
                return;
            }
            historyStamp = stamp;
            cardIndex = Math.min(cardIndex, Math.max(0, cards.length - 1));
            screen.replaceSection(LauncherContent.HISTORY, cardIndex);
        }
    };

    private final Runnable refreshFollow = new Runnable() {
        @Override
        public void run() {
            LauncherContent.Card[] cards = PlayFollow.load(LauncherActivity.this);
            LauncherContent.sections()[LauncherContent.FOLLOW].cards = cards;
            if (section != LauncherContent.FOLLOW || (controller.isOpen() && !dockOverPlay)) {
                followStamp = null;
                return;
            }
            String stamp = stamp(cards);
            if (stamp.equals(followStamp)) {
                return;
            }
            followStamp = stamp;
            cardIndex = Math.min(cardIndex, Math.max(0, cards.length - 1));
            screen.replaceSection(LauncherContent.FOLLOW, cardIndex);
        }
    };

    /** 卡片上看得见的内容，用来判断轨道要不要重建。 */
    private static String stamp(LauncherContent.Card[] cards) {
        StringBuilder out = new StringBuilder();
        for (LauncherContent.Card card : cards) {
            out.append(card.id).append('|').append(card.title).append('|').append(card.source)
                    .append('|').append(card.picture).append('|').append(card.progress)
                    .append('|').append(card.fresh).append('\n');
        }
        return out.toString();
    }


}
