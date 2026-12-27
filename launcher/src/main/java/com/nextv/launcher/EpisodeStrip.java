package com.nextv.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 详情页上的选集：「选集」标题后面一排分段（1-40、41-80…），下面一行是倒序按钮和可以横滑的集数。
 * 共用状态（lines/selected/zone/playingId）放在 PlayPicker 上；这里只持有剧集游标与分段。
 */
final class EpisodeStrip {
    static final int HEAD_TOP = 870;
    static final int ROW_TOP = 942;
    private static final int LEFT = 70;
    private static final int EPISODE_COLUMNS = 12;
    private static final int EPISODE_PITCH = 144;
    private static final int EPISODE_LEFT = LEFT + EPISODE_PITCH;
    /** Fully visible episode chips. One more chip is kept clipped, so the row shows it can scroll. */
    private static final int EPISODE_VISIBLE = EPISODE_COLUMNS - 1;
    private static final int PAGE_SIZE = 40;
    private static final int RANGE_LEFT = 160;
    private static final int RANGE_GAP = 16;
    private static final int RANGE_HEIGHT = 48;

    private final PlayPicker picker;
    private final TextView order;
    private final TextView[] ranges = new TextView[8];
    private final FrameLayout episodeHost;
    private final TextView[] episodes = new TextView[EPISODE_COLUMNS];

    int episode;
    int episodeScroll;
    int rangeFocus;
    boolean reverse;
    /** 焦点在集数行最前面的倒序按钮上。 */
    boolean orderFocus;

    /** Adds the strip's views to the chrome host in the picker's original order (after the title). */
    EpisodeStrip(PlayPicker picker, Context context, FrameLayout chromeHost, Typeface regular) {
        this.picker = picker;
        for (int i = 0; i < ranges.length; i++) {
            TextView range = PickerStyle.text(context, "", 24, regular, Color.WHITE);
            range.setGravity(Gravity.CENTER);
            range.setPadding(20, 0, 20, 0);
            range.setVisibility(View.GONE);
            range.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            ranges[i] = range;
            chromeHost.addView(range, PickerStyle.params(RANGE_LEFT, HEAD_TOP, 120, RANGE_HEIGHT));
        }
        order = PickerStyle.text(context, "", 28, regular, Color.WHITE);
        order.setGravity(Gravity.CENTER);
        order.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        chromeHost.addView(order, PickerStyle.params(LEFT, ROW_TOP, 128, 80));

        episodeHost = new FrameLayout(context);
        episodeHost.setClipChildren(true);
        chromeHost.addView(episodeHost, PickerStyle.params(EPISODE_LEFT, ROW_TOP,
                DesignScaleLayout.DESIGN_WIDTH - EPISODE_LEFT, 80));
        for (int i = 0; i < episodes.length; i++) {
            TextView chip = new EpisodeChip(context);
            chip.setTypeface(regular);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30);
            chip.setIncludeFontPadding(false);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            episodes[i] = chip;
            episodeHost.addView(chip, PickerStyle.params(i * EPISODE_PITCH, 0, 128, 80));
        }
        // A source script injects its own "弹幕" button into this page when an episode starts.
        PickerStyle.dropForeignText(episodeHost);
    }

    void reset() {
        episode = 0;
        episodeScroll = 0;
        rangeFocus = 0;
        reverse = false;
        orderFocus = false;
    }

    /** 从按钮行往下：有分段先到分段，没有直接到集数。 */
    void enterFromAbove() {
        orderFocus = false;
        if (pageCount() > 1) {
            rangeFocus = currentPage();
            picker.enterZone(PlayPicker.ZONE_RANGE);
        } else {
            picker.enterZone(PlayPicker.ZONE_EPISODE);
        }
    }

    /** Direction keys on the range row and the episode row; the caller has already shown the chrome. */
    void move(int keyCode) {
        if (picker.zone() == PlayPicker.ZONE_RANGE) {
            moveRange(keyCode);
        } else {
            moveEpisode(keyCode);
        }
    }

    private void moveEpisode(int keyCode) {
        int count = episodeCount();
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            orderFocus = false;
            if (pageCount() > 1) {
                rangeFocus = currentPage();
                picker.enterZone(PlayPicker.ZONE_RANGE);
            } else {
                picker.enterZone(PlayPicker.ZONE_ACTION);
            }
            picker.bindFocus();
            return;
        }
        if (orderFocus) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && count > 0) {
                orderFocus = false;
                picker.bindFocus();
            }
            return;
        }
        if (count == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                orderFocus = true;
                picker.bindFocus();
            }
            return;
        }
        int display = displayIndex(episode, count);
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (display == 0) {
                orderFocus = true;
                picker.bindFocus();
                return;
            }
            display -= 1;
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            display = Math.min(count - 1, display + 1);
        } else {
            return;
        }
        episode = originalIndex(display, count);
        keepEpisodeVisible();
        picker.bindFocus();
    }

    /** 左右只是看那一段，不改选中的集；按确认或向下才跳过去。 */
    private void moveRange(int keyCode) {
        int pages = pageCount();
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            picker.enterZone(PlayPicker.ZONE_ACTION);
            picker.bindFocus();
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || pages == 0) {
            snapToPage(rangeFocus);
            picker.enterZone(PlayPicker.ZONE_EPISODE);
            picker.bindFocus();
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            rangeFocus = Math.max(0, rangeFocus - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            rangeFocus = Math.min(pages - 1, rangeFocus + 1);
        } else {
            return;
        }
        episodeScroll = Math.min(rangeFocus * PAGE_SIZE, maxScroll(episodeCount()));
        picker.bindFocus();
    }

    /** 跳到第 page 段：当前集不在这一段，就选这一段的第一集。 */
    void snapToPage(int page) {
        int count = episodeCount();
        if (count == 0) {
            return;
        }
        int current = displayIndex(episode, count);
        int pageStart = page * PAGE_SIZE;
        int pageEnd = Math.min(count, pageStart + PAGE_SIZE) - 1;
        if (current < pageStart || current > pageEnd) {
            episode = originalIndex(pageStart, count);
            episodeScroll = Math.min(pageStart, maxScroll(count));
        }
        orderFocus = false;
        keepEpisodeVisible();
    }

    /** OK on the order toggle: flip the order, keep the chosen episode in view. */
    void toggleOrder() {
        reverse = !reverse;
        episodeScroll = 0;
        keepEpisodeVisible();
    }

    void keepEpisodeVisible() {
        int count = episodeCount();
        if (count == 0) {
            episodeScroll = 0;
            return;
        }
        episode = Math.max(0, Math.min(count - 1, episode));
        int slot = displayIndex(episode, count);
        if (slot < episodeScroll) {
            episodeScroll = slot;
        }
        if (slot >= episodeScroll + EPISODE_VISIBLE) {
            episodeScroll = slot - EPISODE_VISIBLE + 1;
        }
        episodeScroll = Math.max(0, Math.min(episodeScroll, maxScroll(count)));
    }

    private static int maxScroll(int count) {
        return Math.max(0, count - EPISODE_VISIBLE);
    }

    /** First step of PlayPicker.bind(): the page focus never points past the last page. */
    void clampRangeFocus() {
        int pages = pageCount();
        if (rangeFocus >= pages) {
            rangeFocus = Math.max(0, pages - 1);
        }
    }

    /** Range chips, the order toggle and the episode chips. Called from PlayPicker.bind(). */
    void bind() {
        boolean show = !picker.moviePage();
        int visibility = show ? View.VISIBLE : View.GONE;
        order.setVisibility(visibility);
        episodeHost.setVisibility(visibility);
        if (!show) {
            for (int i = 0; i < ranges.length; i++) {
                ranges[i].setVisibility(View.GONE);
            }
            for (int i = 0; i < episodes.length; i++) {
                episodes[i].setVisibility(View.GONE);
            }
            return;
        }
        int count = episodeCount();
        int zone = picker.zone();
        bindRanges(count, zone);
        order.setText(reverse ? R.string.order_forward : R.string.order_reverse);
        PickerStyle.paint(order, false, zone == PlayPicker.ZONE_EPISODE && orderFocus && !picker.list.panelOpen);
        for (int i = 0; i < episodes.length; i++) {
            int slot = episodeScroll + i;
            TextView chip = episodes[i];
            if (count == 0 || slot >= count) {
                chip.setVisibility(View.GONE);
                continue;
            }
            int original = originalIndex(slot, count);
            boolean selected = original == episode;
            boolean focused = zone == PlayPicker.ZONE_EPISODE && !orderFocus && selected && !picker.list.panelOpen;
            chip.setVisibility(View.VISIBLE);
            chip.setText(String.valueOf(original + 1));
            PickerStyle.paint(chip, selected, focused);
        }
    }

    /** 分段只在超过一段时出现；段数多时让焦点段落在中间。 */
    private void bindRanges(int count, int zone) {
        int pages = pageCount();
        int current = currentPage();
        int focus = zone == PlayPicker.ZONE_RANGE ? rangeFocus : current;
        int first = pages <= ranges.length ? 0
                : Math.max(0, Math.min(pages - ranges.length, focus - ranges.length / 2));
        int left = RANGE_LEFT;
        for (int i = 0; i < ranges.length; i++) {
            TextView range = ranges[i];
            int page = first + i;
            if (pages <= 1 || page >= pages) {
                range.setVisibility(View.GONE);
                continue;
            }
            int from = originalIndex(page * PAGE_SIZE, count) + 1;
            int to = originalIndex(Math.min(count, page * PAGE_SIZE + PAGE_SIZE) - 1, count) + 1;
            String label = from + "-" + to;
            range.setText(label);
            range.setVisibility(View.VISIBLE);
            PickerStyle.paint(range, page == current,
                    zone == PlayPicker.ZONE_RANGE && page == rangeFocus && !picker.list.panelOpen);
            int width = Math.round(range.getPaint().measureText(label)) + 40;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) range.getLayoutParams();
            lp.leftMargin = left;
            lp.width = width;
            range.setLayoutParams(lp);
            left += width + RANGE_GAP;
        }
    }

    private int currentPage() {
        int count = episodeCount();
        return count == 0 ? 0 : displayIndex(episode, count) / PAGE_SIZE;
    }

    /** 电影没有选集。电视剧和综艺以豆瓣集数为准；没有豆瓣集数时才看当前线路。 */
    int episodeCount() {
        if (picker.moviePage()) {
            return 0;
        }
        int fromDouban = picker.doubanEpisodes();
        if (fromDouban > 0) {
            return fromDouban;
        }
        SourceCatalog.PlayLine line = picker.selection();
        return line == null ? 0 : line.episodes.length;
    }

    private int pageCount() {
        int count = episodeCount();
        return count == 0 ? 0 : (count + PAGE_SIZE - 1) / PAGE_SIZE;
    }

    private int displayIndex(int original, int count) {
        if (count <= 0) {
            return 0;
        }
        return reverse ? count - 1 - original : original;
    }

    private int originalIndex(int display, int count) {
        if (count <= 0) {
            return 0;
        }
        return reverse ? count - 1 - display : display;
    }

    static int lineEpisode(SourceCatalog.PlayLine line, int index) {
        int count = line == null ? 0 : line.episodes.length;
        if (count <= 0) {
            return 0;
        }
        return Math.min(Math.max(0, index), count - 1);
    }

    /** Episode numbers stay numbers. A source script writes its danmaku label onto the clicked chip. */
    private static final class EpisodeChip extends TextView {
        EpisodeChip(Context context) {
            super(context);
        }

        @Override
        public void setText(CharSequence text, BufferType type) {
            if (text != null) {
                String value = text.toString().toLowerCase();
                if (value.contains("弹幕") || value.contains("彈幕") || value.contains("danmu") || value.contains("danmaku")) {
                    return;
                }
            }
            super.setText(text, type);
        }
    }
}
