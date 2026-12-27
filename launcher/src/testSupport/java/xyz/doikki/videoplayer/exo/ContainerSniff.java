package xyz.doikki.videoplayer.exo;

/**
 * 播放地址认不出封装时用的纯判断：响应头、文件头、网址标记。
 * 不访问网络，也不依赖 Android，方便单测。
 */
public final class ContainerSniff {
    public static final int UNKNOWN = 0;
    public static final int HLS = 1;
    public static final int DASH = 2;
    /** 渐进文件：MP4、MKV、FLV 等。调用方不再发嗅探请求。 */
    public static final int PROGRESSIVE = 3;

    private ContainerSniff() {
    }

    /** {@code TVBox-Format} 头。认不出时返回 {@link #UNKNOWN}。 */
    public static int fromFormatHeader(String format) {
        if (format == null) {
            return UNKNOWN;
        }
        String value = format.trim().toLowerCase();
        if (value.length() == 0) {
            return UNKNOWN;
        }
        if (value.equals("hls") || value.contains("mpegurl") || value.contains("m3u8")) {
            return HLS;
        }
        if (value.equals("dash") || value.equals("mpd") || value.contains("dash+xml")) {
            return DASH;
        }
        if (value.equals("progressive") || value.equals("mp4") || value.equals("mkv") || value.equals("flv")) {
            return PROGRESSIVE;
        }
        return UNKNOWN;
    }

    /** HTTP {@code Content-Type}。{@code octet-stream} 留给文件头。 */
    public static int fromContentType(String contentType) {
        if (contentType == null) {
            return UNKNOWN;
        }
        String value = contentType.trim().toLowerCase();
        if (value.length() == 0 || value.contains("octet-stream")) {
            return UNKNOWN;
        }
        if (value.contains("mpegurl") || value.contains("m3u8")) {
            return HLS;
        }
        if (value.contains("dash+xml") || value.contains("dash")) {
            return DASH;
        }
        if (value.startsWith("video/") || value.startsWith("audio/") || value.contains("matroska")) {
            return PROGRESSIVE;
        }
        return UNKNOWN;
    }

    /**
     * 网址本身已经说明封装时返回对应类型，否则 {@link #UNKNOWN}，调用方再读文件头。
     */
    public static int fromUrl(String url) {
        if (url == null || url.length() == 0) {
            return UNKNOWN;
        }
        String lower = url.toLowerCase();
        String path = pathOf(lower);
        if (path.endsWith(".mp3") || path.endsWith(".m4a") || path.endsWith(".aac")
                || path.endsWith(".flac") || path.endsWith(".wav") || path.endsWith(".ogg")
                || path.endsWith(".opus") || path.endsWith(".amr")) {
            return PROGRESSIVE;
        }
        if (lower.contains(".mpd") || lower.contains("type=mpd") || lower.contains("type=dash")
                || lower.contains("format=mpd") || lower.contains("format=dash")) {
            return DASH;
        }
        if (lower.contains("m3u8") || lower.contains("type=hls") || lower.contains("format=hls")) {
            return HLS;
        }
        if (path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".mkv")
                || path.endsWith(".flv") || path.endsWith(".ts") || path.endsWith(".avi")
                || path.endsWith(".mov")) {
            return PROGRESSIVE;
        }
        String bare = lower;
        int cut = bare.indexOf('?');
        int hash = bare.indexOf('#');
        if (hash >= 0 && (cut < 0 || hash < cut)) {
            cut = hash;
        }
        if (cut >= 0) {
            bare = bare.substring(0, cut);
        }
        if (bare.endsWith("/live.php") || bare.contains("/live/")) {
            return HLS;
        }
        return UNKNOWN;
    }

    /** 前几十个字节。认不出返回 {@link #UNKNOWN}。 */
    public static int fromBytes(byte[] data) {
        if (data == null || data.length == 0) {
            return UNKNOWN;
        }
        int start = 0;
        if (data.length >= 3 && (data[0] & 0xff) == 0xef && (data[1] & 0xff) == 0xbb && (data[2] & 0xff) == 0xbf) {
            start = 3;
        }
        while (start < data.length) {
            byte b = data[start];
            if (b != ' ' && b != '\n' && b != '\r' && b != '\t') {
                break;
            }
            start++;
        }
        if (region(data, start, "#EXTM3U")) {
            return HLS;
        }
        if (region(data, start, "<MPD") || (region(data, start, "<?xml") && contains(data, "MPD"))) {
            return DASH;
        }
        if (region(data, start, "FLV")) {
            return PROGRESSIVE;
        }
        if (start + 8 <= data.length
                && data[start + 4] == 'f' && data[start + 5] == 't'
                && data[start + 6] == 'y' && data[start + 7] == 'p') {
            return PROGRESSIVE;
        }
        if (start + 4 <= data.length
                && (data[start] & 0xff) == 0x1a && (data[start + 1] & 0xff) == 0x45
                && (data[start + 2] & 0xff) == 0xdf && (data[start + 3] & 0xff) == 0xa3) {
            return PROGRESSIVE;
        }
        return UNKNOWN;
    }

    public static String name(int kind) {
        if (kind == HLS) {
            return "hls";
        }
        if (kind == DASH) {
            return "dash";
        }
        if (kind == PROGRESSIVE) {
            return "progressive";
        }
        return "";
    }

    private static String pathOf(String lowerUrl) {
        int end = lowerUrl.length();
        int query = lowerUrl.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        int slash = lowerUrl.lastIndexOf('/', end - 1);
        int scheme = lowerUrl.indexOf("://");
        if (slash < 0) {
            return scheme >= 0 ? lowerUrl.substring(scheme + 3, end) : lowerUrl.substring(0, end);
        }
        return lowerUrl.substring(slash, end);
    }

    private static boolean region(byte[] data, int offset, String text) {
        if (offset < 0 || offset + text.length() > data.length) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (data[offset + i] != (byte) text.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(byte[] data, String text) {
        int limit = data.length - text.length();
        for (int i = 0; i <= limit; i++) {
            if (region(data, i, text)) {
                return true;
            }
        }
        return false;
    }
}
