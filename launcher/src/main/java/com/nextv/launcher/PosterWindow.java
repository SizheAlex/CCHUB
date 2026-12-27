package com.nextv.launcher;

import android.graphics.Bitmap;
import android.view.View;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** 影库和搜索共用的海报窗口。主线程维护图片归属，工作线程只读取消标记。 */
final class PosterWindow {
    private final View host;
    private final int columns;
    interface Loader {
        void load(String picture, PosterLoader.Ready ready);
    }

    private final Loader loader;
    private final Runnable changed;
    private final Map<String, Slot> slots = new LinkedHashMap<>();
    private int revision;
    private boolean scheduled;

    PosterWindow(View host, int columns, int width, int height, float radius, Runnable changed) {
        this(host, columns, (picture, ready) -> PosterLoader.loadFace(host, picture,
                Math.max(width, height), 1500000, width, height, radius, ready), changed);
    }

    PosterWindow(View host, int columns, Loader loader, Runnable changed) {
        this.host = host;
        this.columns = columns;
        this.loader = loader;
        this.changed = changed;
    }

    Bitmap get(String picture) {
        Slot slot = slots.get(picture);
        return slot == null ? null : slot.face;
    }

    /** 只请求当前行前一行至后两行。两侧各多留一行，方便反向滚动。 */
    void show(LauncherContent.Card[] cards, int row) {
        revision++;
        int start = Math.max(0, row - 2) * columns;
        int end = Math.min(cards.length, (row + 4) * columns);
        for (int i = start; i < end; i++) {
            String picture = cards[i] == null ? null : cards[i].picture;
            if (picture == null || picture.isEmpty()) {
                continue;
            }
            Slot slot = slots.get(picture);
            if (slot == null) {
                if (i / columns < row - 1 || i / columns > row + 2) {
                    continue;
                }
                slot = new Slot(picture);
                slots.put(picture, slot);
            }
            slot.seen = revision;
        }
        Iterator<Slot> it = slots.values().iterator();
        while (it.hasNext()) {
            Slot slot = it.next();
            if (slot.seen != revision) {
                it.remove();
                slot.cancel();
            }
        }
        // 图片池后进先出。最后排入视线中心的一行。
        requestRow(cards, row - 1);
        requestRow(cards, row + 2);
        requestRow(cards, row + 1);
        requestRow(cards, row);
    }

    private void requestRow(LauncherContent.Card[] cards, int row) {
        if (row < 0) {
            return;
        }
        int start = row * columns;
        for (int i = Math.min(cards.length, start + columns) - 1; i >= start; i--) {
            Slot slot = cards[i] == null ? null : slots.get(cards[i].picture);
            if (slot != null && !slot.requested) {
                slot.run();
            }
        }
    }

    void clear() {
        host.removeCallbacks(publish);
        scheduled = false;
        for (Slot slot : slots.values()) {
            slot.cancel();
        }
        slots.clear();
    }

    // 多张图同时解码完成时分帧提交，避免同一帧集中上传整屏纹理。
    private final Runnable publish = new Runnable() {
        @Override
        public void run() {
            scheduled = false;
            int count = 0;
            for (Slot slot : slots.values()) {
                if (slot.pending == null) {
                    continue;
                }
                if (count == 3) {
                    schedule();
                    break;
                }
                slot.face = slot.pending;
                slot.pending = null;
                count++;
            }
            if (count != 0) {
                changed.run();
            }
        }
    };

    private void schedule() {
        if (!scheduled) {
            scheduled = true;
            host.postOnAnimation(publish);
        }
    }

    private final class Slot implements PosterLoader.Ready, Runnable {
        final String picture;
        volatile boolean active = true;
        int seen;
        boolean requested;
        boolean retried;
        Bitmap face;
        Bitmap pending;

        Slot(String picture) {
            this.picture = picture;
        }

        @Override
        public boolean active() {
            return active;
        }

        @Override
        public void run() {
            if (active) {
                requested = true;
                loader.load(picture, this);
            }
        }

        @Override
        public void onReady(Bitmap bitmap) {
            if (!active) {
                PosterFace.recycle(bitmap);
            } else if (bitmap != null) {
                pending = bitmap;
                schedule();
            } else if (!retried) {
                retried = true;
                host.postDelayed(this, PosterLoader.FACE_RETRY_MS);
            }
        }

        void cancel() {
            active = false;
            if (retried) {
                host.removeCallbacks(this);
            }
            PosterFace.recycle(pending);
            pending = null;
            // 旧图片可能还在上一帧的显示列表或移出中的卡片里，由最后一个使用者释放。
            face = null;
        }
    }
}
