package com.nextv.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import xyz.doikki.videoplayer.exo.AudioSteer;

public class AudioSteerTest {
    @Test
    public void trueHdFallsBackToAc3() {
        AudioSteer.Track[] tracks = {
                track("audio/true-hd", "eng", true, 8),
                track("audio/ac3", "eng", false, 6)
        };
        assertEquals(1, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void eac3BeatsAc3() {
        AudioSteer.Track[] tracks = {
                track("audio/truehd", "eng", true, 8),
                track("audio/eac3", "eng", false, 6),
                track("audio/ac3", "eng", false, 6)
        };
        assertEquals(1, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void onlyTrueHdStays() {
        AudioSteer.Track[] tracks = {track("audio/true-hd", "eng", true, 8)};
        assertEquals(-1, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void alreadyPlayableStays() {
        AudioSteer.Track[] tracks = {
                track("audio/true-hd", "eng", false, 8),
                track("audio/ac3", "eng", true, 6)
        };
        assertEquals(-1, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void sameLanguageAacBeatsOtherLanguageAc3() {
        AudioSteer.Track[] tracks = {
                track("audio/true-hd", "chi", true, 8),
                track("audio/ac3", "eng", false, 6),
                track("audio/mp4a-latm", "chi", false, 2)
        };
        assertEquals(2, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void moreChannelsWinInsideTheSameCodec() {
        AudioSteer.Track[] tracks = {
                track("audio/true-hd", "eng", true, 8),
                track("audio/ac3", "eng", false, 2),
                track("audio/ac3", "eng", false, 6)
        };
        assertEquals(2, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void dtsHdFallsBackToAc3() {
        AudioSteer.Track[] tracks = {
                track("audio/vnd.dts.hd", "eng", true, 8),
                track("audio/ac3", "eng", false, 6)
        };
        assertEquals(1, AudioSteer.chosenIndex(tracks));
    }

    @Test
    public void plainDtsStays() {
        AudioSteer.Track[] tracks = {
                track("audio/vnd.dts", "eng", true, 6),
                track("audio/ac3", "eng", false, 6)
        };
        assertEquals(-1, AudioSteer.chosenIndex(tracks));
    }

    private static AudioSteer.Track track(String mime, String language, boolean selected, int channels) {
        return new AudioSteer.Track(mime, language, selected, channels);
    }
}
