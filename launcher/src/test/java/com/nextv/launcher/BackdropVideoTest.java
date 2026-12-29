package com.nextv.launcher;

import android.view.PixelCopy;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackdropVideoTest {
    private final BackdropVideo.FrameProbe probe = new BackdropVideo.FrameProbe();

    @Test public void visibleFrameIsReadyImmediately() {
        assertTrue(probe.ready(PixelCopy.SUCCESS, true));
    }

    @Test public void temporaryEmptySurfaceStillWaitsForVisibleFrame() {
        noData(4);
        assertFalse(probe.ready(PixelCopy.SUCCESS, false));
        assertTrue(probe.ready(PixelCopy.SUCCESS, true));
    }

    @Test public void hardwareOutputWithoutReadableBuffersUsesRenderingStart() {
        noData(5);
        assertTrue(probe.ready(PixelCopy.ERROR_SOURCE_NO_DATA, false));
        assertFalse(new BackdropVideo.FrameProbe().ready(PixelCopy.ERROR_SOURCE_NO_DATA, false));
    }

    @Test public void timeoutBreaksConsecutiveNoDataSequence() {
        noData(4);
        assertFalse(probe.ready(PixelCopy.ERROR_TIMEOUT, false));
        noData(5);
        assertTrue(probe.ready(PixelCopy.ERROR_SOURCE_NO_DATA, false));
    }

    @Test public void copyErrorsNeverRevealAKnownBlackFrame() {
        assertFalse(probe.ready(PixelCopy.SUCCESS, false));
        noData(6);
        assertFalse(probe.ready(PixelCopy.ERROR_SOURCE_INVALID, false));
        assertFalse(probe.ready(PixelCopy.ERROR_UNKNOWN, false));
        assertTrue(probe.ready(PixelCopy.SUCCESS, true));
    }

    @Test public void unsupportedCopyRetainsExistingFallback() {
        for (int i = 0; i < 4; i++) {
            assertFalse(probe.ready(PixelCopy.ERROR_SOURCE_INVALID, false));
        }
        assertTrue(probe.ready(PixelCopy.ERROR_SOURCE_INVALID, false));
    }

    @Test public void solidBlackHardwareSamplesNeedIndependentPlaybackProgress() {
        int[] positions = {44, 144, 195, 296, 396, 900, 1353};
        int reads = 0;
        boolean ready = false;
        for (int ms : positions) {
            assertFalse(ready);
            assertFalse(probe.ready(PixelCopy.SUCCESS, false));
            if (probe.needsPosition(true)) {
                reads++;
                ready = probe.advanced(ms);
            }
        }
        assertTrue(ready);
        assertEquals(2, reads);
    }

    @Test public void stationaryBlackFrameNeverRevealsVideo() {
        int reads = 0;
        for (int i = 0; i < 16; i++) {
            assertFalse(probe.ready(PixelCopy.SUCCESS, false));
            if (probe.needsPosition(true)) {
                reads++;
                assertFalse(probe.advanced(120));
            }
        }
        assertEquals(4, reads);
    }

    @Test public void darkSceneOrReadFailureRestartsTheProgressCheck() {
        assertFalse(probe.needsPosition(true));
        assertTrue(probe.needsPosition(true));
        assertFalse(probe.advanced(50));
        assertFalse(probe.needsPosition(false));
        assertFalse(probe.needsPosition(true));
        assertTrue(probe.needsPosition(true));
        assertFalse(probe.advanced(2200));
    }

    @Test public void invalidPositionOrLoopDoesNotCountAsProgress() {
        assertFalse(probe.advanced(400));
        assertFalse(probe.advanced(-1));
        assertFalse(probe.advanced(3100));
        assertFalse(probe.advanced(50));
        assertFalse(probe.advanced(849));
        assertTrue(probe.advanced(850));
    }

    private void noData(int count) {
        for (int i = 0; i < count; i++) {
            assertFalse(probe.ready(PixelCopy.ERROR_SOURCE_NO_DATA, false));
        }
    }
}
