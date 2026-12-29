package com.nextv.launcher;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AppleAerialsTest {
    @Test
    public void parseReadsTitleCoverAndPlayableUrl() throws Exception {
        String json = "{"
                + "\"assets\":[{"
                + "\"id\":\"009BA758-7060-4479-8EE8-FB9B40C8FB97\","
                + "\"accessibilityLabel\":\"Korea and Japan Night\","
                + "\"localizedNameKey\":\"GMT026_363A_103NC_E1027_KOREA_JAPAN_NIGHT_NAME\","
                + "\"previewImage\":\"https://example.com/cover.png\","
                + "\"url-1080-H264\":\"https://example.com/clip.mov\""
                + "}]}";
        Map<String, String> names = new HashMap<String, String>();
        names.put("GMT026_363A_103NC_E1027_KOREA_JAPAN_NIGHT_NAME", "韩国与日本夜景");
        List<BackdropClip> videos = AppleAerials.parse(json, names);
        assertEquals(1, videos.size());
        BackdropClip clip = videos.get(0);
        assertEquals("apple:009BA758-7060-4479-8EE8-FB9B40C8FB97", clip.key);
        assertEquals("韩国与日本夜景", clip.title);
        assertEquals("https://example.com/cover.png", clip.cover);
        assertEquals("https://example.com/clip.mov", clip.url);
        assertEquals("apple-009BA758-7060-4479-8EE8-FB9B40C8FB97.mov", clip.fileName);
    }

    @Test
    public void parseFallsBackToEnglishLabel() throws Exception {
        String json = "{"
                + "\"assets\":[{"
                + "\"id\":\"A1\","
                + "\"accessibilityLabel\":\"Dubai\","
                + "\"url-1080-H264\":\"https://example.com/dubai.mov\""
                + "}]}";
        List<BackdropClip> videos = AppleAerials.parse(json, new HashMap<String, String>());
        assertEquals("Dubai", videos.get(0).title);
    }

    @Test
    public void binaryPlistReadsChineseNames() {
        byte[] data = Base64.getDecoder().decode(
                "YnBsaXN0MDDSAQIDBF8QFUEwMDFfQzAwMV8xMjA1MzBfTkFNRV8QLkdNVDAyNl8zNjNBXzEwM05DX0UxMDI3X0tPUkVBX0pBUEFOX05JR0hUX05BTUVkUxdZJ4l/bQtnl+lW/U4OZeVnLFkcZm8IDSVWXwAAAAAAAAEBAAAAAAAAAAUAAAAAAAAAAAAAAAAAAABu");
        Map<String, String> names = AppleAerials.BinaryPlist.strings(data);
        assertEquals("北大西洋", names.get("A001_C001_120530_NAME"));
        assertEquals("韩国与日本夜景", names.get("GMT026_363A_103NC_E1027_KOREA_JAPAN_NIGHT_NAME"));
    }

    @Test
    public void cachedReadsLocalCatalogWithoutNetwork() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                "aerial-cache-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        File entries = new File(dir, "entries.json");
        FileOutputStream output = new FileOutputStream(entries);
        output.write(("{\"assets\":[{"
                + "\"id\":\"A1\","
                + "\"accessibilityLabel\":\"Dubai\","
                + "\"previewImage\":\"https://example.com/dubai.png\","
                + "\"url-1080-H264\":\"https://example.com/dubai.mov\""
                + "}]}").getBytes(StandardCharsets.UTF_8));
        output.close();
        AppleAerials.Page page = AppleAerials.cached(dir);
        assertEquals(null, page.error);
        assertEquals(1, page.videos.size());
        assertEquals("Dubai", page.videos.get(0).title);
        entries.delete();
        dir.delete();
    }

    @Test
    public void tarExtractFindsEntriesJson() {
        byte[] tar = tar("entries.json", "{\"assets\":[]}");
        byte[] found = AppleAerials.TarFile.extract(tar, "entries.json");
        assertTrue(found != null && new String(found).contains("assets"));
    }

    @Test
    public void tarExtractSkipsPaxHeaderNamedLikeTheFile() {
        byte[] pax = tarEntry("./PaxHeader/entries.json", "30 mtime=1\n", 'x');
        byte[] real = tarEntry("./entries.json", "{\"assets\":[]}", '0');
        byte[] tar = new byte[pax.length + real.length + 1024];
        System.arraycopy(pax, 0, tar, 0, pax.length);
        System.arraycopy(real, 0, tar, pax.length, real.length);
        byte[] found = AppleAerials.TarFile.extract(tar, "entries.json");
        assertTrue(found != null && new String(found).contains("assets"));
    }

    private static byte[] tar(String name, String body) {
        return tarEntry(name, body, '0');
    }

    private static byte[] tarEntry(String name, String body, char type) {
        byte[] data = body.getBytes();
        byte[] tar = new byte[512 + ((data.length + 511) / 512) * 512];
        byte[] raw = name.getBytes();
        System.arraycopy(raw, 0, tar, 0, raw.length);
        String size = String.format("%011o", data.length);
        byte[] sizeBytes = size.getBytes();
        System.arraycopy(sizeBytes, 0, tar, 124, sizeBytes.length);
        tar[156] = (byte) type;
        System.arraycopy(data, 0, tar, 512, data.length);
        return tar;
    }
}
