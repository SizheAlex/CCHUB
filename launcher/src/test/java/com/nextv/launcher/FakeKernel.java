package com.nextv.launcher;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 按脚本回调的假内核，给 {@link PlaybackController} 状态机测试用。
 * <p>
 * 所有回调都是同步的（测试里没有主线程 Looper），并且在调用方法时立刻发生；
 * 想模拟“稍后才回来”的回调，用 {@link #hold} 把它们先攒起来，再 {@link #release()}。
 * 每次调用都记进 {@link #calls}，测试用它断言调用顺序。
 */
final class FakeKernel extends NullKernel {

    /** 一条线路的脚本：resolve 成功给什么地址，play 是连上还是失败。 */
    static final class Script {
        final String resolvedUrl;
        final String resolveError;
        final boolean playConnects;
        final String playError;

        private Script(String resolvedUrl, String resolveError, boolean playConnects, String playError) {
            this.resolvedUrl = resolvedUrl;
            this.resolveError = resolveError;
            this.playConnects = playConnects;
            this.playError = playError;
        }

        static Script connects(String url) {
            return new Script(url, null, true, null);
        }

        static Script resolveFails(String message) {
            return new Script(null, message, false, null);
        }

        static Script playFails(String url, String message) {
            return new Script(url, null, false, message);
        }
    }

    final List<String> calls = new ArrayList<String>();

    /** 按 episode.url 查脚本；没有脚本的地址 resolve 直接失败。 */
    private final java.util.Map<String, Script> scripts = new java.util.HashMap<String, Script>();

    /** lines() 要回报的线路；null 表示回报 onError(linesError)。 */
    SourceCatalog.PlayLine[] lines;
    boolean linesDone = true;
    String linesError = "no lines";

    /** 为 true 时回调先进队列，由 release() 逐个放出。 */
    boolean hold;
    private final List<Runnable> pending = new ArrayList<Runnable>();

    /** 最近一次 play 用的窗口与超时，测试用来区分探测窗口和正式窗口。 */
    ViewGroup lastPlayWindow;
    int lastPlayTimeout;
    long lastPlayStart;
    String lastPlayUrl;
    /** 最近一次 play 交给内核的监听器；测试用它模拟播放中的缓冲回调。 */
    SourceCatalog.PlayListener lastPlayListener;
    boolean diskLoggedIn;
    final List<ViewGroup> stopped = new ArrayList<ViewGroup>();

    FakeKernel script(String episodeUrl, Script script) {
        scripts.put(episodeUrl, script);
        return this;
    }

    void release() {
        List<Runnable> run = new ArrayList<Runnable>(pending);
        pending.clear();
        for (Runnable r : run) {
            r.run();
        }
    }

    int pendingCount() {
        return pending.size();
    }

    private void deliver(Runnable callback) {
        if (hold) {
            pending.add(callback);
        } else {
            callback.run();
        }
    }

    // ---- 线路与解析 ----

    @Override
    public void lines(Activity activity, String title, String year, final SourceCatalog.LineListener listener) {
        calls.add("lines:" + title);
        deliver(new Runnable() {
            @Override
            public void run() {
                if (lines == null) {
                    listener.onError(linesError);
                } else {
                    listener.onLines(lines, linesDone);
                }
            }
        });
    }

    @Override
    public void cancelLines() {
        calls.add("cancelLines");
    }

    @Override
    public void resolve(Activity activity, String sourceKey, String flag, final String url,
                        final SourceCatalog.PlayListener listener) {
        calls.add("resolve:" + url);
        final Script script = scripts.get(url);
        deliver(new Runnable() {
            @Override
            public void run() {
                if (script == null || script.resolveError != null) {
                    listener.onError(script == null ? "no script for " + url : script.resolveError);
                } else {
                    listener.onPlay(script.resolvedUrl, "");
                }
            }
        });
    }

    // ---- 播放器 ----

    @Override
    public void play(ViewGroup window, final String url, String headers, final SourceCatalog.PlayListener listener,
                     int timeoutMs, long startMs) {
        calls.add("play:" + url + "@" + timeoutMs);
        lastPlayWindow = window;
        lastPlayTimeout = timeoutMs;
        lastPlayStart = startMs;
        lastPlayUrl = url;
        lastPlayListener = listener;
        Script found = null;
        for (Script s : scripts.values()) {
            if (url != null && url.equals(s.resolvedUrl)) {
                found = s;
                break;
            }
        }
        final Script script = found;
        deliver(new Runnable() {
            @Override
            public void run() {
                if (script != null && script.playConnects) {
                    listener.onPlay(url, "");
                } else {
                    listener.onError(script == null ? "no player script for " + url : script.playError);
                }
            }
        });
    }

    @Override
    public void stop(ViewGroup window) {
        calls.add("stop");
        stopped.add(window);
    }

    @Override
    public long position(ViewGroup window) {
        return 0L;
    }

    // ---- 网盘 ----

    @Override
    public boolean diskLine(SourceCatalog.PlayLine line, SourceCatalog.Episode episode) {
        return line != null && LineGroup.isDisk(line.group);
    }

    @Override
    public void diskAuth(Activity activity, FrameLayout host, boolean force, final SourceCatalog.AuthListener listener) {
        calls.add("diskAuth:" + (force ? "force" : "soft"));
        deliver(new Runnable() {
            @Override
            public void run() {
                if (diskLoggedIn) {
                    listener.onReady();
                } else {
                    listener.onCancel();
                }
            }
        });
    }

    @Override
    public void diskAuthDismiss() {
        calls.add("diskAuthDismiss");
    }

    @Override
    public DiskLocation diskLocate(SourceCatalog.PlayLine line, SourceCatalog.Episode episode, int episodeIndex) {
        calls.add("diskLocate:" + (episode == null ? "" : episode.url));
        Script script = episode == null ? null : scripts.get(episode.url);
        if (script != null && script.resolvedUrl != null) {
            return DiskLocation.toPlay(script.resolvedUrl, "", "");
        }
        return DiskLocation.failed(script == null ? "no script" : script.resolveError, "");
    }

    @Override
    public void diskPublish(android.content.Context context, String sourceKey) {
        calls.add("diskPublish:" + sourceKey);
    }
}
