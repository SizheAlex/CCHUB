package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** One line under a poster. Overflow ends in an ellipsis until the poster is focused. */
final class CoverLabel extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final CaptionScroll caption = new CaptionScroll();
    private String text = "";
    private float coverWidth = 1f;
    private boolean focused;
    private boolean posted;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            posted = false;
            invalidate();
        }
    };

    CoverLabel(Context context) {
        super(context);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    void setCaption(String value) {
        String next = value == null ? "" : value;
        if (next.equals(text)) {
            return;
        }
        text = next;
        invalidate();
    }

    void setTextSizePx(float px) {
        if (paint.getTextSize() == px) {
            return;
        }
        paint.setTextSize(px);
        invalidate();
    }

    void setFace(Typeface face) {
        if (paint.getTypeface() == face) {
            return;
        }
        paint.setTypeface(face);
        invalidate();
    }

    void setTextColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    void setShadow(float radius, int color) {
        paint.setShadowLayer(radius, 0f, 0f, color);
    }

    void setCoverWidth(float width) {
        if (Math.abs(coverWidth - width) < 0.5f) {
            return;
        }
        coverWidth = Math.max(1f, width);
        invalidate();
    }

    void setFocused(boolean value) {
        if (focused == value) {
            return;
        }
        focused = value;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float baseline = -paint.getFontMetrics().ascent;
        canvas.save();
        canvas.clipRect(0f, 0f, coverWidth, getHeight());
        boolean live = caption.draw(canvas, paint, text, 0f, baseline, coverWidth, focused, false);
        canvas.restore();
        if (live && !posted) {
            posted = true;
            postOnAnimation(tick);
        }
    }
}

/** Scrolls an overflowing caption twice, then returns to the ellipsis. */
final class CaptionScroll {
    private static final float SPEED = 80f;
    private static final String DOTS = "…";

    private String text = "";
    private String clipped = "";
    private float textSize = -1f;
    private float textWidth;
    private float limit = -1f;
    private float gap = 48f;
    private boolean overflow;
    private boolean focused;
    private boolean finished;
    private long start;

    boolean draw(Canvas canvas, Paint paint, String value, float x, float baseline, float width,
                 boolean focus, boolean center) {
        String next = value == null ? "" : value;
        float size = paint.getTextSize();
        boolean textChanged = !next.equals(text);
        if (textChanged || Math.abs(width - limit) > 0.5f || Math.abs(size - textSize) > 0.5f) {
            text = next;
            textSize = size;
            limit = width;
            textWidth = paint.measureText(text);
            overflow = textWidth > width + 1f;
            gap = Math.max(48f, width * 0.33f);
            clipped = overflow ? ellipsize(paint, width) : text;
        }
        boolean rising = focus && !focused;
        focused = focus;
        if (textChanged || rising) {
            finished = false;
            start = SystemClock.uptimeMillis();
        }
        if (!focus || !overflow) {
            finished = false;
            drawStill(canvas, paint, x, baseline, width, center);
            return false;
        }
        if (finished) {
            drawStill(canvas, paint, x, baseline, width, center);
            return false;
        }
        float distance = textWidth + gap;
        float travel = (SystemClock.uptimeMillis() - start) / 1000f * SPEED;
        if (travel >= distance * 2f) {
            finished = true;
            drawStill(canvas, paint, x, baseline, width, center);
            return false;
        }
        float offset = travel % distance;
        Paint.Align previous = paint.getTextAlign();
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.save();
        canvas.clipRect(x, baseline - size, x + width, baseline + size);
        canvas.drawText(text, x - offset, baseline, paint);
        canvas.drawText(text, x - offset + distance, baseline, paint);
        canvas.restore();
        paint.setTextAlign(previous);
        return true;
    }

    private void drawStill(Canvas canvas, Paint paint, float x, float baseline, float width, boolean center) {
        Paint.Align previous = paint.getTextAlign();
        if (center) {
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(overflow ? clipped : text, x + width / 2f, baseline, paint);
        } else {
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(overflow ? clipped : text, x, baseline, paint);
        }
        paint.setTextAlign(previous);
    }

    private String ellipsize(Paint paint, float width) {
        int end = text.length();
        while (end > 0 && paint.measureText(text.substring(0, end) + DOTS) > width) {
            end -= 1;
        }
        return (end <= 0 ? "" : text.substring(0, end)) + DOTS;
    }
}
