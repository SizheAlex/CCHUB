package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;

/** Fits a 1920×1080 design canvas onto the television, letterboxed if needed. */
final class DesignScaleLayout extends FrameLayout {
    static final int DESIGN_WIDTH = 1920;
    static final int DESIGN_HEIGHT = 1080;
    /** 70% black across the whole window, behind the scaled launcher canvas. */
    private static final int BACKDROP = 0xB3000000;

    DesignScaleLayout(Context context) {
        super(context);
        setBackgroundColor(BACKDROP);
        setClipChildren(false);
        setClipToPadding(false);
    }

    /** 视频 SurfaceView 要透过窗口看到背后的画面，这时不能再铺那层 70% 黑。 */
    void setVideoHole(boolean hole) {
        setBackgroundColor(hole ? 0x00000000 : BACKDROP);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int childWidth = MeasureSpec.makeMeasureSpec(DESIGN_WIDTH, MeasureSpec.EXACTLY);
        int childHeight = MeasureSpec.makeMeasureSpec(DESIGN_HEIGHT, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(childWidth, childHeight);
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.setScaleX(1f);
            child.setScaleY(1f);
            child.setTranslationX(0f);
            child.setTranslationY(0f);
            child.layout(0, 0, DESIGN_WIDTH, DESIGN_HEIGHT);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        float scale = Math.min(getWidth() / (float) DESIGN_WIDTH, getHeight() / (float) DESIGN_HEIGHT);
        float dx = (getWidth() - DESIGN_WIDTH * scale) / 2f;
        float dy = (getHeight() - DESIGN_HEIGHT * scale) / 2f;
        canvas.save();
        if (dx != 0f || dy != 0f) {
            canvas.translate(dx, dy);
        }
        if (scale != 1f) {
            canvas.scale(scale, scale);
        }
        super.dispatchDraw(canvas);
        canvas.restore();
    }
}
