package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.media.MediaPlayer;
import android.view.PixelCopy;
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
    private boolean readable;
    private FirstFrame firstFrame;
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
    private final Runnable showSurface = new Runnable() {
        @Override
        public void run() {
            if (wanted != null) {
                view.setVisibility(View.VISIBLE);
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
    private volatile int generation;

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

    SurfaceView view() {
        return view;
    }

    boolean live() {
        return rendering;
    }

    boolean canCapture() {
        return rendering && readable;
    }

    /** 返回首页时先让静帧画完。SurfaceView 一旦可见，系统就可能先铺一层黑底。 */
    void play(String next, WallpaperView cover) {
        if (next == null ? wanted == null : next.equals(wanted)) {
            return;
        }
        wanted = next;
        retries = 0;
        cover.removeCallbacks(showSurface);
        cover.afterNextDraw(next == null ? null : showSurface);
        release();
        view.setVisibility(View.INVISIBLE);
    }

    private void open() {
        if (wanted == null || view.getVisibility() != View.VISIBLE
                || surface == null || !surface.isValid() || path != null) {
            return;
        }
        final String target = wanted;
        final Surface out = surface;
        final int token = ++generation;
        path = target;
        view.removeCallbacks(stall);
        view.postDelayed(stall, STALL_MS);
        WORKER.execute(new Runnable() {
            @Override
            public void run() {
                if (token != generation) {
                    return;
                }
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
                if (token != generation) {
                    media.release();
                    return;
                }
                Tasks.main(new Runnable() {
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
                                if (token != generation) {
                                    return;
                                }
                                try {
                                    media.prepareAsync();
                                } catch (Exception exception) {
                                    Notice.warn(Notice.ART, "backdrop prepare", exception);
                                    failed(token);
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
        Tasks.main(new Runnable() {
            @Override
            public void run() {
                if (token == generation) {
                    release();
                    scheduleRetry();
                }
            }
        });
    }

    private void scheduleRetry() {
        view.removeCallbacks(retry);
        if (wanted != null && surface != null && retries < RETRY_LIMIT) {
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
                        if (token != generation) {
                            return;
                        }
                        try {
                            mp.start();
                        } catch (Exception exception) {
                            Notice.warn(Notice.ART, "backdrop start", exception);
                            failed(token);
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
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && token == generation
                        && mp == player && !rendering && firstFrame == null) {
                    firstFrame = new FirstFrame();
                    firstFrame.run();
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
        readable = false;
        view.removeCallbacks(stall);
        view.removeCallbacks(retry);
        if (firstFrame != null) {
            view.removeCallbacks(firstFrame);
            firstFrame = null;
        }
        view.setAlpha(0f);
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
        View parent = (View) view.getParent();
        if (parent == null) {
            return;
        }
        int viewWidth = parent.getWidth();
        int viewHeight = parent.getHeight();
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
        open();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // 尺寸变化不需要重绑或重启播放器。
        surface = holder.getSurface();
        open();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        surface = null;
        // 没有输出时不继续解码。重建后只接受新播放器的首帧。
        release();
    }

    /** 仅在当前播放器报告 MEDIA_INFO_VIDEO_RENDERING_START 后使用，每次起播独立判断。 */
    static final class FrameProbe {
        private static final int MIN_PROGRESS_MS = 800;
        private int attempts;
        private int noData;
        private boolean receivedFrame;
        private int blackSamples;
        private int firstPosition = -1;

        boolean ready(int result, boolean hasPicture) {
            attempts++;
            if (result == PixelCopy.SUCCESS) {
                receivedFrame = true;
                return hasPicture;
            }
            // 读到过暗帧之后，不能仅凭后来的读取错误撤掉封面。
            if (receivedFrame) {
                return false;
            }
            // 硬件直出的视频不一定进入可复制的缓冲区。给普通 Surface 留出首帧入队时间，
            // 连续六次无数据（按下方间隔约 800ms）才采用播放器的首帧信号。
            noData = result == PixelCopy.ERROR_SOURCE_NO_DATA ? noData + 1 : 0;
            return noData >= 6 || (attempts >= 5 && (result == PixelCopy.ERROR_SOURCE_INVALID
                    || result == PixelCopy.ERROR_UNKNOWN || result == PixelCopy.ERROR_DESTINATION_INVALID));
        }

        // 有些硬件图层会返回 SUCCESS，但复制出的每个像素都是纯黑。
        // 仅在连续纯黑时对比播放进度。渐亮、暗景或一次读取失败都会打断这轮判断。
        boolean needsPosition(boolean solidBlack) {
            if (!solidBlack) {
                blackSamples = 0;
                firstPosition = -1;
                return false;
            }
            blackSamples++;
            // 避开刚起播的零时刻，约 1.3 秒后复核。只有进度不足时才再查，最多四次。
            return blackSamples == 2 || blackSamples == 7 || blackSamples == 11 || blackSamples == 15;
        }

        boolean advanced(int positionMs) {
            if (positionMs < 0 || firstPosition < 0 || positionMs < firstPosition) {
                firstPosition = positionMs;
                return false;
            }
            return positionMs - firstPosition >= MIN_PROGRESS_MS;
        }
    }

    /** 仅在起播时检查画面。每次打开只用一张小图，旧 Surface 的回调不能撤掉新封面。 */
    private final class FirstFrame implements Runnable, PixelCopy.OnPixelCopyFinishedListener {
        private final Bitmap sample = Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888);
        private final FrameProbe probe = new FrameProbe();

        @Override
        public void run() {
            if (firstFrame != this) {
                return;
            }
            try {
                PixelCopy.request(surface, sample, this, view.getHandler());
            } catch (IllegalArgumentException error) {
                onPixelCopyFinished(PixelCopy.ERROR_SOURCE_INVALID);
            }
        }

        @Override
        public void onPixelCopyFinished(int result) {
            if (!current()) {
                return;
            }
            if (probe.ready(result, result == PixelCopy.SUCCESS && VideoStill.hasPicture(sample))) {
                reveal(result == PixelCopy.SUCCESS);
                return;
            }
            if (probe.needsPosition(result == PixelCopy.SUCCESS && solidBlack())) {
                checkPosition();
                return;
            }
            waitForPicture();
        }

        private boolean current() {
            return firstFrame == this && surface != null && surface.isValid();
        }

        private boolean solidBlack() {
            for (int y = 0; y < sample.getHeight(); y++) {
                for (int x = 0; x < sample.getWidth(); x++) {
                    if ((sample.getPixel(x, y) & 0x00ffffff) != 0) {
                        return false;
                    }
                }
            }
            return true;
        }

        private void checkPosition() {
            final int token = generation;
            final MediaPlayer media = player;
            WORKER.execute(() -> {
                if (token != generation) {
                    return;
                }
                int position = -1;
                try {
                    if (media.isPlaying()) {
                        position = media.getCurrentPosition();
                    }
                } catch (IllegalStateException ignored) {
                    // 播放器在切页时可能已经停止。
                }
                final int measured = position;
                Tasks.main(() -> {
                    if (!current()) {
                        return;
                    }
                    if (probe.advanced(measured)) {
                        reveal(false);
                    } else {
                        waitForPicture();
                    }
                });
            });
        }

        private void reveal(boolean canCopy) {
            firstFrame = null;
            sample.recycle();
            view.removeCallbacks(stall);
            retries = 0;
            readable = canCopy;
            rendering = true;
            view.setAlpha(1f);
            setLive(true);
        }

        private void waitForPicture() {
            // 片头渐亮时降低检查频率。持续黑屏且无法确认播放进度时保留封面。
            if (probe.attempts < 16) {
                view.postDelayed(this, probe.attempts < 5 ? 80L : 480L);
            } else if (probe.receivedFrame) {
                release();
                view.setVisibility(View.INVISIBLE);
            }
        }
    }
}
