package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * 把海报裁成最终显示尺寸并预先切好圆角。GPU 每帧只贴图，不再 clipPath。
 */
final class PosterFace {
    private PosterFace() {
    }

    static Bitmap cover(Bitmap src, int width, int height, float radius) {
        if (src == null || src.isRecycled() || width <= 0 || height <= 0) {
            return null;
        }
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.save();
        if (radius > 0f) {
            Path path = new Path();
            path.addRoundRect(new RectF(0f, 0f, width, height), radius, radius, Path.Direction.CW);
            canvas.clipPath(path);
        }
        float scale = Math.max(width / (float) src.getWidth(), height / (float) src.getHeight());
        float drawnW = src.getWidth() * scale;
        float drawnH = src.getHeight() * scale;
        RectF dst = new RectF((width - drawnW) / 2f, (height - drawnH) / 2f,
                (width + drawnW) / 2f, (height + drawnH) / 2f);
        canvas.drawBitmap(src, null, dst, paint);
        canvas.restore();
        return out;
    }

    static Bitmap screen(Bitmap src) {
        return cover(src, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT, 0f);
    }

    static void recycle(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    static void recycleAll(java.util.Map<String, Bitmap> faces) {
        if (faces == null) {
            return;
        }
        for (Bitmap bitmap : faces.values()) {
            recycle(bitmap);
        }
        faces.clear();
    }
}
