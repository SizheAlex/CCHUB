package com.nextv.launcher;

import android.view.Choreographer;

/**
 * Choreographer-driven frame loop shared by the menu and card animations.
 */
abstract class FrameMotion {
    private boolean running;
    private long startNanos = Long.MIN_VALUE;
    private final Choreographer.FrameCallback callback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) {
                return;
            }
            if (startNanos == Long.MIN_VALUE) {
                startNanos = frameTimeNanos;
            }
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
