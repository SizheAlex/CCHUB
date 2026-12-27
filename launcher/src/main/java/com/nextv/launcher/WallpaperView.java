package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;

/**
 * 首页壁纸单独成层。卡片横滑只改封面位移，不必每帧再把整屏壁纸画一遍。
 */
final class WallpaperView extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final Rect dst = new Rect(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT);
    private Bitmap picture;

    WallpaperView(Context context) {
        super(context);
        setWillNotDraw(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setPicture(Bitmap next) {
        if (picture == next) {
            return;
        }
        picture = next;
        invalidate();
    }

    /** 从片库/搜索回来时图没换，硬件层仍要重画，否则会空一帧黑底。 */
    void showPicture(Bitmap next) {
        picture = next;
        setVisibility(next != null ? VISIBLE : INVISIBLE);
        if (next != null) {
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (picture == null || picture.isRecycled()) {
            return;
        }
        int width = picture.getWidth();
        int height = picture.getHeight();
        float scale = Math.max(DesignScaleLayout.DESIGN_WIDTH / (float) width,
                DesignScaleLayout.DESIGN_HEIGHT / (float) height);
        int cropWidth = Math.round(DesignScaleLayout.DESIGN_WIDTH / scale);
        int cropHeight = Math.round(DesignScaleLayout.DESIGN_HEIGHT / scale);
        int left = Math.max(0, (width - cropWidth) / 2);
        int top = Math.max(0, (height - cropHeight) / 2);
        src.set(left, top, Math.min(width, left + cropWidth), Math.min(height, top + cropHeight));
        canvas.drawBitmap(picture, src, dst, paint);
    }
}
