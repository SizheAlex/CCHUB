package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Apple TV 航拍背景。目录来自官方 Aerial 资源包，播放用 1080p H.264，
 * 这台盒子解这个格式比 4K HEVC 稳。
 */
final class AppleAerials {
    static final String CATALOG =
            "https://sylvan.apple.com/itunes-assets/Aerials126/v4/c0/45/d9/c045d9d0-9606-1535-62fe-189edb4f79eb/resources-atv-23J-2.tar";
    private static final String ENTRIES = "entries.json";
    private static final String STRINGS =
            "TVIdleScreenStrings.bundle/zh_CN.lproj/Localizable.nocache.strings";

    private AppleAerials() {
    }

    static final class Page {
        final List<BackdropClip> videos;
        final String error;

        Page(List<BackdropClip> videos, String error) {
            this.videos = videos;
            this.error = error;
        }
    }

    /** 本地已经有目录时立刻返回，避免每次打开面板都先下完整包。 */
    static Page cached(File cacheDir) {
        File entries = new File(cacheDir, ENTRIES);
        if (!entries.isFile()) {
            return new Page(new ArrayList<BackdropClip>(), "cache");
        }
        return parseCache(cacheDir);
    }

    /** 阻塞调用，放在后台线程。没有缓存才下载；下载失败时退回本地目录。 */
    static Page fetch(File cacheDir) {
        File entries = new File(cacheDir, ENTRIES);
        File strings = new File(cacheDir, "zh_CN.strings");
        try {
            downloadCatalog(cacheDir, entries, strings);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "apple aerial catalog", exception);
            if (!entries.isFile()) {
                return new Page(new ArrayList<BackdropClip>(), exception.getClass().getSimpleName());
            }
        }
        return parseCache(cacheDir);
    }

    /** 后台刷新目录文件，给下次打开用。失败时保留旧缓存。 */
    static void refresh(File cacheDir) {
        File entries = new File(cacheDir, ENTRIES);
        File strings = new File(cacheDir, "zh_CN.strings");
        try {
            downloadCatalog(cacheDir, entries, strings);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "apple aerial refresh", exception);
        }
    }

    private static Page parseCache(File cacheDir) {
        File entries = new File(cacheDir, ENTRIES);
        File strings = new File(cacheDir, "zh_CN.strings");
        try {
            Map<String, String> names = strings.isFile()
                    ? BinaryPlist.strings(readBytes(strings)) : new HashMap<String, String>();
            return new Page(parse(readText(entries), names), null);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "apple aerial parse", exception);
            return new Page(new ArrayList<BackdropClip>(), exception.getClass().getSimpleName());
        }
    }

    static List<BackdropClip> parse(String json, Map<String, String> names) throws Exception {
        JSONObject body = new JSONObject(json);
        JSONArray assets = body.optJSONArray("assets");
        List<BackdropClip> videos = new ArrayList<BackdropClip>();
        int count = assets == null ? 0 : assets.length();
        for (int i = 0; i < count; i++) {
            BackdropClip clip = clip(assets.optJSONObject(i), names);
            if (clip != null) {
                videos.add(clip);
            }
        }
        return videos;
    }

    static boolean download(BackdropClip clip, File destination, BackdropDownload.Progress progress) {
        return BackdropDownload.download(clip.url, clip.size, destination, progress);
    }

    private static BackdropClip clip(JSONObject asset, Map<String, String> names) {
        if (asset == null) {
            return null;
        }
        String id = asset.optString("id", "");
        String url = asset.optString("url-1080-H264", "");
        if (id.length() == 0 || url.length() == 0) {
            return null;
        }
        String title = title(asset, names);
        String cover = asset.optString("previewImage", "");
        if (cover.length() == 0) {
            cover = asset.optString("previewImage-900x580", "");
        }
        return new BackdropClip("apple:" + id, title, cover, url, "apple-" + id + ".mov", 0L, 0);
    }

    private static String title(JSONObject asset, Map<String, String> names) {
        String key = asset.optString("localizedNameKey", "");
        if (names != null && key.length() > 0) {
            String localized = names.get(key);
            if (localized != null && localized.trim().length() > 0) {
                return localized.trim();
            }
        }
        String label = asset.optString("accessibilityLabel", "").trim();
        return label.length() > 0 ? label : asset.optString("shotID", "");
    }

    private static void downloadCatalog(File cacheDir, File entries, File strings) throws Exception {
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
            throw new IllegalStateException("cache");
        }
        File tar = new File(cacheDir, "catalog.tar");
        HttpURLConnection connection = null;
        FileOutputStream output = null;
        try {
            connection = open(CATALOG);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + code);
            }
            output = new FileOutputStream(tar);
            InputStream input = connection.getInputStream();
            byte[] chunk = new byte[64 * 1024];
            int read;
            while ((read = input.read(chunk)) != -1) {
                output.write(chunk, 0, read);
            }
            input.close();
            output.close();
            output = null;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
        byte[] packed = readBytes(tar);
        byte[] json = TarFile.extract(packed, ENTRIES);
        if (json == null) {
            throw new IllegalStateException("entries");
        }
        write(entries, json);
        byte[] labels = TarFile.extract(packed, STRINGS);
        if (labels != null) {
            write(strings, labels);
        }
        tar.delete();
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/91.0.4472.120 Mobile Safari/537.36");
        return connection;
    }

    private static byte[] readBytes(File file) throws Exception {
        FileInputStream input = new FileInputStream(file);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = input.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        input.close();
        return buffer.toByteArray();
    }

    private static String readText(File file) throws Exception {
        return new String(readBytes(file), StandardCharsets.UTF_8);
    }

    private static void write(File file, byte[] data) throws Exception {
        FileOutputStream output = new FileOutputStream(file);
        output.write(data);
        output.close();
    }

    /** 只取出 tar 里指定的文件。Apple 的资源包是普通 ustar。 */
    static final class TarFile {
        private TarFile() {
        }

        static byte[] extract(byte[] tar, String wanted) {
            int offset = 0;
            while (offset + 512 <= tar.length) {
                String name = name(tar, offset);
                int type = tar[offset + 156] & 0xFF;
                int size = size(tar, offset);
                int start = offset + 512;
                if (start + size > tar.length) {
                    return null;
                }
                boolean regular = type == 0 || type == '0';
                if (regular && matches(name, wanted)) {
                    byte[] data = new byte[size];
                    System.arraycopy(tar, start, data, 0, size);
                    return data;
                }
                if (name.length() == 0 && size == 0 && type == 0) {
                    return null;
                }
                offset = start + ((size + 511) / 512) * 512;
            }
            return null;
        }

        private static boolean matches(String name, String wanted) {
            String clean = name.startsWith("./") ? name.substring(2) : name;
            if (ignored(clean)) {
                return false;
            }
            return clean.equals(wanted) || clean.endsWith("/" + wanted);
        }

        /** Pax 头和 macOS 的 ._ 附属文件名字会撞上真正要取的文件。 */
        private static boolean ignored(String clean) {
            if (clean.startsWith("PaxHeader/") || clean.contains("/PaxHeader/")) {
                return true;
            }
            int slash = clean.lastIndexOf('/');
            String base = slash < 0 ? clean : clean.substring(slash + 1);
            return base.startsWith("._");
        }

        private static String name(byte[] tar, int offset) {
            String base = text(tar, offset, 100);
            String prefix = text(tar, offset + 345, 155);
            if (prefix.length() == 0) {
                return base;
            }
            return prefix + "/" + base;
        }

        private static int size(byte[] tar, int offset) {
            String raw = text(tar, offset + 124, 12).trim();
            if (raw.length() == 0) {
                return 0;
            }
            return Integer.parseInt(raw, 8);
        }

        private static String text(byte[] tar, int offset, int length) {
            int end = offset;
            int limit = Math.min(tar.length, offset + length);
            while (end < limit && tar[end] != 0) {
                end++;
            }
            return new String(tar, offset, end - offset, StandardCharsets.US_ASCII);
        }
    }

    /** 只读 Apple 本地化用的二进制 plist 字典，键和值都是字符串。 */
    static final class BinaryPlist {
        private BinaryPlist() {
        }

        static Map<String, String> strings(byte[] data) {
            Map<String, String> names = new HashMap<String, String>();
            if (data == null || data.length < 40 || data[0] != 'b' || data[1] != 'p') {
                return names;
            }
            int trailer = data.length - 32;
            int offsetSize = data[trailer + 6] & 0xFF;
            int refSize = data[trailer + 7] & 0xFF;
            int count = (int) number(data, trailer + 8, 8);
            int top = (int) number(data, trailer + 16, 8);
            int table = (int) number(data, trailer + 24, 8);
            if (count <= 0 || offsetSize <= 0 || refSize <= 0 || table + count * offsetSize > trailer) {
                return names;
            }
            int[] offsets = new int[count];
            for (int i = 0; i < count; i++) {
                offsets[i] = (int) number(data, table + i * offsetSize, offsetSize);
            }
            Object root = object(data, offsets, refSize, top);
            if (!(root instanceof Map)) {
                return names;
            }
            @SuppressWarnings("unchecked")
            Map<Object, Object> dict = (Map<Object, Object>) root;
            for (Map.Entry<Object, Object> entry : dict.entrySet()) {
                if (entry.getKey() instanceof String && entry.getValue() instanceof String) {
                    names.put((String) entry.getKey(), (String) entry.getValue());
                }
            }
            return names;
        }

        private static Object object(byte[] data, int[] offsets, int refSize, int index) {
            if (index < 0 || index >= offsets.length) {
                return null;
            }
            int at = offsets[index];
            if (at < 0 || at >= data.length) {
                return null;
            }
            int marker = data[at] & 0xFF;
            int type = marker & 0xF0;
            int info = marker & 0x0F;
            if (type == 0x50) {
                return ascii(data, at + 1, info == 0x0F ? extraLength(data, at) : info,
                        info == 0x0F ? lengthBytes(data, at) : 0);
            }
            if (type == 0x60) {
                int chars = info == 0x0F ? extraLength(data, at) : info;
                int skip = info == 0x0F ? lengthBytes(data, at) : 0;
                return utf16(data, at + 1 + skip, chars);
            }
            if (type == 0xD0) {
                int n = info == 0x0F ? extraLength(data, at) : info;
                int skip = info == 0x0F ? lengthBytes(data, at) : 0;
                int keys = at + 1 + skip;
                int values = keys + n * refSize;
                Map<Object, Object> dict = new HashMap<Object, Object>();
                for (int i = 0; i < n; i++) {
                    Object key = object(data, offsets, refSize, (int) number(data, keys + i * refSize, refSize));
                    Object value = object(data, offsets, refSize, (int) number(data, values + i * refSize, refSize));
                    dict.put(key, value);
                }
                return dict;
            }
            return null;
        }

        private static int extraLength(byte[] data, int at) {
            int marker = data[at + 1] & 0xFF;
            int size = 1 << (marker & 0x0F);
            return (int) number(data, at + 2, size);
        }

        private static int lengthBytes(byte[] data, int at) {
            int marker = data[at + 1] & 0xFF;
            return 1 + (1 << (marker & 0x0F));
        }

        private static String ascii(byte[] data, int at, int length, int skip) {
            int start = at + skip;
            if (start + length > data.length) {
                return "";
            }
            return new String(data, start, length, StandardCharsets.US_ASCII);
        }

        private static String utf16(byte[] data, int at, int chars) {
            int bytes = chars * 2;
            if (at + bytes > data.length) {
                return "";
            }
            return new String(data, at, bytes, StandardCharsets.UTF_16BE);
        }

        private static long number(byte[] data, int at, int size) {
            long value = 0;
            for (int i = 0; i < size; i++) {
                value = (value << 8) | (data[at + i] & 0xFF);
            }
            return value;
        }
    }
}
