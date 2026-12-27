package com.nextv.launcher;

import android.app.Activity;
import android.content.Context;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 纯壳编译（没有 TVBox 内核）时的占位实现：所有查询返回"没有"，所有带回调的操作
 * 在主线程回报 {@link SourceCatalog#MISSING}。launcher 的 UI 因此能照常跑起来验证布局。
 * 不是 final：测试里用匿名子类覆盖个别方法再 {@code SourceCatalog.install()} 进去。
 */
class NullKernel implements Kernel {

    /** 与旧版反射降级一致：没有 activity 或 listener 就什么都不做，不会 NPE。 */
    private static void fail(Activity activity, Object listener, final Runnable report) {
        if (activity == null || listener == null || report == null) {
            return;
        }
        activity.runOnUiThread(report);
    }

    @Override
    public void load(Activity activity, String url, final SourceCatalog.LoadListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void videos(Activity activity, String category, final SourceCatalog.VideoListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void search(Activity activity, String keyword, final SourceCatalog.VideoListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void cancelSearch() {
    }

    @Override
    public void detail(Activity activity, String id, final SourceCatalog.VideoListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void backdrops(Activity activity, String id, final SourceCatalog.BackdropListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onBackdrops(new String[0]);
            }
        });
    }

    @Override
    public void landscape(Activity activity, String title, String year, final SourceCatalog.BackdropListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onBackdrops(new String[0]);
            }
        });
    }

    @Override
    public void lines(Activity activity, String title, String year, final SourceCatalog.LineListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void cancelLines() {
    }

    @Override
    public void resolve(Activity activity, String sourceKey, String flag, String url,
                        final SourceCatalog.PlayListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void play(ViewGroup window, String url, String headers, final SourceCatalog.PlayListener listener,
                     int timeoutMs, long startMs) {
        if (window == null || listener == null) {
            return;
        }
        // 旧版这里不回调；现在回报 MISSING 让播放页能显示原因，纯壳下更好排查。
        window.post(new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void stop(ViewGroup window) {
    }

    @Override
    public long position(ViewGroup window) {
        return 0L;
    }

    @Override
    public long duration(ViewGroup window) {
        return 0L;
    }

    @Override
    public boolean playing(ViewGroup window) {
        return false;
    }

    @Override
    public boolean paused(ViewGroup window) {
        return false;
    }

    @Override
    public void pause(ViewGroup window) {
    }

    @Override
    public void resume(ViewGroup window) {
    }

    @Override
    public void seekTo(ViewGroup window, long positionMs) {
    }

    @Override
    public boolean hasPicture(ViewGroup window) {
        return false;
    }

    @Override
    public boolean diskLine(SourceCatalog.PlayLine line, SourceCatalog.Episode episode) {
        return false;
    }

    @Override
    public String diskShare(String url, String flag) {
        return null;
    }

    @Override
    public void diskAuth(Activity activity, FrameLayout host, boolean force, final SourceCatalog.AuthListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public boolean diskAuthVisible() {
        return false;
    }

    @Override
    public void diskAuthCancel() {
    }

    @Override
    public void diskAuthConceal() {
    }

    @Override
    public void diskAuthDismiss() {
    }

    @Override
    public void setDiskLoggedIn(Runnable action) {
    }

    @Override
    public void diskPublish(Context context, String sourceKey) {
    }

    @Override
    public DiskLocation diskLocate(SourceCatalog.PlayLine line, SourceCatalog.Episode episode, int episodeIndex) {
        return DiskLocation.failed(SourceCatalog.MISSING, "");
    }

    @Override
    public void diskKeep(Activity activity, String share, int episodeIndex, String film,
                         final SourceCatalog.KeepListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void diskTransfer(Activity activity, String share, int episodeIndex, String film,
                             final SourceCatalog.PlayListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }

    @Override
    public void diskPlaySaved(Activity activity, String fid, final SourceCatalog.PlayListener listener) {
        fail(activity, listener, new Runnable() {
            @Override
            public void run() {
                listener.onError(SourceCatalog.MISSING);
            }
        });
    }
}
