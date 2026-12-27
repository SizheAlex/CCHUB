package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;

/**
 * 全屏或大面积渐变先烘焙成一条小图，绘制时只拉伸贴图。
 * 弱 GPU 上实时 LinearGradient 铺满 1920×1080 会吃掉整帧预算。
 */
final class ShadeView extends View {
    private static final int SAMPLES = 256;

    private final boolean horizontal;
    private final int[] colors;
    private final float[] stops;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final Rect dst = new Rect();
    private Bitmap shade;

    static ShadeView leftRight(Context context, int... colors) {
        return new ShadeView(context, true, colors, null);
    }

    static ShadeView leftRight(Context context, int[] colors, float[] stops) {
        return new ShadeView(context, true, colors, stops);
    }

    static ShadeView topBottom(Context context, int... colors) {
        return new ShadeView(context, false, colors, null);
    }

    static ShadeView topBottom(Context context, int[] colors, float[] stops) {
        return new ShadeView(context, false, colors, stops);
    }

    private ShadeView(Context context, boolean horizontal, int[] colors, float[] stops) {
        super(context);
        this.horizontal = horizontal;
        this.colors = colors;
        this.stops = stops;
        setWillNotDraw(false);
        // 渐变本身不变。钉在硬件层上，旁边卡片或焦点动画时只合成，不再每帧拉伸贴图。
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        bake();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (shade == null || shade.isRecycled()) {
            bake();
        }
        if (shade == null) {
            return;
        }
        dst.set(0, 0, getWidth(), getHeight());
        canvas.drawBitmap(shade, src, dst, paint);
    }

    private void bake() {
        int width = horizontal ? SAMPLES : 1;
        int height = horizontal ? 1 : SAMPLES;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        float x1 = horizontal ? SAMPLES : 0f;
        float y1 = horizontal ? 0f : SAMPLES;
        fill.setShader(new LinearGradient(0f, 0f, x1, y1, colors, stops, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, width, height, fill);
        if (shade != null && shade != bitmap && !shade.isRecycled()) {
            shade.recycle();
        }
        shade = bitmap;
        src.set(0, 0, width, height);
    }
}
