package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

/** 播放页底部的进度条：快进/快退、暂停切换、自动隐藏与定时刷新。 */
final class PlaybackTransport {
    private static final int TRANSPORT_MS = 4000;
    private static final long SEEK_STEP_MS = 10000L;
    private static final int TRACK_LEFT = 168;
    private static final int TRACK_WIDTH = 1532;
    private static final float TRACK_Y = 897f;

    private final PlayPicker host;
    private final FrameLayout window;
    private final TransportBar transport;
    private boolean transportOn;
    private boolean transportPaused;
    private long transportAt;
    private long transportDuration;
    private long transportPinUntil;
    private long transportPauseUntil;
    private long lastSeekAt;
    private final Runnable hideTransportLater = new Runnable() {
        @Override
        public void run() {
            hideTransport();
        }
    };
    private final Runnable transportTick = new Runnable() {
        @Override
        public void run() {
            if (!transportOn) {
                return;
            }
            refreshTransport();
            host.postDelayed(this, 250L);
        }
    };

    PlaybackTransport(PlayPicker host, FrameLayout window, Typeface regular) {
        this.host = host;
        this.window = window;
        transport = new TransportBar(host.getContext(), regular);
        transport.setVisibility(View.GONE);
    }

    /** The bar view. The host adds it to its own hierarchy. */
    View view() {
        return transport;
    }

    /** A new episode started: forget the paused state and show the bar once. */
    void showForNewEpisode() {
        transportPaused = false;
        transportPinUntil = 0L;
        showTransport();
    }

    void seekBy(int direction, int repeat) {
        if (host.sourcesOpen() || direction == 0) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (repeat > 0 && now - lastSeekAt < 160L) {
            showTransport();
            return;
        }
        lastSeekAt = now;
        long step = SEEK_STEP_MS;
        if (repeat >= 16) {
            step = 60000L;
        } else if (repeat >= 8) {
            step = 30000L;
        }
        long length = SourceCatalog.duration(window);
        long position = now < transportPinUntil ? transportAt : SourceCatalog.position(window);
        long next = position + (long) direction * step;
        if (next < 0L) {
            next = 0L;
        }
        if (length > 0L && next > length) {
            next = length;
        }
        SourceCatalog.seekTo(window, next);
        transportAt = next;
        transportDuration = length;
        transportPinUntil = now + 900L;
        showTransport();
    }

    void togglePlayback() {
        if (host.sourcesOpen()) {
            return;
        }
        if (SourceCatalog.playing(window)) {
            SourceCatalog.pause(window);
            transportPaused = true;
        } else {
            SourceCatalog.resume(window);
            transportPaused = false;
        }
        transportPinUntil = 0L;
        transportPauseUntil = SystemClock.uptimeMillis() + 500L;
        showTransport();
    }

    private void showTransport() {
        if (host.sourcesOpen()) {
            return;
        }
        host.hideChrome();
        transportOn = true;
        transport.setVisibility(View.VISIBLE);
        transport.bringToFront();
        host.removeCallbacks(hideTransportLater);
        if (!transportPaused) {
            host.postDelayed(hideTransportLater, TRANSPORT_MS);
        }
        host.removeCallbacks(transportTick);
        refreshTransport();
        host.postDelayed(transportTick, 250L);
    }

    void hideTransport() {
        transportOn = false;
        if (transport != null) {
            transport.setVisibility(View.GONE);
        }
        host.removeCallbacks(hideTransportLater);
        host.removeCallbacks(transportTick);
    }

    private void refreshTransport() {
        long now = SystemClock.uptimeMillis();
        if (now >= transportPinUntil) {
            transportAt = SourceCatalog.position(window);
        }
        long length = SourceCatalog.duration(window);
        if (length > 0L) {
            transportDuration = length;
        }
        if (now >= transportPauseUntil) {
            if (SourceCatalog.playing(window)) {
                transportPaused = false;
            } else if (SourceCatalog.paused(window)) {
                transportPaused = true;
            }
        }
        if (transportPaused) {
            host.removeCallbacks(hideTransportLater);
        }
        transport.invalidate();
    }

    /** Playback bar: next-action glyph, track, knob, and time left. */
    private final class TransportBar extends View {
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint played = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint time = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable playIcon;
        private final Drawable pauseIcon;
        private android.graphics.Bitmap fade;

        TransportBar(Context context, Typeface regular) {
            super(context);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            track.setColor(Color.WHITE);
            track.setStrokeWidth(4f);
            track.setStrokeCap(Paint.Cap.BUTT);
            played.setColor(0xFFC23232);
            played.setStrokeWidth(6f);
            played.setStrokeCap(Paint.Cap.BUTT);
            knobFill.setColor(0xFFC23232);
            knobRing.setStyle(Paint.Style.STROKE);
            knobRing.setStrokeWidth(3f);
            knobRing.setColor(Color.WHITE);
            time.setColor(Color.WHITE);
            time.setTextSize(24f);
            time.setTypeface(regular);
            playIcon = loadIcon(context, "ic_transport_play");
            pauseIcon = loadIcon(context, "ic_transport_pause");
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (fade == null || fade.isRecycled()) {
                fade = bakeFade();
            }
            canvas.drawBitmap(fade, null, new android.graphics.RectF(
                    0f, 700f, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT), shade);
            Drawable icon = transportPaused ? playIcon : pauseIcon;
            if (icon != null) {
                icon.setBounds(100, 869, 156, 925);
                icon.draw(canvas);
            }
            float end = TRACK_LEFT + TRACK_WIDTH * fraction();
            canvas.drawLine(TRACK_LEFT, TRACK_Y, TRACK_LEFT + TRACK_WIDTH, TRACK_Y, track);
            if (end > TRACK_LEFT) {
                canvas.drawLine(TRACK_LEFT, TRACK_Y, end, TRACK_Y, played);
            }
            canvas.drawCircle(end, TRACK_Y, 13.5f, knobFill);
            canvas.drawCircle(end, TRACK_Y, 13.5f, knobRing);
            Paint.FontMetrics metrics = time.getFontMetrics();
            canvas.drawText(clock(timeLeft()), 1725f, 877f - metrics.ascent, time);
        }

        private long timeLeft() {
            if (transportDuration <= 0L) {
                return 0L;
            }
            long left = transportDuration - Math.max(0L, transportAt);
            return left < 0L ? 0L : left;
        }

        private float fraction() {
            if (transportDuration <= 0L || transportAt <= 0L) {
                return 0f;
            }
            float value = transportAt / (float) transportDuration;
            if (value < 0f) {
                return 0f;
            }
            return value > 1f ? 1f : value;
        }

        private android.graphics.Bitmap bakeFade() {
            int height = 256;
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    1, height, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setShader(new LinearGradient(0f, 0f, 0f, height, 0x00000000, 0xCC000000, Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, 1f, height, fill);
            return bitmap;
        }
    }

    @SuppressWarnings("deprecation")
    private static Drawable loadIcon(Context context, String name) {
        int id = context.getResources().getIdentifier(name, "drawable", context.getPackageName());
        if (id == 0) {
            return null;
        }
        return context.getResources().getDrawable(id);
    }

    private static String clock(long ms) {
        if (ms < 0L) {
            ms = 0L;
        }
        long total = ms / 1000L;
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }
}
