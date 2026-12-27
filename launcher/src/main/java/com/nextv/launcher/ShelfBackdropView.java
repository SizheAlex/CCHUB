package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;

/**
 * 架子背景只贴一张已经烘焙好的整屏图。
 * 卡片横滑时这一层不再重画，只参与合成。
 */
final class ShelfBackdropView extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dst = new Rect(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT);
    private Bitmap picture;

    ShelfBackdropView(Context context) {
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

    Bitmap picture() {
        return picture;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (picture == null || picture.isRecycled()) {
            return;
        }
        canvas.drawBitmap(picture, null, dst, paint);
    }
}
