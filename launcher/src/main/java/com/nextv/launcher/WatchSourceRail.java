package com.nextv.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 详情页中央的播放源方块：豆瓣平台 + VVPLAY。
 * 左右换焦，确认选定；顺序跟全局优先级走。VVPLAY 只改文字颜色，不列出扫描结果。
 */
final class WatchSourceRail {
    private static final int TILE = 168;
    private static final int GAP = 28;
    private static final int VISIBLE = 8;
    private static final int ROW_TOP = 456;
    private static final int BLUE = 0xFF5BA3FF;
    private static final int GREEN = 0xFF3DDC97;
    private static final int BLUE_ON_WHITE = 0xFF1565C0;
    private static final int GREEN_ON_WHITE = 0xFF1B7A45;

    private final PlayPicker picker;
    private final SourceList list;
    private final FrameLayout host;
    private final TextView heading;
    private final TextView[] tiles = new TextView[VISIBLE];
    private String[] keys = new String[0];

    WatchSourceRail(PlayPicker picker, SourceList list, FrameLayout panel, Typeface medium) {
        this.picker = picker;
        this.list = list;
        Context context = picker.getContext();
        heading = PickerStyle.text(context, Text.of(context, R.string.detail_source_pick), 36, medium, Color.WHITE);
        heading.setGravity(Gravity.CENTER);
        panel.addView(heading, PickerStyle.params(360, 360, 1200, 48));
        host = new FrameLayout(context);
        host.setClipChildren(true);
        panel.addView(host, PickerStyle.params(0, ROW_TOP, DesignScaleLayout.DESIGN_WIDTH, TILE + 16));
        for (int i = 0; i < tiles.length; i++) {
            TextView tile = PickerStyle.text(context, "", 22, medium, Color.WHITE);
            tile.setSingleLine(false);
            tile.setMaxLines(2);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(10, 16, 10, 12);
            tile.setCompoundDrawablePadding(10);
            tile.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            tiles[i] = tile;
            host.addView(tile, new FrameLayout.LayoutParams(TILE, TILE));
        }
    }

    int count() {
        refreshKeys();
        return keys.length;
    }

    String keyAt(int index) {
        refreshKeys();
        if (index < 0 || index >= keys.length) {
            return "";
        }
        return keys[index];
    }

    boolean isVvplay(int index) {
        return WatchSourceOrder.VVPLAY.equals(keyAt(index));
    }

    void bind() {
        refreshKeys();
        keepVisible();
        int totalWidth = keys.length == 0 ? 0 : keys.length * TILE + (keys.length - 1) * GAP;
        int origin = Math.max(70, (DesignScaleLayout.DESIGN_WIDTH - Math.min(totalWidth, visibleWidth())) / 2);
        heading.setText(Text.of(picker.getContext(), R.string.detail_source_pick));
        for (int i = 0; i < tiles.length; i++) {
            int index = list.scroll + i;
            TextView tile = tiles[i];
            if (index >= keys.length) {
                tile.setVisibility(View.GONE);
                continue;
            }
            String key = keys[index];
            boolean vvplay = WatchSourceOrder.VVPLAY.equals(key);
            DoubanArt.WatchSource source = vvplay ? null : WatchSourceOrder.watchOf(picker.watchSources(), key);
            String label = vvplay
                    ? Text.of(picker.getContext(), R.string.source_vvplay)
                    : (source == null ? "" : source.title);
            boolean picked = selected(key);
            boolean focused = list.panelOpen && index == list.cursor;
            tile.setVisibility(View.VISIBLE);
            tile.setText(label);
            Drawable icon = WatchSourceIcons.tile(picker.getContext(), key, source, new Runnable() {
                @Override
                public void run() {
                    picker.bind();
                }
            });
            tile.setCompoundDrawables(null, icon, null, null);
            paint(tile, picked, focused, vvplay);
            tile.setX(origin + (index - list.scroll) * (TILE + GAP));
            tile.setY(8f);
            tile.setScaleX(1f);
            tile.setScaleY(1f);
        }
    }

    void move(int keyCode) {
        int total = count();
        if (total == 0) {
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            list.cursor = Math.max(0, list.cursor - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            list.cursor = Math.min(total - 1, list.cursor + 1);
        } else {
            return;
        }
        picker.markMoved();
        keepVisible();
        picker.bind();
    }

    void confirm() {
        String key = keyAt(list.cursor);
        if (key.length() == 0) {
            return;
        }
        if (WatchSourceOrder.VVPLAY.equals(key)) {
            list.chooseVvplay();
        } else {
            int watch = WatchSourceOrder.indexOfWatch(picker.watchSources(), key);
            if (watch >= 0) {
                list.chooseWatchTile(watch);
            }
        }
    }

    void applyDefaultIfNeeded() {
        if (list.chosen) {
            return;
        }
        String first = keyAt(0);
        if (WatchSourceOrder.VVPLAY.equals(first)) {
            list.preferNetworkDefault();
            return;
        }
        int watch = WatchSourceOrder.indexOfWatch(picker.watchSources(), first);
        if (watch >= 0) {
            picker.chooseWatch(watch);
            list.chosenWatch = watch;
            list.clearNetworkDefault();
        }
    }

    int cursorForCurrentChoice() {
        refreshKeys();
        String want = list.preferNetwork()
                ? WatchSourceOrder.VVPLAY
                : WatchSourceOrder.keyOf(picker.chosenWatchSource());
        for (int i = 0; i < keys.length; i++) {
            if (want.equals(keys[i])) {
                return i;
            }
        }
        return 0;
    }

    private boolean selected(String key) {
        if (WatchSourceOrder.VVPLAY.equals(key)) {
            return list.preferNetwork();
        }
        DoubanArt.WatchSource chosen = picker.chosenWatchSource();
        return !list.preferNetwork() && chosen != null && key.equals(WatchSourceOrder.keyOf(chosen));
    }

    private void paint(TextView tile, boolean picked, boolean focused, boolean vvplay) {
        PickerStyle.paint(tile, picked, focused);
        if (!vvplay) {
            return;
        }
        tile.setTextColor(vvplayInk(picked));
    }

    private int vvplayInk(boolean picked) {
        boolean found = picker.hasNetworkSources();
        boolean done = picker.playLinesDone();
        if (done && found) {
            return picked ? GREEN_ON_WHITE : GREEN;
        }
        if (found) {
            return picked ? BLUE_ON_WHITE : BLUE;
        }
        return picked ? PickerStyle.FOCUS_TEXT : Color.WHITE;
    }

    private void refreshKeys() {
        keys = WatchSourceOrder.displayKeys(picker.watchSources(), WatchSourceOrder.load(picker.getContext()));
        if (list.cursor >= keys.length) {
            list.cursor = Math.max(0, keys.length - 1);
        }
    }

    private void keepVisible() {
        if (list.cursor < list.scroll) {
            list.scroll = list.cursor;
        }
        if (list.cursor >= list.scroll + VISIBLE) {
            list.scroll = list.cursor - VISIBLE + 1;
        }
        if (list.scroll < 0) {
            list.scroll = 0;
        }
        int maxScroll = Math.max(0, keys.length - VISIBLE);
        if (list.scroll > maxScroll) {
            list.scroll = maxScroll;
        }
    }

    private static int visibleWidth() {
        return VISIBLE * TILE + (VISIBLE - 1) * GAP;
    }
}
