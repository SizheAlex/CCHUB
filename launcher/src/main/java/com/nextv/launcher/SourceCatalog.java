package com.nextv.launcher;

import android.app.Activity;

/**
 * launcher 与播放内核之间唯一的通道。
 * <p>
 * 内核实现 {@link Kernel} 接口，只在 tvbox 工程里存在（{@code TvBoxKernel}）；这里启动时用一次
 * {@code Class.forName} 把它加载进来，找不到就用 {@link NullKernel} 降级。launcher 本身不 import
 * 任何 TVBox / OkHttp / 播放器的类，而所有方法签名都由编译器按 {@link Kernel} 检查。
 * <p>
 * 这个类保留的静态方法只是为了调用方写起来短（{@code SourceCatalog.play(...)}），全部一行转发。
 */
final class SourceCatalog {
    interface LoadListener {
        void onSuccess();

        void onError(String message);
    }

    interface VideoListener {
        void onVideos(LauncherContent.Card[] cards);

        void onError(String message);

        /** 源搜索会分批回来。done 为真表示这批已经到齐。 */
        default void onVideos(LauncherContent.Card[] cards, boolean done) {
            onVideos(cards);
        }
    }

    interface BackdropListener {
        void onBackdrops(String[] urls);
    }

    static final class Episode {
        final String name;
        final String url;
        final String sourceKey;
        final String flag;

        Episode(String url, String sourceKey, String flag) {
            this("", url, sourceKey, flag);
        }

        Episode(String name, String url, String sourceKey, String flag) {
            this.name = name == null ? "" : name;
            this.url = url == null ? "" : url;
            this.sourceKey = sourceKey == null ? "" : sourceKey;
            this.flag = flag == null ? "" : flag;
        }
    }

    static final class PlayLine {
        final String name;
        final int group;
        final String sourceKey;
        final String flag;
        final String url;
        final Episode[] episodes;

        PlayLine(String name, int group, String sourceKey, String flag, String url, Episode[] episodes) {
            this.name = name;
            this.group = group;
            this.sourceKey = sourceKey == null ? "" : sourceKey;
            this.flag = flag == null ? "" : flag;
            this.url = url == null ? "" : url;
            this.episodes = episodes == null ? new Episode[0] : episodes;
        }
    }

    interface LineListener {
        void onLines(PlayLine[] lines, boolean done);

        void onError(String message);
    }

    interface PlayListener {
        void onPlay(String url, String headers);

        void onError(String message);

        /** 播放中途缓存。loading 为真时画面卡住，正在拉数据。 */
        default void onBuffer(boolean loading) {
        }

        /** 出画之前的当前步骤。step 取下面的 STEP_* 名字。 */
        default void onStatus(String step) {
        }
    }

    /** 网盘转存结果：fid 是用户自己网盘里的文件。 */
    interface KeepListener {
        void onKept(String fid, String name);

        void onError(String message);
    }

    /** 网盘授权（扫码）结果。 */
    interface AuthListener {
        void onReady();

        void onCancel();

        void onError(String message);
    }

    static final String STEP_OPENING = "opening";
    static final String STEP_SNIFF = "sniff";
    static final String STEP_AUDIO = "audio";
    static final String STEP_VIDEO = "video";
    static final String STEP_SURFACE = "surface";
    static final String STEP_BASE = "base";

    private static final String KERNEL_CLASS = "com.nextv.launcher.TvBoxKernel";
    static final String MISSING = "订阅内核还没有装进这个版本";

    private static volatile Kernel kernel;

    private SourceCatalog() {
    }

    /** 当前内核；第一次调用时加载。 */
    static Kernel kernel() {
        Kernel current = kernel;
        if (current == null) {
            synchronized (SourceCatalog.class) {
                current = kernel;
                if (current == null) {
                    current = loadKernel();
                    kernel = current;
                }
            }
        }
        return current;
    }

    /** 测试或替换后端时注入；传 null 恢复默认加载。 */
    static void install(Kernel replacement) {
        synchronized (SourceCatalog.class) {
            kernel = replacement;
        }
    }

    /** 播放内核是否已经编进这个 APK。 */
    static boolean available() {
        return !(kernel() instanceof NullKernel);
    }

    private static Kernel loadKernel() {
        try {
            Object instance = Class.forName(KERNEL_CLASS).getDeclaredConstructor().newInstance();
            if (instance instanceof Kernel) {
                return (Kernel) instance;
            }
            Notice.warn(Notice.KERNEL, KERNEL_CLASS + " does not implement Kernel");
        } catch (ClassNotFoundException ignored) {
            // 纯壳编译：没有内核是正常情况。
        } catch (Throwable error) {
            Notice.warn(Notice.KERNEL, "kernel failed to load: " + error);
        }
        return new NullKernel();
    }

    // ---- 订阅源 ----

    static void load(Activity activity, String url, LoadListener listener) {
        kernel().load(activity, url, listener);
    }

    static void videos(Activity activity, String category, VideoListener listener) {
        kernel().videos(activity, category, listener);
    }

    static void search(Activity activity, String keyword, VideoListener listener) {
        if (activity != null && kernel() instanceof NullKernel) {
            DockSearch.query(activity, keyword, listener);
            return;
        }
        kernel().search(activity, keyword, listener);
    }

    static void cancelSearch() {
        DockSearch.cancel();
        kernel().cancelSearch();
    }

    static void detail(Activity activity, String id, VideoListener listener) {
        kernel().detail(activity, id, listener);
    }

    static void backdrops(Activity activity, String id, BackdropListener listener) {
        kernel().backdrops(activity, id, listener);
    }

    static void landscape(Activity activity, String title, String year, BackdropListener listener) {
        kernel().landscape(activity, title, year == null ? "" : year, listener);
    }

    static void lines(Activity activity, String title, String year, LineListener listener) {
        lines(activity, title, year, "", listener);
    }

    static void lines(Activity activity, String title, String year, String hits, LineListener listener) {
        if (remotePlay(activity)) {
            PlayerKernel.lines(activity, title, year, hits, listener);
            return;
        }
        kernel().lines(activity, title, year, hits == null ? "" : hits, listener);
    }

    static void cancelLines() {
        kernel().cancelLines();
    }

    static void resolve(Activity activity, String sourceKey, String flag, String url, PlayListener listener) {
        if (remotePlay(activity)) {
            PlayerKernel.resolve(activity, sourceKey, flag, url, listener);
            return;
        }
        kernel().resolve(activity, sourceKey, flag, url, listener);
    }

    // ---- 播放器 ----

    static void play(android.view.ViewGroup window, String url, String headers, PlayListener listener) {
        play(window, url, headers, listener, 15000);
    }

    static void play(android.view.ViewGroup window, String url, String headers, PlayListener listener, int timeoutMs) {
        play(window, url, headers, listener, timeoutMs, 0L);
    }

    static void play(android.view.ViewGroup window, String url, String headers, PlayListener listener, int timeoutMs,
                     long startMs) {
        if (window != null && kernel() instanceof NullKernel && PlayerKernel.reachable(window.getContext())) {
            boolean opened = PlayerKernel.watch(window, url, headers, startMs);
            if (listener == null) {
                return;
            }
            if (opened) {
                listener.onPlay(url, headers == null ? "" : headers);
            } else {
                listener.onError("播放器没有打开");
            }
            return;
        }
        kernel().play(window, url, headers, listener, timeoutMs, startMs);
    }

    /** 播放才连接 NexTV Player。搜索留在本进程。 */
    private static boolean remotePlay(Activity activity) {
        return activity != null && kernel() instanceof NullKernel && PlayerKernel.reachable(activity);
    }

    /** 画面在 NexTV Player 里，本窗口不会出画。 */
    static boolean externalPlayer(android.content.Context context) {
        return context != null && kernel() instanceof NullKernel && PlayerKernel.reachable(context);
    }

    static void stop(android.view.ViewGroup window) {
        kernel().stop(window);
    }

    static long position(android.view.ViewGroup window) {
        return kernel().position(window);
    }

    static long duration(android.view.ViewGroup window) {
        return kernel().duration(window);
    }

    static boolean playing(android.view.ViewGroup window) {
        return kernel().playing(window);
    }

    static boolean paused(android.view.ViewGroup window) {
        return kernel().paused(window);
    }

    static void pause(android.view.ViewGroup window) {
        kernel().pause(window);
    }

    static void resume(android.view.ViewGroup window) {
        kernel().resume(window);
    }

    static void seekTo(android.view.ViewGroup window, long positionMs) {
        kernel().seekTo(window, positionMs);
    }

    /** 这一格画面是不是已经画出来了。播放器细节留在内核实现里，launcher 只经 {@link Kernel} 问这一句。 */
    static boolean hasPicture(android.view.ViewGroup window) {
        return kernel().hasPicture(window);
    }

    // ---- 网盘（夸克） ----

    static boolean diskLine(PlayLine line, Episode episode) {
        return kernel().diskLine(line, episode);
    }

    static String diskShare(String url, String flag) {
        return kernel().diskShare(url, flag);
    }

    static void diskAuth(Activity activity, android.widget.FrameLayout host, boolean force, AuthListener listener) {
        kernel().diskAuth(activity, host, force, listener);
    }

    static boolean diskAuthVisible() {
        return kernel().diskAuthVisible();
    }

    static void diskAuthCancel() {
        kernel().diskAuthCancel();
    }

    static void diskAuthConceal() {
        kernel().diskAuthConceal();
    }

    static void diskAuthDismiss() {
        kernel().diskAuthDismiss();
    }

    static void setDiskLoggedIn(Runnable action) {
        kernel().setDiskLoggedIn(action);
    }

    /** 本机是否已有网盘登录态。登录态存在 launcher 自己的 QuarkAccount 里，不经内核。 */
    static boolean diskLoggedIn(android.content.Context context) {
        return QuarkAccount.has(context);
    }

    /** 阻塞，须在后台线程调用。 */
    static void diskPublish(android.content.Context context, String sourceKey) {
        kernel().diskPublish(context, sourceKey);
    }

    /** 阻塞，须在后台线程调用。 */
    static DiskLocation diskLocate(PlayLine line, Episode episode, int episodeIndex) {
        return kernel().diskLocate(line, episode, episodeIndex);
    }

    static void diskKeep(Activity activity, String share, int episodeIndex, String film, KeepListener listener) {
        kernel().diskKeep(activity, share, episodeIndex, film, listener);
    }

    static void diskTransfer(Activity activity, String share, int episodeIndex, String film, PlayListener listener) {
        kernel().diskTransfer(activity, share, episodeIndex, film, listener);
    }

    static void diskPlaySaved(Activity activity, String fid, PlayListener listener) {
        kernel().diskPlaySaved(activity, fid, listener);
    }
}
