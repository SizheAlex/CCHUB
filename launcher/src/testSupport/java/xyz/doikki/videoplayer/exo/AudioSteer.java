package xyz.doikki.videoplayer.exo;

/**
 * 无损环绕（TrueHD、DTS-HD）在电视盒子上经常只能软解，播几秒就卡住，而且不会报错。
 * 同一条片子里如果还有 E-AC3、AC3 或 AAC，就改用那一条。
 */
public final class AudioSteer {
    public static final class Track {
        public final String mime;
        public final String language;
        public final boolean selected;
        public final int channels;

        public Track(String mime, String language, boolean selected, int channels) {
            this.mime = mime == null ? "" : mime;
            this.language = language == null ? "" : language;
            this.selected = selected;
            this.channels = channels;
        }
    }

    private AudioSteer() {
    }

    /** 该换成的音轨下标；当前选择可以继续用时返回 -1。 */
    public static int chosenIndex(Track[] tracks) {
        if (tracks == null || tracks.length == 0) {
            return -1;
        }
        int heavy = -1;
        String language = "";
        for (int i = 0; i < tracks.length; i++) {
            Track track = tracks[i];
            if (track != null && track.selected && heavy(track.mime)) {
                heavy = i;
                language = track.language;
                break;
            }
        }
        if (heavy < 0) {
            return -1;
        }
        int best = -1;
        int bestRank = Integer.MAX_VALUE;
        int bestChannels = -1;
        boolean bestSameLanguage = false;
        for (int i = 0; i < tracks.length; i++) {
            Track track = tracks[i];
            if (track == null || i == heavy) {
                continue;
            }
            int rank = rank(track.mime);
            if (rank < 0) {
                continue;
            }
            boolean same = language.length() > 0 && language.equalsIgnoreCase(track.language);
            boolean betterLanguage = same && !bestSameLanguage;
            boolean betterRank = same == bestSameLanguage && rank < bestRank;
            boolean betterChannels = same == bestSameLanguage && rank == bestRank && track.channels > bestChannels;
            if (best < 0 || betterLanguage || betterRank || betterChannels) {
                best = i;
                bestRank = rank;
                bestChannels = track.channels;
                bestSameLanguage = same;
            }
        }
        return best;
    }

    static boolean heavy(String mime) {
        String value = mime == null ? "" : mime.toLowerCase();
        return value.contains("true-hd") || value.contains("truehd")
                || value.contains("dts.hd") || value.contains("dts-hd") || value.contains("dtshd");
    }

    /** 越小越优先。不能在电视上稳定解码的格式返回 -1。 */
    static int rank(String mime) {
        String value = mime == null ? "" : mime.toLowerCase();
        if (value.contains("eac3") || value.contains("ec-3") || value.contains("e-ac-3")) {
            return 0;
        }
        if (value.contains("ac3") || value.contains("ac-3")) {
            return 1;
        }
        if (value.contains("mp4a") || value.contains("aac")) {
            return 2;
        }
        return -1;
    }
}
