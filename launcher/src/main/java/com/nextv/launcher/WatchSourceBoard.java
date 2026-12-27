package com.nextv.launcher;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * 菜单里的播放源优先级。上下选中，确认拿起后再上下移动，顺序全局生效。
 */
final class WatchSourceBoard {
    private static final int LEFT = 360;
    private static final int WIDTH = 1200;
    private static final int TOP = 188;
    private static final int ROW_H = 80;
    private static final int PITCH = 92;
    private static final int ICON = 48;
    private static final int IDLE = 0x33FFFFFF;

    private final LauncherScreen screen;
    private final Fonts fonts;
    private FrameLayout layer;
    private TextView hint;
    private View cursor;
    private Row[] rows = new Row[0];
    private String[] keys = new String[0];
    private boolean open;
    private boolean moving;
    private int focus;

    WatchSourceBoard(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        ensure();
        keys = WatchSourceOrder.settingsKeys(WatchSourceOrder.load(screen.getContext()));
        moving = false;
        focus = 0;
        rebuild();
        open = true;
        layer.setVisibility(View.VISIBLE);
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(MenuColumn.MENU_MS).setInterpolator(LauncherScreen.MOTION).start();
        layer.bringToFront();
        paint();
    }

    void close() {
        open = false;
        moving = false;
        if (layer != null) {
            layer.animate().cancel();
            layer.setVisibility(View.GONE);
        }
    }

    /** @return false 表示该关掉面板 */
    boolean onKey(int keyCode, int repeat) {
        if (!open) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
            if (moving) {
                moving = false;
                paint();
                return true;
            }
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            step(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            step(1);
            return true;
        }
        if (isConfirm(keyCode) && repeat == 0) {
            moving = !moving;
            paint();
            return true;
        }
        return true;
    }

    private void step(int direction) {
        int next = focus + direction;
        if (next < 0 || next >= keys.length) {
            return;
        }
        if (moving) {
            keys = WatchSourceOrder.swap(keys, focus, next);
            WatchSourceOrder.save(screen.getContext(), keys);
            focus = next;
            bind();
        } else {
            focus = next;
        }
        paint();
    }

    private void rebuild() {
        for (int i = 0; i < rows.length; i++) {
            rows[i].detach(layer);
        }
        rows = new Row[keys.length];
        for (int i = 0; i < keys.length; i++) {
            rows[i] = new Row(i);
            rows[i].attach(layer);
        }
        cursor.bringToFront();
        for (int i = 0; i < rows.length; i++) {
            rows[i].bringToFront(layer);
        }
        bind();
    }

    private void bind() {
        for (int i = 0; i < rows.length; i++) {
            rows[i].bind(keys[i], i);
        }
    }

    private void paint() {
        hint.setText(Text.of(screen.getContext(), moving
                ? R.string.source_priority_moving : R.string.source_priority_hint));
        cursor.setTranslationY(focus * PITCH);
        cursor.setScaleX(moving ? 1.03f : 1f);
        cursor.setScaleY(moving ? 1.03f : 1f);
        for (int i = 0; i < rows.length; i++) {
            rows[i].paint(i == focus, moving && i == focus);
        }
    }

    private void ensure() {
        if (layer != null) {
            return;
        }
        layer = new FrameLayout(screen.getContext());
        layer.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.setBackgroundColor(0xD9000000);
        TextView title = screen.label(Text.of(screen.getContext(), R.string.source_priority_title),
                40, fonts.medium, Color.WHITE);
        title.setLayoutParams(LauncherScreen.params(LEFT, 64, WIDTH, 52));
        layer.addView(title);
        hint = screen.label("", 22, fonts.regular, 0xCCFFFFFF);
        hint.setLayoutParams(LauncherScreen.params(LEFT, 124, WIDTH, 32));
        layer.addView(hint);
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(40f);
        face.setColor(Color.WHITE);
        cursor = new View(screen.getContext());
        cursor.setBackground(face);
        cursor.setLayoutParams(LauncherScreen.params(LEFT, TOP, WIDTH, ROW_H));
        layer.addView(cursor);
        screen.addView(layer);
        layer.setVisibility(View.GONE);
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private final class Row {
        private final View plate;
        private final GradientDrawable face;
        private final TextView rank;
        private final ImageView icon;
        private final TextView title;

        Row(int index) {
            face = new GradientDrawable();
            face.setCornerRadius(40f);
            face.setColor(IDLE);
            plate = new View(screen.getContext());
            plate.setBackground(face);
            plate.setLayoutParams(LauncherScreen.params(LEFT, TOP + index * PITCH, WIDTH, ROW_H));
            rank = screen.label("", 24, fonts.medium, Color.WHITE);
            rank.setGravity(Gravity.CENTER);
            rank.setLayoutParams(LauncherScreen.params(LEFT + 24, TOP + index * PITCH + 24, 56, 32));
            icon = new ImageView(screen.getContext());
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setLayoutParams(LauncherScreen.params(LEFT + 96, TOP + index * PITCH + 16, ICON, ICON));
            title = screen.label("", 28, fonts.medium, Color.WHITE);
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setLayoutParams(LauncherScreen.params(LEFT + 164, TOP + index * PITCH + 22, 960, 36));
        }

        void attach(FrameLayout parent) {
            parent.addView(plate);
            parent.addView(rank);
            parent.addView(icon);
            parent.addView(title);
        }

        void detach(FrameLayout parent) {
            parent.removeView(plate);
            parent.removeView(rank);
            parent.removeView(icon);
            parent.removeView(title);
        }

        void bringToFront(FrameLayout parent) {
            plate.bringToFront();
            rank.bringToFront();
            icon.bringToFront();
            title.bringToFront();
        }

        void bind(final String key, int index) {
            rank.setText(String.valueOf(index + 1));
            title.setText(WatchSourceOrder.titleOf(screen.getContext(), key));
            DoubanArt.WatchSource stub = WatchSourceOrder.stubOf(screen.getContext(), key);
            Drawable image = WatchSourceIcons.tile(screen.getContext(), key, stub, new Runnable() {
                @Override
                public void run() {
                    if (open) {
                        WatchSourceBoard.this.bind();
                        WatchSourceBoard.this.paint();
                    }
                }
            });
            icon.setImageDrawable(image);
            icon.setVisibility(image == null ? View.INVISIBLE : View.VISIBLE);
        }

        void paint(boolean focused, boolean held) {
            face.setColor(focused ? Color.TRANSPARENT : IDLE);
            int ink = focused ? Color.BLACK : Color.WHITE;
            rank.setTextColor(ink);
            title.setTextColor(ink);
            float scale = held ? 1.03f : 1f;
            plate.setScaleX(scale);
            plate.setScaleY(scale);
            rank.setScaleX(scale);
            rank.setScaleY(scale);
            icon.setScaleX(scale);
            icon.setScaleY(scale);
            title.setScaleX(scale);
            title.setScaleY(scale);
        }
    }
}
