package com.nextv.launcher;

import android.view.Choreographer;
import android.view.Display;
import android.view.View;

/**
 * Choreographer-driven frame loop shared by the menu and card animations.
 */
abstract class FrameMotion {
    private final long minStep;
    private long lastFrame;
    private boolean running;

    FrameMotion() {
        this(null);
    }

    // 部分 50Hz 电视会每 8ms 送一次回调。只合并过密的回调，弹簧仍按实际经过的时间推进。
    FrameMotion(View host) {
        Display display = host == null ? null : host.getDisplay();
        minStep = display != null && display.getRefreshRate() <= 60f ? 15000000L : 0L;
    }

    private long startNanos = Long.MIN_VALUE;
    private final Choreographer.FrameCallback callback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) {
                return;
            }
            if (startNanos == Long.MIN_VALUE) {
                startNanos = frameTimeNanos;
            } else if (frameTimeNanos - lastFrame < minStep) {
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            lastFrame = frameTimeNanos;
            long elapsed = (frameTimeNanos - startNanos) / 1000000L;
            if (elapsed < 0L) {
                elapsed = 0L;
            }
            if (onFrame(elapsed) && running) {
                Choreographer.getInstance().postFrameCallback(this);
            } else if (running) {
                running = false;
                onEnd();
            }
        }
    };

    final void start() {
        stop();
        running = true;
        startNanos = Long.MIN_VALUE;
        Choreographer.getInstance().postFrameCallback(callback);
    }

    final void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(callback);
    }

    abstract boolean onFrame(long elapsedMs);

    abstract void onEnd();
}
