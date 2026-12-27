package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/** 播放页各块共用的页签常量、颜色和静态小工具。 */
final class PickerStyle {
    /** 四个页签的名字资源，下标即 TAB_*。 */
    static final int[] TAB_NAMES = {R.string.tab_direct, R.string.tab_quark, R.string.tab_baidu, R.string.tab_xunlei};
    static final int TAB_DIRECT = 0;
    static final int TAB_QUARK = 1;
    static final int TAB_BAIDU = 2;
    static final int TAB_XUNLEI = 3;
    static final int FOCUS_TEXT = 0xFF1A1D21;
    static final int CHIP = 0xB3667286;
    static final int IDLE_FILL = 0xFF404040;
    static final int FOCUS_FILL = 0xFF5A5A5A;

    /**
     * (mode, fill) → 模板 Drawable。bind() 每次按键都会给几十个视图设背景；复用模板的 ConstantState
     * 只分配一个轻量外壳，不再重新构造颜色/圆角/描边。注意不能直接共享同一个实例：
     * 多个 View 会争抢它的 bounds。
     */
    private static final SparseArray<GradientDrawable> PLATES = new SparseArray<GradientDrawable>();

    private PickerStyle() {
    }

    static String tabName(Context context, int tab) {
        return Text.of(context, TAB_NAMES[tab]);
    }

    /**
     * 详情页所有可聚焦块共用的三种状态，按钮、选集、筛选、地址完全一致：
     * 常态灰底白字；选中（当前集、当前分组、当前地址、主按钮、已追更）白底深字；
     * 焦点在原底色外加一圈白环，环与底之间留一道缝，所以落在白底上也看得见。
     */
    private static final java.util.WeakHashMap<TextView, Integer> PAINTED =
            new java.util.WeakHashMap<TextView, Integer>();

    static void paint(TextView view, boolean selected, boolean focused) {
        int key = (selected ? 1 : 0) + (focused ? 2 : 0);
        Integer previous = PAINTED.get(view);
        if (previous != null && previous.intValue() == key) {
            return;
        }
        PAINTED.put(view, Integer.valueOf(key));
        view.setTextColor(selected ? FOCUS_TEXT : Color.WHITE);
        view.setBackground(plate(selected, focused));
    }

    static int fill(boolean selected, boolean focused) {
        return selected ? Color.WHITE : (focused ? FOCUS_FILL : IDLE_FILL);
    }

    static Drawable plate(boolean selected, boolean focused) {
        int key = (selected ? 1 : 0) + (focused ? 2 : 0);
        GradientDrawable template = PLATES.get(key);
        if (template == null) {
            template = new GradientDrawable();
            template.setCornerRadius(focused ? 7f : 10f);
            template.setColor(fill(selected, focused));
            PLATES.put(key, template);
        }
        Drawable.ConstantState state = template.getConstantState();
        Drawable body = state == null ? template : state.newDrawable();
        return focused ? new Ring(body) : body;
    }

    /** White focus ring on the view's edge; the plate itself is inset behind a dark gap. */
    private static final class Ring extends Drawable {
        private static final float STROKE = 3f;
        private static final int INSET = 7;
        private final Drawable body;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF edge = new android.graphics.RectF();

        Ring(Drawable body) {
            this.body = body;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(STROKE);
            paint.setColor(Color.WHITE);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            body.setBounds(bounds.left + INSET, bounds.top + INSET, bounds.right - INSET, bounds.bottom - INSET);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            edge.set(b.left + STROKE / 2f, b.top + STROKE / 2f, b.right - STROKE / 2f, b.bottom - STROKE / 2f);
            canvas.drawRoundRect(edge, 12f, 12f, paint);
            body.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    static TextView text(Context context, String value, int size, Typeface face, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTypeface(face);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setIncludeFontPadding(false);
        view.setSingleLine(true);
        return view;
    }

    static FrameLayout.LayoutParams params(int left, int top, int width, int height) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
        lp.leftMargin = left;
        lp.topMargin = top;
        return lp;
    }

    /** Disk tabs list sources, the same way the direct tab does. Episodes stay on the strip. */
    static boolean fileTab(int shown) {
        return false;
    }

    static int tabForGroup(int group) {
        if (group == LineGroup.QUARK) {
            return TAB_QUARK;
        }
        if (group == LineGroup.BAIDU) {
            return TAB_BAIDU;
        }
        if (group == LineGroup.XUNLEI) {
            return TAB_XUNLEI;
        }
        return TAB_DIRECT;
    }

    static int groupForTab(int shown) {
        if (shown == TAB_QUARK) {
            return LineGroup.QUARK;
        }
        if (shown == TAB_BAIDU) {
            return LineGroup.BAIDU;
        }
        if (shown == TAB_XUNLEI) {
            return LineGroup.XUNLEI;
        }
        return LineGroup.DIRECT;
    }

    /** Ignore text views added after the page is built. Playback is allowed to add the video view. */
    static void dropForeignText(final ViewGroup host) {
        host.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, final View child) {
                if (!(child instanceof TextView)) {
                    return;
                }
                host.post(new Runnable() {
                    @Override
                    public void run() {
                        if (child.getParent() == host) {
                            host.removeView(child);
                        }
                    }
                });
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
            }
        });
    }

    /** Design background: default slate with a clear-to-80% black falloff toward the bottom. */
    static final class PlayGround extends Drawable {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private android.graphics.Bitmap shade;

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            canvas.drawColor(0xFF647083);
            if (shade == null || shade.isRecycled()) {
                shade = bakeFalloff();
            }
            canvas.drawBitmap(shade, null, bounds, paint);
        }

        private static android.graphics.Bitmap bakeFalloff() {
            int height = 256;
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(1, height, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setShader(new LinearGradient(0f, 0f, 0f, height, 0x00000000, 0xCC000000, Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, 1f, height, fill);
            return bitmap;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}
