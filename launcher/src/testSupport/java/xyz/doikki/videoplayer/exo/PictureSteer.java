package xyz.doikki.videoplayer.exo;

/**
 * 选出这台电视能出画的视频轨。
 * 杜比视界解码器认得出轨道，但画不出来时，改用同片里的 HEVC / AVC。
 * 没有可换的轨时，调用方再用 {@link #baseMime} 把这一条当成底层码流来解。
 */
public final class PictureSteer {
    public static final class Track {
        public final String mime;
        public final String codecs;
        public final boolean selected;
        public final int width;
        public final int height;

        public Track(String mime, String codecs, boolean selected, int width, int height) {
            this.mime = mime == null ? "" : mime;
            this.codecs = codecs == null ? "" : codecs;
            this.selected = selected;
            this.width = width;
            this.height = height;
        }
    }

    private PictureSteer() {
    }

    /** 该换成的视频下标。当前这条就能出画时返回 -1。 */
    public static int chosenIndex(Track[] tracks) {
        if (tracks == null || tracks.length == 0) {
            return -1;
        }
        int selected = -1;
        for (int i = 0; i < tracks.length; i++) {
            if (tracks[i] != null && tracks[i].selected) {
                selected = i;
                break;
            }
        }
        if (selected < 0) {
            return unselected(tracks);
        }
        Track current = tracks[selected];
        if (hardware(current.mime) && !dolby(current.mime, current.codecs)) {
            return -1;
        }
        boolean keepLarge = dolby(current.mime, current.codecs);
        long currentPixels = pixels(current);
        int best = -1;
        int bestRank = Integer.MAX_VALUE;
        long bestPixels = -1L;
        for (int i = 0; i < tracks.length; i++) {
            Track track = tracks[i];
            if (track == null || i == selected) {
                continue;
            }
            if (!hardware(track.mime) || dolby(track.mime, track.codecs)) {
                continue;
            }
            long area = pixels(track);
            if (keepLarge && currentPixels > 0L && area > 0L && area * 2L < currentPixels) {
                continue;
            }
            int rank = rank(track.mime);
            boolean betterRank = rank < bestRank;
            boolean betterSize = rank == bestRank && area > bestPixels;
            if (best < 0 || betterRank || betterSize) {
                best = i;
                bestRank = rank;
                bestPixels = area;
            }
        }
        return best;
    }

    /** 默认选择器没选中任何画面时，挑一条能送进硬件解码器的。 */
    static int unselected(Track[] tracks) {
        int hardware = -1;
        int hardwareRank = Integer.MAX_VALUE;
        long hardwarePixels = -1L;
        int dolby = -1;
        long dolbyPixels = -1L;
        for (int i = 0; i < tracks.length; i++) {
            Track track = tracks[i];
            if (track == null) {
                continue;
            }
            long area = pixels(track);
            if (hardware(track.mime) && !dolby(track.mime, track.codecs)) {
                int rank = rank(track.mime);
                if (hardware < 0 || rank < hardwareRank || (rank == hardwareRank && area > hardwarePixels)) {
                    hardware = i;
                    hardwareRank = rank;
                    hardwarePixels = area;
                }
            } else if (dolby(track.mime, track.codecs) && (dolby < 0 || area > dolbyPixels)) {
                dolby = i;
                dolbyPixels = area;
            }
        }
        if (hardware < 0) {
            return dolby;
        }
        if (dolby >= 0 && dolbyPixels > hardwarePixels * 2L) {
            return dolby;
        }
        return hardware;
    }

    /**
     * 杜比视界这条轨该交给哪种硬件解码器。
     * 不是杜比视界时返回 null，调用方保持原样。
     */
    public static String baseMime(String mime, String codecs) {
        if (!dolby(mime, codecs)) {
            return null;
        }
        String value = codecs == null ? "" : codecs.toLowerCase();
        if (value.contains("dvav")) {
            return "video/avc";
        }
        if (value.contains("dav1")) {
            return "video/av01";
        }
        return "video/hevc";
    }

    static boolean dolby(String mime, String codecs) {
        String mimeValue = mime == null ? "" : mime.toLowerCase();
        String codecValue = codecs == null ? "" : codecs.toLowerCase();
        return mimeValue.contains("dolby")
                || codecValue.contains("dvhe") || codecValue.contains("dvh1")
                || codecValue.contains("dvav") || codecValue.contains("dav1");
    }

    static boolean hardware(String mime) {
        String value = mime == null ? "" : mime.toLowerCase();
        return value.contains("hevc") || value.contains("hvc1") || value.contains("hev1")
                || value.contains("avc") || value.contains("avc1")
                || value.contains("vp9") || value.contains("vp09");
    }

    /** 越小越优先。 */
    static int rank(String mime) {
        String value = mime == null ? "" : mime.toLowerCase();
        if (value.contains("hevc") || value.contains("hvc1") || value.contains("hev1")) {
            return 0;
        }
        if (value.contains("avc")) {
            return 1;
        }
        return 2;
    }

    private static long pixels(Track track) {
        if (track.width <= 0 || track.height <= 0) {
            return 0L;
        }
        return (long) track.width * (long) track.height;
    }
}
