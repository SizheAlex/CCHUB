package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import xyz.doikki.videoplayer.exo.PictureSteer;

public class PictureSteerTest {
    @Test
    public void dolbyFallsBackToSameSizeHevc() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", true, 3840, 2160),
                track("video/hevc", "hev1.2.4.L153", false, 3840, 2160)
        };
        assertEquals(1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void hevcBeatsSmallerAvc() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", true, 3840, 2160),
                track("video/avc", "avc1.640028", false, 3840, 2160),
                track("video/hevc", "hev1.2.4.L153", false, 3840, 2160)
        };
        assertEquals(2, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void tinyPreviewDoesNotReplaceTheMainPicture() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", true, 3840, 2160),
                track("video/avc", "avc1.4d401e", false, 720, 480)
        };
        assertEquals(-1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void onlyDolbyStaysForBaseLayerDecode() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", true, 3840, 2160)
        };
        assertEquals(-1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void unselectedHevcIsTaken() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", false, 3840, 2160),
                track("video/hevc", "hev1.2.4.L153", false, 3840, 2160)
        };
        assertEquals(1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void unselectedDolbyIsTakenWhenItIsTheOnlyPicture() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", false, 3840, 2160)
        };
        assertEquals(0, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void unselectedTinyPreviewDoesNotReplaceTheMainDolbyPicture() {
        PictureSteer.Track[] tracks = {
                track("video/dolby-vision", "dvhe.08.07", false, 3840, 2160),
                track("video/avc", "avc1.4d401e", false, 720, 480)
        };
        assertEquals(0, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void plainHevcStays() {
        PictureSteer.Track[] tracks = {
                track("video/hevc", "hev1.2.4.L153", true, 3840, 2160),
                track("video/avc", "avc1.640028", false, 1920, 1080)
        };
        assertEquals(-1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void mpeg2FallsBackToAvc() {
        PictureSteer.Track[] tracks = {
                track("video/mpeg2", "mpgv", true, 1920, 1080),
                track("video/avc", "avc1.640028", false, 1280, 720)
        };
        assertEquals(1, PictureSteer.chosenIndex(tracks));
    }

    @Test
    public void baseMimeFollowsTheCompatibleLayer() {
        assertEquals("video/hevc", PictureSteer.baseMime("video/dolby-vision", "dvhe.08.07"));
        assertEquals("video/hevc", PictureSteer.baseMime("video/dolby-vision", "dvh1.08.07"));
        assertEquals("video/avc", PictureSteer.baseMime("video/dolby-vision", "dvav.09.01"));
        assertEquals("video/av01", PictureSteer.baseMime("video/dolby-vision", "dav1.10.01"));
        assertNull(PictureSteer.baseMime("video/hevc", "hev1.2.4.L153"));
    }

    private static PictureSteer.Track track(String mime, String codecs, boolean selected, int width, int height) {
        return new PictureSteer.Track(mime, codecs, selected, width, height);
    }
}
