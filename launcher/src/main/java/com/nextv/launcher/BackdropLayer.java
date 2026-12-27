package com.nextv.launcher;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;

/**
 * 架子背景先烘焙成一张不透明整屏图：底色、横图、左右遮罩和底部渐隐一次画完。
 * 卡片横滑时只合成这一层；换图时两张烘焙图交叉淡入淡出。
 */
final class BackdropLayer {
    private static final long BACKDROP_HOLD_MS = 8000L;
    private static final long BACKDROP_FADE_MS = 800L;
    private static final int FILL = 0xFF647083;
    private static final int DIM_LEFT = 0xCC000000;
    private static final int DIM_RIGHT = 0x33000000;
    private static final int FADE_BOTTOM = 0xCC000000;

    private final LauncherScreen screen;
    private ShelfBackdropView backdropBack;
    private ShelfBackdropView backdropFront;
    private ValueAnimator backdropAnimator;
    private String backdropId = "";
    private String[] backdropUrls = new String[0];
    private int backdropCursor;
    private int backdropTicket;
    private final Runnable backdropTick = new Runnable() {
        @Override
        public void run() {
            advanceBackdrop();
        }
    };

    BackdropLayer(LauncherScreen screen) {
        this.screen = screen;
    }

    void holdBackdrop() {
        backdropTicket++;
        screen.removeCallbacks(backdropTick);
        if (backdropAnimator != null) {
            backdropAnimator.cancel();
            backdropAnimator = null;
        }
    }

    String landscapeCover(String id) {
        if (id == null || !id.equals(backdropId) || backdropUrls.length == 0) {
            return "";
        }
        return backdropUrls[0];
    }

    void showBackdrop(String id, String[] urls) {
        if (!screen.shelfOpen() || id == null) {
            return;
        }
        if (id.equals(backdropId)) {
            if (!screen.playPageOpen() && backdropUrls.length > 1) {
                screen.removeCallbacks(backdropTick);
                screen.postDelayed(backdropTick, BACKDROP_HOLD_MS);
            }
            return;
        }
        ensureBackdrop();
        backdropId = id;
        backdropUrls = urls == null ? new String[0] : urls;
        backdropCursor = 0;
        screen.removeCallbacks(backdropTick);
        if (screen.playPageOpen() || backdropUrls.length == 0) {
            fadeBackdrop(null);
            return;
        }
        fadeBackdrop(backdropUrls[0]);
        if (backdropUrls.length > 1) {
            screen.postDelayed(backdropTick, BACKDROP_HOLD_MS);
        }
    }

    private void advanceBackdrop() {
        if (!screen.shelfOpen() || screen.playPageOpen() || backdropUrls.length < 2) {
            return;
        }
        backdropCursor = (backdropCursor + 1) % backdropUrls.length;
        fadeBackdrop(backdropUrls[backdropCursor]);
        screen.postDelayed(backdropTick, BACKDROP_HOLD_MS);
    }

    void clearBackdrop() {
        backdropTicket++;
        backdropId = "";
        backdropUrls = new String[0];
        backdropCursor = 0;
        screen.removeCallbacks(backdropTick);
        if (backdropAnimator != null) {
            backdropAnimator.cancel();
            backdropAnimator = null;
        }
        if (backdropBack != null) {
            backdropBack.setAlpha(0f);
            backdropFront.setAlpha(0f);
            hideIdleBackdrop();
        }
    }

    void restoreShelfBackdrop() {
        if (!screen.shelfOpen()) {
            return;
        }
        if (backdropUrls.length == 0) {
            fadeBackdrop(null);
            return;
        }
        int index = Math.min(backdropCursor, backdropUrls.length - 1);
        fadeBackdrop(backdropUrls[index]);
        if (backdropUrls.length > 1) {
            screen.removeCallbacks(backdropTick);
            screen.postDelayed(backdropTick, BACKDROP_HOLD_MS);
        }
    }

    void ensureBackdrop() {
        if (backdropBack != null) {
            return;
        }
        backdropBack = new ShelfBackdropView(screen.getContext());
        backdropFront = new ShelfBackdropView(screen.getContext());
        backdropBack.setAlpha(0f);
        backdropFront.setAlpha(0f);
        int width = DesignScaleLayout.DESIGN_WIDTH;
        int height = DesignScaleLayout.DESIGN_HEIGHT;
        FrameLayout host = screen.chromeHost();
        if (host == null) {
            host = screen;
        }
        host.addView(backdropBack, 0, LauncherScreen.params(0, 0, width, height));
        host.addView(backdropFront, 1, LauncherScreen.params(0, 0, width, height));
        hideIdleBackdrop();
    }

    void fadeBackdrop(final String url) {
        ensureBackdrop();
        final int ticket = ++backdropTicket;
        if (url == null || url.length() == 0) {
            bakeAsync(ticket, null);
            return;
        }
        PosterLoader.loadBackdropBitmap(screen, url, new PosterLoader.Ready() {
            @Override
            public void onReady(Bitmap source) {
                if (ticket != backdropTicket || !screen.shelfOpen() || screen.playPageOpen()) {
                    return;
                }
                bakeAsync(ticket, source);
            }
        });
    }

    private void bakeAsync(final int ticket, final Bitmap source) {
        Tasks.io("shelf-backdrop", new Runnable() {
            @Override
            public void run() {
                final Bitmap baked = bake(source);
                Tasks.main(new Runnable() {
                    @Override
                    public void run() {
                        showBaked(ticket, baked);
                    }
                });
            }
        });
    }

    private void showBaked(int ticket, Bitmap baked) {
        if (ticket != backdropTicket || !screen.shelfOpen() || screen.playPageOpen() || baked == null) {
            return;
        }
        ShelfBackdropView incoming = backdropBack.getAlpha() <= backdropFront.getAlpha()
                ? backdropBack : backdropFront;
        ShelfBackdropView outgoing = incoming == backdropBack ? backdropFront : backdropBack;
        incoming.setPicture(baked);
        // 已经有一张底图时直接换上，避免两张 1920 图交叉淡入淡出把弱 GPU 拖到 20ms 以上。
        if (outgoing.getAlpha() > 0.01f && outgoing.getVisibility() == View.VISIBLE) {
            incoming.setAlpha(1f);
            incoming.setVisibility(View.VISIBLE);
            outgoing.setAlpha(0f);
            hideIdleBackdrop();
            return;
        }
        animateBackdrop(incoming, 1f, outgoing, 0f);
    }

    private void animateBackdrop(final ShelfBackdropView first, final float firstEnd,
            final ShelfBackdropView second, final float secondEnd) {
        if (backdropAnimator != null) {
            ValueAnimator previous = backdropAnimator;
            backdropAnimator = null;
            previous.cancel();
        }
        final float firstStart = first.getAlpha();
        final float secondStart = second.getAlpha();
        if (Math.abs(firstStart - firstEnd) < 0.01f && Math.abs(secondStart - secondEnd) < 0.01f) {
            first.setAlpha(firstEnd);
            second.setAlpha(secondEnd);
            hideIdleBackdrop();
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(BACKDROP_FADE_MS);
        animator.setInterpolator(LauncherScreen.MOTION);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                first.setAlpha(firstStart + (firstEnd - firstStart) * t);
                second.setAlpha(secondStart + (secondEnd - secondStart) * t);
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (backdropAnimator != animation) {
                    return;
                }
                hideIdleBackdrop();
            }
        });
        backdropAnimator = animator;
        first.setVisibility(View.VISIBLE);
        second.setVisibility(View.VISIBLE);
        animator.start();
    }

    private void hideIdleBackdrop() {
        hideIfClear(backdropBack);
        hideIfClear(backdropFront);
    }

    private static void hideIfClear(View view) {
        if (view != null && view.getAlpha() <= 0.01f) {
            view.setVisibility(View.GONE);
        }
    }

    /** 把底色、横图、左右遮罩和底部渐隐画进一张图，之后只贴图。 */
    static Bitmap bake(Bitmap source) {
        int width = DesignScaleLayout.DESIGN_WIDTH;
        int height = DesignScaleLayout.DESIGN_HEIGHT;
        Bitmap baked = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(baked);
        canvas.drawColor(FILL);
        if (source != null && !source.isRecycled()) {
            Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
            int srcW = source.getWidth();
            int srcH = source.getHeight();
            float scale = Math.max(width / (float) srcW, height / (float) srcH);
            int cropW = Math.round(width / scale);
            int cropH = Math.round(height / scale);
            int left = Math.max(0, (srcW - cropW) / 2);
            int top = Math.max(0, (srcH - cropH) / 2);
            Rect src = new Rect(left, top, Math.min(srcW, left + cropW), Math.min(srcH, top + cropH));
            canvas.drawBitmap(source, src, new Rect(0, 0, width, height), image);
        }
        Paint shade = new Paint(Paint.FILTER_BITMAP_FLAG);
        Bitmap dim = horizontalShade(DIM_LEFT, DIM_RIGHT);
        canvas.drawBitmap(dim, null, new Rect(0, 0, width, height), shade);
        dim.recycle();
        Bitmap fade = verticalShade(0x00000000, FADE_BOTTOM);
        canvas.drawBitmap(fade, null, new Rect(0, 0, width, height), shade);
        fade.recycle();
        return baked;
    }

    private static Bitmap horizontalShade(int left, int right) {
        Bitmap bitmap = Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0f, 0f, 256f, 0f, left, right, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, 256f, 1f, paint);
        return bitmap;
    }

    private static Bitmap verticalShade(int top, int bottom) {
        Bitmap bitmap = Bitmap.createBitmap(1, 256, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0f, 0f, 0f, 256f, top, bottom, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, 1f, 256f, paint);
        return bitmap;
    }
}
