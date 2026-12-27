package com.nextv.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Right-hand quick settings panel that slides over the launcher column.
 */
final class QuickPanel {
    private static final long QUICK_MS = 160L;
    private static final int QUICK_TOP = 110;
    private static final int QUICK_PITCH = 96;
    static final int ROW_LEFT = 1472;
    static final int ROW_WIDTH = 400;
    /** 列表右边缘。右上角图标的右边距跟这条线对齐。 */
    static final int ROW_RIGHT = ROW_LEFT + ROW_WIDTH;
    private static final int STATUS_GAP = 16;
    private static final int QUICK_STATUS = 0xFFA5F97B;
    private static final int QUICK_STATUS_ON = 0xFF2E7D32;

    private final LauncherScreen screen;
    private final Fonts fonts;
    private FrameLayout overlay;
    private View quickScrim;
    private View quickCursor;
    private QuickRow[] quickRows;
    private ValueAnimator quickAnimator;
    private ValueAnimator quickFocusAnimator;
    private ValueAnimator quickNudgeAnimator;
    private int quickIndex;
    private int quickDirection;
    private float quickFocus;
    private boolean quickHeld;
    private boolean quickCruise;
    private boolean quickPending;
    private boolean quickOpen;
    private float columnReveal = 1f;

    QuickPanel(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    float columnReveal() {
        return columnReveal;
    }

    void attachScrim() {
        overlay = new FrameLayout(screen.getContext());
        overlay.setClipChildren(false);
        overlay.setVisibility(View.GONE);
        // 单独一层挂在桌面内容之上。启动时父层是 GONE，子视图要等第一次打开再挂上去才会画像素。
        screen.addView(overlay, LauncherScreen.params(0, 0,
                DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        quickScrim = ShadeView.leftRight(screen.getContext(),
                new int[]{Color.TRANSPARENT, 0x80000000, 0xCC000000},
                new float[]{0f, 0.47971f, 1f});
    }

    boolean isOpen() {
        return quickOpen;
    }

    /** “配置地址”这一行的下标；行数随设备状态变化，所以不能写死。 */
    private int configIndex = -1;
    private int backgroundIndex = -1;
    private int sourceIndex = -1;
    private int homeIndex = -1;

    boolean isConfigSelected() {
        return quickRows != null && quickIndex == configIndex;
    }

    boolean isBackgroundSelected() {
        return quickRows != null && quickIndex == backgroundIndex;
    }

    boolean isSourceSelected() {
        return quickRows != null && quickIndex == sourceIndex;
    }

    boolean isHomeSelected() {
        return quickOpen && quickRows != null && quickIndex == homeIndex;
    }

    void refreshHome() {
        if (quickOpen && quickRows != null) {
            quickRows[homeIndex].setHomeEnabled(HomeMode.enabled(screen.getContext()));
        }
    }

    void setBackgroundRow() {
        if (quickRows == null || backgroundIndex < 0 || backgroundIndex >= quickRows.length) {
            return;
        }
        quickRows[backgroundIndex].setLabel(Text.of(screen.getContext(), R.string.quick_background), backgroundKind());
    }

    private String backgroundKind() {
        return Text.of(screen.getContext(), HomeBackdrop.videoMode(screen.getContext())
                ? R.string.background_video : R.string.background_image);
    }

    void setConfigRow(String url, String status) {
        if (quickRows == null || configIndex < 0 || configIndex >= quickRows.length) {
            return;
        }
        String label = url == null || url.length() == 0 ? Text.of(screen.getContext(), R.string.config_address) : url;
        quickRows[configIndex].setLabel(label, status);
    }

    void toggle() {
        setQuickOpen(!quickOpen);
    }

    void close() {
        if (quickOpen) {
            setQuickOpen(false);
        }
    }

    void press(int direction, boolean repeat) {
        if (!quickOpen || quickRows == null) {
            return;
        }
        quickHeld = true;
        quickDirection = direction;
        int next = quickIndex + direction;
        if (next < 0 || next >= quickRows.length) {
            quickCruise = false;
            quickPending = false;
            if (!repeat) {
                nudgeQuick(direction);
            }
            return;
        }
        if (repeat) {
            quickCruise = true;
            if (quickFocusAnimator == null) {
                beginQuickStep(direction);
            }
            return;
        }
        quickCruise = false;
        if (quickFocusAnimator == null) {
            beginQuickStep(direction);
        } else {
            quickPending = true;
        }
    }

    void release() {
        quickHeld = false;
        quickCruise = false;
    }

    void addQuickPanel() {
        // 行内容来自真实设备状态；读不到的项不显示。
        java.util.ArrayList<QuickItem> items = new java.util.ArrayList<QuickItem>();
        items.add(new QuickItem(R.drawable.ic_settings, Text.of(screen.getContext(), R.string.quick_settings), null));
        backgroundIndex = items.size();
        items.add(new QuickItem(R.drawable.ic_wallpaper, Text.of(screen.getContext(), R.string.quick_background),
                backgroundKind()));
        sourceIndex = items.size();
        items.add(new QuickItem(R.drawable.ic_play, Text.of(screen.getContext(), R.string.quick_source_priority),
                null));
        homeIndex = items.size();
        items.add(new QuickItem(R.drawable.ic_home, Text.of(screen.getContext(), R.string.quick_home), ""));
        DeviceStatus.Row network = DeviceStatus.network(screen.getContext());
        if (network != null) {
            items.add(new QuickItem(R.drawable.ic_wifi, network.title, network.status));
        }
        items.add(new QuickItem(R.drawable.ic_cast, DeviceStatus.deviceName(screen.getContext()), Text.of(screen.getContext(), R.string.quick_castable)));
        configIndex = items.size();
        items.add(new QuickItem(R.drawable.ic_library, Text.of(screen.getContext(), R.string.config_address), Text.of(screen.getContext(), R.string.config_unset)));
        DeviceStatus.Row storage = DeviceStatus.removableStorage(screen.getContext());
        if (storage != null) {
            items.add(new QuickItem(R.drawable.ic_usb, storage.title, storage.status));
        }
        quickRows = new QuickRow[items.size()];
        for (int i = 0; i < items.size(); i++) {
            quickRows[i] = new QuickRow(items.get(i), QUICK_TOP + QUICK_PITCH * i, i == homeIndex);
        }
        GradientDrawable cursorFace = new GradientDrawable();
        cursorFace.setCornerRadius(44f);
        cursorFace.setColor(Color.WHITE);
        quickCursor = new View(screen.getContext());
        quickCursor.setBackground(cursorFace);
        quickIndex = 0;
        quickFocus = 0f;
        setQuickOpen(false);
    }

    private void setQuickOpen(boolean open) {
        if (!screen.chromeReady) {
            quickOpen = open;
            showQuick(open);
            return;
        }
        if (quickAnimator != null) {
            quickAnimator.removeAllListeners();
            quickAnimator.cancel();
            quickAnimator = null;
        }
        quickOpen = open;
        release();
        quickPending = false;
        cancelQuickMotion();
        if (open) {
            quickIndex = 0;
            quickFocus = 0f;
            refreshHome();
            placeQuick();
            showQuick(true);
        }
        final float from = columnReveal;
        final float to = open ? 0f : 1f;
        if (from == to) {
            applyColumnReveal(to);
            if (!open) {
                showQuick(false);
            }
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(MenuColumn.MENU_MS);
        animator.setInterpolator(LauncherScreen.MOTION);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float amount = (float) animation.getAnimatedValue();
                applyColumnReveal(LauncherScreen.lerp(from, to, amount));
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled || animation != quickAnimator) {
                    return;
                }
                quickAnimator = null;
                applyColumnReveal(to);
                if (!open) {
                    showQuick(false);
                }
            }
        });
        quickAnimator = animator;
        animator.start();
    }

    private boolean overlayArmed;

    private void showQuick(boolean shown) {
        if (shown) {
            overlay.setVisibility(View.VISIBLE);
            overlay.bringToFront();
            armOverlay();
            return;
        }
        overlay.setVisibility(View.GONE);
    }

    /** 父层从 GONE 变为可见后再挂子视图，否则这台盒子上子视图占位但不画。 */
    private void armOverlay() {
        if (overlayArmed || quickRows == null) {
            return;
        }
        overlayArmed = true;
        overlay.addView(quickScrim, LauncherScreen.params(960, 0, 960, DesignScaleLayout.DESIGN_HEIGHT));
        for (int i = 0; i < quickRows.length; i++) {
            quickRows[i].attachPlate(overlay);
        }
        overlay.addView(quickCursor, LauncherScreen.params(ROW_LEFT, QUICK_TOP, ROW_WIDTH, 72));
        for (int i = 0; i < quickRows.length; i++) {
            quickRows[i].attachContent(overlay);
        }
        placeQuick();
    }

    private void applyColumnReveal(float amount) {
        columnReveal = amount;
        screen.syncColumnScrim();
        screen.cardHost().setAlpha(amount);
        screen.menu.layoutMenu(screen.menuFocus());
        overlay.setAlpha(1f - amount);
    }

    private void beginQuickStep(int direction) {
        int next = quickIndex + direction;
        if (next < 0 || next >= quickRows.length) {
            quickPending = false;
            return;
        }
        cancelQuickNudge();
        final float from = quickFocus;
        final float to = next;
        quickIndex = next;
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(QUICK_MS);
        animator.setInterpolator(LauncherScreen.MOTION);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float amount = (float) animation.getAnimatedValue();
                quickFocus = LauncherScreen.lerp(from, to, amount);
                placeQuick();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled || animation != quickFocusAnimator) {
                    return;
                }
                quickFocusAnimator = null;
                quickFocus = quickIndex;
                placeQuick();
                if (quickHeld && quickCruise) {
                    beginQuickStep(quickDirection);
                } else if (quickPending) {
                    quickPending = false;
                    beginQuickStep(quickDirection);
                }
            }
        });
        quickFocusAnimator = animator;
        animator.start();
    }

    private void nudgeQuick(final int direction) {
        if (quickFocusAnimator != null || quickNudgeAnimator != null) {
            return;
        }
        final float rest = quickIndex * QUICK_PITCH;
        final QuickRow row = quickRows[quickIndex];
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(180L);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float amount = (float) animation.getAnimatedValue();
                float offset = (float) Math.sin(amount * Math.PI) * direction * 8f;
                quickCursor.setTranslationY(rest + offset);
                row.setOffset(offset);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled || animation != quickNudgeAnimator) {
                    return;
                }
                quickNudgeAnimator = null;
                quickCursor.setTranslationY(rest);
                row.setOffset(0f);
            }
        });
        quickNudgeAnimator = animator;
        animator.start();
    }

    private void cancelQuickMotion() {
        if (quickFocusAnimator != null) {
            quickFocusAnimator.removeAllListeners();
            quickFocusAnimator.cancel();
            quickFocusAnimator = null;
        }
        cancelQuickNudge();
    }

    private void cancelQuickNudge() {
        if (quickNudgeAnimator == null) {
            return;
        }
        quickNudgeAnimator.removeAllListeners();
        quickNudgeAnimator.cancel();
        quickNudgeAnimator = null;
        quickCursor.setTranslationY(quickFocus * QUICK_PITCH);
        for (int i = 0; i < quickRows.length; i++) {
            quickRows[i].setOffset(0f);
        }
    }

    private void placeQuick() {
        quickCursor.setTranslationY(quickFocus * QUICK_PITCH);
        for (int i = 0; i < quickRows.length; i++) {
            float emphasis = Math.max(0f, 1f - Math.abs(quickFocus - i));
            quickRows[i].applyEmphasis(emphasis);
        }
    }

    /** 已连接和 IP 之间的占位符画成固定 16px，其余状态原文显示。 */
    private static CharSequence statusLine(String raw) {
        int at = raw.indexOf(DeviceStatus.CONNECTED_GAP);
        if (at < 0) {
            return raw;
        }
        SpannableString text = new SpannableString(raw);
        text.setSpan(new GapSpan(STATUS_GAP), at, at + DeviceStatus.CONNECTED_GAP.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    private static final class GapSpan extends ReplacementSpan {
        private final int width;

        GapSpan(int width) {
            this.width = width;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
            return width;
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y,
                int bottom, Paint paint) {
        }
    }

    private static int blend(int from, int to, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        return Color.argb(
                Math.round(LauncherScreen.lerp(Color.alpha(from), Color.alpha(to), t)),
                Math.round(LauncherScreen.lerp(Color.red(from), Color.red(to), t)),
                Math.round(LauncherScreen.lerp(Color.green(from), Color.green(to), t)),
                Math.round(LauncherScreen.lerp(Color.blue(from), Color.blue(to), t)));
    }

    private static final class QuickItem {
        final int icon;
        final String title;
        final String status;

        QuickItem(int icon, String title, String status) {
            this.icon = icon;
            this.title = title;
            this.status = status;
        }
    }

    private final class QuickRow {
        private final View plate;
        private final GradientDrawable face;
        private final ImageView icon;
        private final TextView title;
        private final TextView status;
        private final Switch homeSwitch;

        QuickRow(QuickItem item, int top, boolean home) {
            face = new GradientDrawable();
            face.setCornerRadius(44f);
            face.setColor(screen.getContext().getColor(R.color.quick_row));
            plate = new View(screen.getContext());
            plate.setBackground(face);
            icon = new ImageView(screen.getContext());
            icon.setImageResource(item.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            title = screen.label(item.title, 20, fonts.medium, fonts.primary);
            status = item.status == null ? null : screen.label("", 16, fonts.medium, QUICK_STATUS);
            if (status != null) {
                status.setText(statusLine(item.status));
            }
            plate.setLayoutParams(LauncherScreen.params(ROW_LEFT, top, ROW_WIDTH, 72));
            icon.setLayoutParams(LauncherScreen.params(1496, top + 20, 32, 32));
            int textWidth = home ? 224 : 300;
            title.setLayoutParams(LauncherScreen.params(1548, item.status == null ? top + 22 : top + 12, textWidth, 28));
            if (status != null) {
                status.setLayoutParams(LauncherScreen.params(1548, top + 38, textWidth, 22));
            }
            if (home) {
                homeSwitch = new Switch(screen.getContext());
                homeSwitch.setContentDescription(item.title);
                homeSwitch.setFocusable(false);
                homeSwitch.setClickable(false);
                homeSwitch.setBackground(null);
                homeSwitch.setShowText(false);
                // 使用设计稿坐标，避免不同电视把系统开关按密度放得过大。
                homeSwitch.setMinHeight(0);
                homeSwitch.setMinWidth(0);
                homeSwitch.setPadding(0, 0, 0, 0);
                homeSwitch.setSwitchMinWidth(48);
                GradientDrawable track = new GradientDrawable();
                track.setSize(48, 26);
                track.setCornerRadius(13f);
                track.setColor(Color.WHITE);
                homeSwitch.setTrackDrawable(track);
                // 内缩圆点本身，避免系统同时裁掉轨道边缘，白色焦点下仍可辨认。
                ShapeDrawable thumb = new ShapeDrawable(new OvalShape() {
                    @Override
                    public void draw(Canvas canvas, Paint paint) {
                        canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, 9f, paint);
                    }
                });
                thumb.setIntrinsicWidth(24);
                thumb.setIntrinsicHeight(26);
                thumb.getPaint().setColor(Color.WHITE);
                homeSwitch.setThumbDrawable(thumb);
                homeSwitch.setThumbTintList(null);
                homeSwitch.setSplitTrack(false);
                homeSwitch.setTrackTintList(new ColorStateList(
                        new int[][]{ {android.R.attr.state_checked}, {} },
                        new int[]{0xFF20985D, 0xFF848A93}));
                homeSwitch.setLayoutParams(LauncherScreen.params(ROW_RIGHT - 72, top + 23, 48, 26));
            } else {
                homeSwitch = null;
            }
        }

        void setHomeEnabled(boolean enabled) {
            homeSwitch.setChecked(enabled);
            status.setText(Text.of(screen.getContext(), enabled ? R.string.home_on : R.string.home_off));
        }

        void attachPlate(FrameLayout parent) {
            parent.addView(plate);
        }

        void attachContent(FrameLayout parent) {
            parent.addView(icon);
            parent.addView(title);
            if (status != null) {
                parent.addView(status);
            }
            if (homeSwitch != null) {
                parent.addView(homeSwitch);
            }
        }

        void setOffset(float offset) {
            plate.setTranslationY(offset);
            icon.setTranslationY(offset);
            title.setTranslationY(offset);
            if (homeSwitch != null) {
                homeSwitch.setTranslationY(offset);
            }
            if (status != null) {
                status.setTranslationY(offset);
            }
        }

        void setLabel(String label, String statusText) {
            title.setText(label);
            if (status != null && statusText != null) {
                status.setText(statusLine(statusText));
            }
        }

        void applyEmphasis(float emphasis) {
            int ink = blend(Color.WHITE, Color.BLACK, emphasis);
            icon.setColorFilter(ink, PorterDuff.Mode.SRC_IN);
            title.setTextColor(ink);
            if (status != null) {
                status.setTextColor(blend(QUICK_STATUS, QUICK_STATUS_ON, emphasis));
            }
        }

        void setShown(boolean shown) {
            int visibility = shown ? View.VISIBLE : View.GONE;
            if (homeSwitch != null) {
                homeSwitch.setVisibility(visibility);
            }
            plate.setVisibility(visibility);
            icon.setVisibility(visibility);
            title.setVisibility(visibility);
            if (status != null) {
                status.setVisibility(visibility);
            }
        }

        void setFade(float amount) {
            if (homeSwitch != null) {
                homeSwitch.setAlpha(amount);
            }
            plate.setAlpha(amount);
            icon.setAlpha(amount);
            title.setAlpha(amount);
            if (status != null) {
                status.setAlpha(amount);
            }
        }

    }
}
