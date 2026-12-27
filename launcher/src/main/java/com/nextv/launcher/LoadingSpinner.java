package com.nextv.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** 顺时针转的刷新图标：箭头画在弧线顺时针方向的末端，和转动方向一致。 */
final class LoadingSpinner extends View {
    private static final float START = -60f;
    private static final float SWEEP = 300f;
    private final int icon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final RectF oval = new RectF();
    private final ValueAnimator turn = ValueAnimator.ofFloat(0f, 360f);
    private float angle;

    LoadingSpinner(Context context, int icon, float stroke) {
        super(context);
        this.icon = icon;
        setLayerType(LAYER_TYPE_HARDWARE, null);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        turn.setDuration(1000L);
        turn.setRepeatCount(ValueAnimator.INFINITE);
        turn.setInterpolator(new LinearInterpolator());
        turn.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                angle = (Float) animation.getAnimatedValue();
                // 图标只画一次，转动交给硬件层，扫源时不必每帧重画整页。
                setRotation(angle);
            }
        });
    }

    void setInk(int color) {
        if (paint.getColor() == color) {
            return;
        }
        paint.setColor(color);
        invalidate();
    }

    void spin(boolean on) {
        if (on && getVisibility() == VISIBLE) {
            if (!turn.isStarted()) {
                turn.start();
            }
        } else if (turn.isStarted()) {
            turn.cancel();
            angle = 0f;
            setRotation(0f);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        turn.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = icon / 2f - paint.getStrokeWidth();
        canvas.save();
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(oval, START, SWEEP, false, paint);
        // 屏幕坐标 y 向下，角度增大就是顺时针；末端切线方向 (-sin, cos) 即箭头朝向。
        double end = Math.toRadians(START + SWEEP);
        float cos = (float) Math.cos(end);
        float sin = (float) Math.sin(end);
        float tipX = cx + r * cos;
        float tipY = cy + r * sin;
        float tx = -sin;
        float ty = cos;
        float len = icon * 0.24f;
        float wide = icon * 0.2f;
        arrow.reset();
        arrow.moveTo(tipX - tx * len + cos * wide, tipY - ty * len + sin * wide);
        arrow.lineTo(tipX, tipY);
        arrow.lineTo(tipX - tx * len - cos * wide, tipY - ty * len - sin * wide);
        canvas.drawPath(arrow, paint);
        canvas.restore();
    }
}
