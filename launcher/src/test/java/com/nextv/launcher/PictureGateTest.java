package com.nextv.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import xyz.doikki.videoplayer.exo.PictureGate;

public class PictureGateTest {

    @Test
    public void plainSdrStaysOnTexture() {
        assertFalse(PictureGate.wideSignal(-1, -1, -1));
        assertFalse(PictureGate.wideSignal(3, 1, 1));
        assertFalse(PictureGate.wideSignal(3, -1, -1));
    }

    @Test
    public void hdrWideGamut601AndLimitedLeaveTexture() {
        assertTrue(PictureGate.wideSignal(6, 1, 1));
        assertTrue(PictureGate.wideSignal(7, 1, 2));
        assertTrue(PictureGate.wideSignal(1, 1, 1));
        assertTrue(PictureGate.wideSignal(3, 6, 1));
        assertTrue(PictureGate.wideSignal(3, 2, 1));
        assertTrue(PictureGate.wideSignal(3, 4, 1));
        assertTrue(PictureGate.wideSignal(3, 1, 2));
    }

    @Test
    public void tenBitAndDolbyProfilesLeaveTexture() {
        assertFalse(PictureGate.wideProfile("video/hevc", 1));
        assertTrue(PictureGate.wideProfile("video/hevc", 2));
        assertTrue(PictureGate.wideProfile("video/hevc", 4096));
        assertTrue(PictureGate.wideProfile("video/av01", 2));
        assertTrue(PictureGate.wideProfile("video/x-vnd.on2.vp9", 4));
        assertTrue(PictureGate.wideProfile("video/dolby-vision", 1));
        assertFalse(PictureGate.wideProfile("video/avc", 8));
        assertTrue(PictureGate.wideColorFormat(54));
        assertFalse(PictureGate.wideColorFormat(0x13));
    }
}
