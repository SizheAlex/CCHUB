package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * 影视仓首页入口卡的封面：16:9 的渐变底，正中一枚奶白色的立体图标，带柔和投影。
 */
final class HubCover {
    static final int SEARCH = 0;
    static final int MANAGE = 1;
    private static final int WIDTH = 640;
    private static final int HEIGHT = 360;
    /** 立体图标按 640×360 画好后整体缩到这个比例，绕画面中心缩。 */
    private static final float ICON_SCALE = 0.64f;
    private static final int CREAM_TOP = 0xFFFFFBF5;
    private static final int CREAM_BOTTOM = 0xFFEADFD0;
    private static final Bitmap[] CACHE = new Bitmap[2];

    private HubCover() {
    }

    static Drawable drawable(Context context, int kind) {
        if (context == null || kind < SEARCH || kind > MANAGE) {
            return null;
        }
        synchronized (CACHE) {
            if (CACHE[kind] == null || CACHE[kind].isRecycled()) {
                CACHE[kind] = kind == SEARCH ? composeSearch() : composeManage();
            }
            return new BitmapDrawable(context.getResources(), CACHE[kind]);
        }
    }

    /** 暖橙底上一把放大镜：镜片透出底色，手柄接在镜圈外沿。 */
    private static Bitmap composeSearch() {
        Bitmap out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        paintGround(canvas, new int[]{0xFFF6BC52, 0xFFE0904F, 0xFFCC6C4C});
        canvas.save();
        canvas.scale(ICON_SCALE, ICON_SCALE, WIDTH / 2f, HEIGHT / 2f);

        float cx = 292f;
        float cy = 156f;
        float ring = 82f;
        float ringWidth = 30f;
        float handleWidth = 40f;
        float reach = ring - ringWidth / 2f + handleWidth / 2f;
        float startX = cx + reach * 0.7071f;
        float startY = cy + reach * 0.7071f;
        float endX = 424f;
        float endY = 290f;

        Paint shadow = shadowPaint(0x6A7A3418);
        shadow.setStrokeWidth(handleWidth);
        canvas.drawLine(startX, startY, endX, endY, shadow);
        shadow.setStrokeWidth(ringWidth);
        canvas.drawCircle(cx, cy, ring, shadow);

        Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        glass.setShader(new LinearGradient(0f, cy - ring, 0f, cy + ring,
                0x40FFF3E0, 0x14FFF3E0, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, ring - ringWidth / 2f, glass);
        Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(6f);
        inner.setColor(0x26803A1C);
        canvas.drawCircle(cx, cy, ring - ringWidth / 2f - 3f, inner);

        Paint handle = creamStroke(handleWidth, startY - 20f, endY + 20f);
        canvas.drawLine(startX, startY, endX, endY, handle);
        Paint rim = creamStroke(ringWidth, cy - ring - ringWidth, cy + ring + ringWidth);
        canvas.drawCircle(cx, cy, ring, rim);
        Paint shine = shinePaint();
        canvas.drawCircle(cx, cy, ring + ringWidth / 2f - 2f, shine);
        canvas.restore();
        return out;
    }

    /** 玫红底上一只铃铛：顶上小圆钮，钟身是一圈粗线，底下半圆的铃舌。 */
    private static Bitmap composeManage() {
        Bitmap out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        paintGround(canvas, new int[]{0xFFF2737A, 0xFFDC4558, 0xFFB72F4A});
        canvas.save();
        canvas.scale(ICON_SCALE, ICON_SCALE, WIDTH / 2f, HEIGHT / 2f);

        float stroke = 30f;
        Path body = new Path();
        body.moveTo(226f, 248f);
        body.cubicTo(256f, 216f, 262f, 192f, 262f, 160f);
        body.cubicTo(262f, 112f, 288f, 88f, 320f, 88f);
        body.cubicTo(352f, 88f, 378f, 112f, 378f, 160f);
        body.cubicTo(378f, 192f, 384f, 216f, 414f, 248f);
        body.close();
        RectF knob = new RectF(304f, 46f, 336f, 78f);
        RectF clapper = new RectF(290f, 244f, 350f, 304f);
        float top = 46f;
        float bottom = 304f;

        Paint shadow = shadowPaint(0x6A6E1424);
        shadow.setStrokeWidth(stroke);
        shadow.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(body, shadow);
        shadow.setStyle(Paint.Style.FILL);
        canvas.drawOval(knob, shadow);
        canvas.drawArc(clapper, 0f, 180f, true, shadow);

        Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        glass.setShader(new LinearGradient(0f, 88f, 0f, 248f,
                0x40FFF0F0, 0x14FFF0F0, Shader.TileMode.CLAMP));
        canvas.drawPath(body, glass);

        Paint fill = creamStroke(stroke, top, bottom);
        fill.setStyle(Paint.Style.FILL);
        canvas.drawOval(knob, fill);
        canvas.drawArc(clapper, 0f, 180f, true, fill);
        Paint rim = creamStroke(stroke, top, bottom);
        rim.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(body, rim);
        canvas.restore();
        return out;
    }

    private static void paintGround(Canvas canvas, int[] colors) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0f, 0f, 0f, HEIGHT, colors, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, WIDTH, HEIGHT, paint);
        paint.setShader(new RadialGradient(WIDTH / 2f, 0f, 360f,
                0x2EFFF4D8, 0x00FFF4D8, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, WIDTH, HEIGHT, paint);
    }

    private static Paint shadowPaint(int color) {
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setStyle(Paint.Style.STROKE);
        shadow.setStrokeCap(Paint.Cap.ROUND);
        shadow.setColor(CREAM_BOTTOM);
        shadow.setShadowLayer(22f, 0f, 14f, color);
        return shadow;
    }

    private static Paint creamStroke(float width, float top, float bottom) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setShader(new LinearGradient(0f, top, 0f, bottom, CREAM_TOP, CREAM_BOTTOM, Shader.TileMode.CLAMP));
        return paint;
    }

    private static Paint shinePaint() {
        Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
        shine.setStyle(Paint.Style.STROKE);
        shine.setStrokeWidth(3f);
        shine.setColor(0xB3FFFFFF);
        return shine;
    }
}
