package com.nextv.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import xyz.doikki.videoplayer.exo.PlaybackFailure;

public class PlaybackFailureTest {

    @Test
    public void parsingErrorsStayParseAndNetworkDoesNot() {
        assertEquals(PlaybackFailure.PARSE, PlaybackFailure.classify(PlaybackFailure.PARSING_CONTAINER_MALFORMED, null));
        assertEquals(PlaybackFailure.PARSE, PlaybackFailure.classify(PlaybackFailure.PARSING_CONTAINER_UNSUPPORTED, null));
        assertEquals(PlaybackFailure.PARSE, PlaybackFailure.classify(PlaybackFailure.PARSING_MANIFEST_MALFORMED, null));
        assertEquals(PlaybackFailure.PARSE, PlaybackFailure.classify(PlaybackFailure.PARSING_MANIFEST_UNSUPPORTED, null));
        assertEquals(PlaybackFailure.OTHER, PlaybackFailure.classify(PlaybackFailure.IO_UNSPECIFIED, null));
    }

    @Test
    public void decoderAndAudioAreSeparate() {
        assertEquals(PlaybackFailure.DECODER, PlaybackFailure.classify(PlaybackFailure.DECODER_INIT_FAILED, "video/hevc"));
        assertEquals(PlaybackFailure.DECODER, PlaybackFailure.classify(PlaybackFailure.DECODING_FAILED, null));
        assertEquals(PlaybackFailure.DECODER, PlaybackFailure.classify(PlaybackFailure.DECODING_FORMAT_UNSUPPORTED, "video/av01"));
        assertEquals(PlaybackFailure.AUDIO, PlaybackFailure.classify(PlaybackFailure.DECODER_INIT_FAILED, "audio/ac3"));
        assertEquals(PlaybackFailure.AUDIO, PlaybackFailure.classify(PlaybackFailure.IO_UNSPECIFIED, "audio/eac3"));
        assertEquals(PlaybackFailure.OTHER, PlaybackFailure.classify(PlaybackFailure.IO_UNSPECIFIED, "video/avc"));
    }
}
