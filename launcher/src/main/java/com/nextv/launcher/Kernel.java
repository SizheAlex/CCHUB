package com.nextv.launcher;

import android.app.Activity;
import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * launcher 对播放内核的全部要求，一个接口说完。
 * <p>
 * 内核由 tvbox 工程实现（{@code com.nextv.launcher.TvBoxKernel}），launcher 工程里没有实现类，
 * 由 {@link SourceCatalog} 在运行时用一次 {@code Class.forName} 加载；找不到就退化成 {@link NullKernel}。
 * 这样 launcher 不 import 任何 TVBox / OkHttp / 播放器的类，而方法签名由编译器检查，
 * 不再靠字符串约定。
 * <p>
 * 线程约定：除标注"阻塞"的方法外，其余都可在主线程调用，回调一律投递回主线程。
 */
interface Kernel {

    // ---- 订阅源 ----

    void load(Activity activity, String url, SourceCatalog.LoadListener listener);

    void videos(Activity activity, String category, SourceCatalog.VideoListener listener);

    void search(Activity activity, String keyword, SourceCatalog.VideoListener listener);

    void cancelSearch();

    void detail(Activity activity, String id, SourceCatalog.VideoListener listener);

    void backdrops(Activity activity, String id, SourceCatalog.BackdropListener listener);

    void landscape(Activity activity, String title, String year, SourceCatalog.BackdropListener listener);

    void lines(Activity activity, String title, String year, SourceCatalog.LineListener listener);

    /** 搜索卡片记下了站点编号时只拉这些站。缺省实现仍按片名重搜。 */
    default void lines(Activity activity, String title, String year, String hits,
                       SourceCatalog.LineListener listener) {
        lines(activity, title, year, listener);
    }

    void cancelLines();

    void resolve(Activity activity, String sourceKey, String flag, String url, SourceCatalog.PlayListener listener);

    // ---- 播放器 ----

    void play(ViewGroup window, String url, String headers, SourceCatalog.PlayListener listener, int timeoutMs,
              long startMs);

    void stop(ViewGroup window);

    long position(ViewGroup window);

    long duration(ViewGroup window);

    boolean playing(ViewGroup window);

    boolean paused(ViewGroup window);

    void pause(ViewGroup window);

    void resume(ViewGroup window);

    void seekTo(ViewGroup window, long positionMs);

    /** 解码器已经输出画面格式，画面真的画出来了才返回 true。声音有了、画面还是空的时返回 false。 */
    boolean hasPicture(ViewGroup window);

    // ---- 网盘（夸克） ----

    /** 这条线路/这一集是否要走夸克网盘。 */
    boolean diskLine(SourceCatalog.PlayLine line, SourceCatalog.Episode episode);

    /** 从地址/标记里识别出分享链接；识别不出返回 null。 */
    String diskShare(String url, String flag);

    /** 确保已授权；没有登录态时在 host 上出示二维码。force 为 true 时强制重新扫码。 */
    void diskAuth(Activity activity, FrameLayout host, boolean force, SourceCatalog.AuthListener listener);

    boolean diskAuthVisible();

    void diskAuthCancel();

    void diskAuthConceal();

    void diskAuthDismiss();

    void setDiskLoggedIn(Runnable action);

    /** 阻塞；把本机登录态推给订阅源。 */
    void diskPublish(Context context, String sourceKey);

    /** 阻塞；为一条网盘线路找出可转存的分享，或源直接给出的播放地址。 */
    DiskLocation diskLocate(SourceCatalog.PlayLine line, SourceCatalog.Episode episode, int episodeIndex);

    void diskKeep(Activity activity, String share, int episodeIndex, String film, SourceCatalog.KeepListener listener);

    void diskTransfer(Activity activity, String share, int episodeIndex, String film,
                      SourceCatalog.PlayListener listener);

    void diskPlaySaved(Activity activity, String fid, SourceCatalog.PlayListener listener);
}
