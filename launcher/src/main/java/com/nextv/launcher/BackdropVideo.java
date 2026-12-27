package com.nextv.launcher;

import android.content.Context;
import android.graphics.PixelFormat;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 首页的视频背景：静音循环，铺满 1920×1080（多出的部分居中裁掉）。
 * 用 SurfaceView，视频帧由独立图层提交，不再每来一帧就唤醒界面线程。
 * TextureView 会把 30fps 背景和 50Hz 卡片动画绑在同一套刷新上，横滑就会一顿一顿。
 * 不显示的时候直接释放播放器，把解码器让给别的应用和自家播放。
 * <p>
 * 这台盒子的 mediaserver 忙的时候，new / setDataSource / reset / release 都可能阻塞好几秒，
 * 放主线程会 ANR，所以全部排到一条后台线程上按顺序执行；回调仍然回到主线程。
 */
final class BackdropVideo implements SurfaceHolder.Callback {
    interface Listener {
        void onVideoLive(boolean live);
    }

    /** 刚开机时 mediaserver 可能还没就绪，打开失败就隔一会儿再试。 */
    private static final long RETRY_MS = 2000L;
    private static final int RETRY_LIMIT = 8;
    private static final long STALL_MS = 8000L;
    private int retries;
    private boolean rendering;
    private int videoWidth;
    private int videoHeight;
    private Listener listener;
    /** 打开后迟迟不出画面（开机时会卡在 prepare 不报错），当作失败重来。 */
    private final Runnable stall = new Runnable() {
        @Override
        public void run() {
            if (path != null && !rendering) {
                Notice.warn(Notice.ART, "backdrop video stalled");
                release();
                view.setAlpha(0f);
                scheduleRetry();
            }
        }
    };
    private final Runnable retry = new Runnable() {
        @Override
        public void run() {
            if (wanted != null && path == null) {
                open();
            }
        }
    };
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final SurfaceView view;
    private Surface surface;
    private MediaPlayer player;
    /** 正在播或正在打开的文件。 */
    private String path;
    private String wanted;
    /** 每次打开或释放都加一；过期的异步结果据此丢弃。 */
    private int generation;

    BackdropVideo(Context context) {
        view = new SurfaceView(context);
        view.setZOrderMediaOverlay(false);
        view.getHolder().setFormat(PixelFormat.OPAQUE);
        view.getHolder().addCallback(this);
        view.setAlpha(0f);
        view.setVisibility(View.INVISIBLE);
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (videoWidth > 0 && videoHeight > 0) {
                    crop(videoWidth, videoHeight);
                }
            }
        });
    }

    void setListener(Listener next) {
        listener = next;
    }

    View view() {
        return view;
    }

    boolean live() {
        return rendering;
    }

    /** null 表示停掉。 */
    void play(String next) {
        if (next == null || !next.equals(wanted)) {
            retries = 0;
        }
        wanted = next;
        if (next == null) {
            release();
            view.animate().cancel();
            view.setAlpha(0f);
            view.setVisibility(View.INVISIBLE);
            return;
        }
        if (next.equals(path)) {
            return;
        }
        release();
        view.animate().cancel();
        view.setAlpha(0f);
        view.setVisibility(View.VISIBLE);
        open();
    }

    private void open() {
        if (wanted == null || surface == null || path != null) {
            return;
        }
        final String target = wanted;
        final Surface out = surface;
        final int token = ++generation;
        path = target;
        rendering = false;
        view.removeCallbacks(stall);
        view.postDelayed(stall, STALL_MS);
        WORKER.execute(new Runnable() {
            @Override
            public void run() {
                final MediaPlayer media;
                try {
                    media = new MediaPlayer();
                } catch (Exception exception) {
                    Notice.warn(Notice.ART, "backdrop video", exception);
                    failed(token);
                    return;
                }
                try {
                    listen(media, token);
                    media.setSurface(out);
                    media.setDataSource(target);
                    media.setLooping(true);
                    media.setVolume(0f, 0f);
                } catch (Exception exception) {
                    Notice.warn(Notice.ART, "backdrop video", exception);
                    media.release();
                    failed(token);
                    return;
                }
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != generation) {
                            discard(media);
                            return;
                        }
                        player = media;
                        WORKER.execute(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    media.prepareAsync();
                                } catch (Exception exception) {
                                    Notice.warn(Notice.ART, "backdrop prepare", exception);
                                }
                            }
                        });
                    }
                });
            }
        });
    }

    /** 打开失败：清掉记着的路径，下次 play 同一个文件还能重试。 */
    private void failed(final int token) {
        view.post(new Runnable() {
            @Override
            public void run() {
                if (token == generation) {
                    path = null;
                    scheduleRetry();
                }
            }
        });
    }

    private void scheduleRetry() {
        view.removeCallbacks(retry);
        if (wanted != null && retries < RETRY_LIMIT) {
            retries++;
            view.postDelayed(retry, RETRY_MS);
        }
    }

    private void listen(MediaPlayer media, final int token) {
        media.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(final MediaPlayer mp) {
                if (token != generation) {
                    return;
                }
                WORKER.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            mp.start();
                        } catch (Exception exception) {
                            Notice.warn(Notice.ART, "backdrop start", exception);
                        }
                    }
                });
            }
        });
        media.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
            @Override
            public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
                if (token == generation) {
                    videoWidth = width;
                    videoHeight = height;
                    crop(width, height);
                }
            }
        });
        media.setOnInfoListener(new MediaPlayer.OnInfoListener() {
            @Override
            public boolean onInfo(MediaPlayer mp, int what, int extra) {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && token == generation) {
                    retries = 0;
                    rendering = true;
                    view.removeCallbacks(stall);
                    view.animate().cancel();
                    // SurfaceView 透明度在部分盒子上不生效，淡入淡出交给上面的静帧层。
                    view.setAlpha(1f);
                    setLive(true);
                }
                return false;
            }
        });
        media.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                Notice.warn(Notice.ART, "backdrop video error " + what + "/" + extra);
                if (token == generation) {
                    release();
                    view.setAlpha(0f);
                    scheduleRetry();
                }
                return true;
            }
        });
    }

    private void release() {
        generation++;
        path = null;
        boolean wasLive = rendering;
        rendering = false;
        view.removeCallbacks(stall);
        if (wasLive) {
            setLive(false);
        }
        MediaPlayer old = player;
        player = null;
        if (old != null) {
            discard(old);
        }
    }

    private void setLive(boolean live) {
        if (listener != null) {
            listener.onVideoLive(live);
        }
    }

    private static void discard(final MediaPlayer media) {
        WORKER.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    media.reset();
                } catch (Exception ignored) {
                }
                media.release();
            }
        });
    }

    /** 画面比窗口更宽或更高时，把 SurfaceView 放大并居中，多出的部分由父布局裁掉。 */
    private void crop(int width, int height) {
        int viewWidth = view.getWidth();
        int viewHeight = view.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            View parent = (View) view.getParent();
            if (parent != null) {
                viewWidth = parent.getWidth();
                viewHeight = parent.getHeight();
            }
        }
        if (width <= 0 || height <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        float scale = Math.max(viewWidth / (float) width, viewHeight / (float) height);
        int drawWidth = Math.round(width * scale);
        int drawHeight = Math.round(height * scale);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (params == null) {
            return;
        }
        int left = (viewWidth - drawWidth) / 2;
        int top = (viewHeight - drawHeight) / 2;
        if (params.width == drawWidth && params.height == drawHeight
                && params.leftMargin == left && params.topMargin == top) {
            return;
        }
        params.width = drawWidth;
        params.height = drawHeight;
        params.leftMargin = left;
        params.topMargin = top;
        view.setLayoutParams(params);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surface = holder.getSurface();
        bindSurface();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        surface = holder.getSurface();
        bindSurface();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        release();
        view.setAlpha(0f);
        surface = null;
    }

    /** Surface 重建后把还在播的解码器重新绑上去，否则画面会停在黑帧。 */
    private void bindSurface() {
        final MediaPlayer current = player;
        final Surface out = surface;
        if (current != null && out != null) {
            WORKER.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        current.setSurface(out);
                    } catch (Exception exception) {
                        Notice.warn(Notice.ART, "backdrop surface", exception);
                    }
                }
            });
            if (rendering) {
                view.setAlpha(1f);
                setLive(true);
            }
            return;
        }
        open();
    }
}
