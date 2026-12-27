package com.nextv.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import xyz.doikki.videoplayer.exo.ContainerSniff;

public class ContainerSniffTest {

    @Test
    public void formatHeader_recognizesHlsDashAndProgressive() {
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromFormatHeader("hls"));
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromFormatHeader("application/vnd.apple.mpegurl"));
        assertEquals(ContainerSniff.DASH, ContainerSniff.fromFormatHeader("dash"));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromFormatHeader("progressive"));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromFormatHeader(""));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromFormatHeader(null));
    }

    @Test
    public void contentType_leavesOctetStreamForBytes() {
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromContentType("application/vnd.apple.mpegurl"));
        assertEquals(ContainerSniff.DASH, ContainerSniff.fromContentType("application/dash+xml"));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromContentType("video/mp4"));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromContentType("application/octet-stream"));
    }

    @Test
    public void url_knownSuffixSkipsSniff() {
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromUrl("http://127.0.0.1/a.m3u8?token=1"));
        assertEquals(ContainerSniff.DASH, ContainerSniff.fromUrl("http://cdn/x.mpd"));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromUrl("http://cdn/movie.mp4"));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromUrl("http://cdn/a.mp3"));
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromUrl("http://cdn/live/channel"));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromUrl("http://127.0.0.1:9978/proxy?do=1"));
    }

    @Test
    public void bytes_distinguishContainers() {
        assertEquals(ContainerSniff.HLS, ContainerSniff.fromBytes("#EXTM3U\n#EXTINF:1".getBytes()));
        assertEquals(ContainerSniff.DASH, ContainerSniff.fromBytes("<MPD xmlns=\"urn:mpeg:dash\">".getBytes()));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromBytes(new byte[]{0, 0, 0, 0x18, 'f', 't', 'y', 'p'}));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromBytes(new byte[]{'F', 'L', 'V', 1}));
        assertEquals(ContainerSniff.PROGRESSIVE, ContainerSniff.fromBytes(new byte[]{0x1a, 0x45, (byte) 0xdf, (byte) 0xa3}));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromBytes(new byte[]{0, 1, 2, 3}));
        assertEquals(ContainerSniff.UNKNOWN, ContainerSniff.fromBytes(null));
    }
}
