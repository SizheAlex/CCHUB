package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

/**
 * Shown while a play address is still being fetched. The ring keeps moving,
 * and the rate is this app's own receive speed, sampled twice a second.
 */
final class LoadPanel extends View {
    private static final long SAMPLE_MS = 500L;
    private final Typeface regular;
    private final Typeface medium;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ring = new RectF();
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() != VISIBLE) {
                ticking = false;
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (now - sampledAt >= SAMPLE_MS) {
                rate = sample(now);
                sampledAt = now;
                setContentDescription(caption + "，" + rate);
            }
            invalidate();
            postOnAnimation(this);
        }
    };
    private String caption;
    private String rate;
    private boolean ticking;
    private long spinStart;
    private long sampledAt;
    private long lastBytes = -1L;
    private long lastAt;

    LoadPanel(Context context, Typeface regular, Typeface medium) {
        super(context);
        this.regular = regular;
        this.medium = medium;
        caption = Text.of(context, R.string.load_default);
        rate = Text.of(context, R.string.load_rate_idle);
        setWillNotDraw(false);
        setFocusable(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        GradientDrawable card = new GradientDrawable();
        card.setCornerRadius(16f);
        card.setColor(0xE61A1D21);
        card.setStroke(1, 0x66FFFFFF);
        setBackground(card);
    }

    void show(String message) {
        String next = tidy(message, Text.of(getContext(), R.string.load_default));
        boolean same = next.equals(caption) && getVisibility() == VISIBLE;
        caption = next;
        if (!same) {
            rate = Text.of(getContext(), R.string.load_rate_idle);
            lastBytes = -1L;
            lastAt = 0L;
            sampledAt = 0L;
            spinStart = SystemClock.uptimeMillis();
        }
        setContentDescription(caption + "，" + rate);
        setVisibility(VISIBLE);
        if (!ticking) {
            ticking = true;
            postOnAnimation(tick);
        }
    }

    void hide() {
        ticking = false;
        removeCallbacks(tick);
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0x33FFFFFF);
        ring.set(cx - 22f, 48f, cx + 22f, 92f);
        canvas.drawArc(ring, 0f, 360f, false, paint);
        paint.setColor(Color.WHITE);
        float turn = ((SystemClock.uptimeMillis() - spinStart) % 900L) / 900f * 360f;
        canvas.drawArc(ring, turn, 100f, false, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(medium);
        paint.setTextSize(28f);
        paint.setColor(Color.WHITE);
        canvas.drawText(caption, cx, 150f, paint);
        paint.setTypeface(regular);
        paint.setTextSize(22f);
        paint.setColor(0xFFD0D0D0);
        canvas.drawText(rate, cx, 196f, paint);
    }

    private String sample(long now) {
        int uid = getContext().getApplicationInfo().uid;
        long bytes = TrafficStats.getUidRxBytes(uid);
        if (bytes < 0L) {
            bytes = TrafficStats.getTotalRxBytes();
        }
        if (bytes < 0L) {
            return Text.of(getContext(), R.string.load_rate_idle);
        }
        if (lastBytes < 0L || now <= lastAt) {
            lastBytes = bytes;
            lastAt = now;
            return Text.of(getContext(), R.string.load_rate_idle);
        }
        long delta = bytes - lastBytes;
        long elapsed = now - lastAt;
        lastBytes = bytes;
        lastAt = now;
        if (delta < 0L || elapsed <= 0L) {
            return Text.of(getContext(), R.string.load_rate_idle);
        }
        return Text.of(getContext(), R.string.load_rate, formatRate(delta * 1000L / elapsed));
    }

    private static String tidy(String message, String fallback) {
        String value = message == null ? "" : message.trim();
        while (value.endsWith("…") || value.endsWith(".") || value.endsWith("。")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        return value.length() == 0 ? fallback : value;
    }

    private static String formatRate(long bytesPerSec) {
        if (bytesPerSec < 0L) {
            bytesPerSec = 0L;
        }
        if (bytesPerSec >= 1000L * 1000L) {
            return String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1000000d);
        }
        if (bytesPerSec >= 1000L) {
            return (bytesPerSec / 1000L) + " KB/s";
        }
        return bytesPerSec + " B/s";
    }
}
