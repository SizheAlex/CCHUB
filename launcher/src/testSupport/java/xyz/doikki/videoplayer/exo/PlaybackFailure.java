package xyz.doikki.videoplayer.exo;

/**
 * 把 Exo 的错误码分成封装、解码、音频、其它。
 * 数字与 ExoPlayer 2.19 的 {@code PlaybackException} 一致，这样单测不必加载 Android。
 */
public final class PlaybackFailure {
    public static final int OTHER = 0;
    public static final int PARSE = 1;
    public static final int DECODER = 2;
    public static final int AUDIO = 3;

    /** 网络失败。以前被当成封装错误并改走 HLS，现在归入 {@link #OTHER}。 */
    public static final int IO_UNSPECIFIED = 2000;
    public static final int PARSING_CONTAINER_MALFORMED = 3001;
    public static final int PARSING_MANIFEST_MALFORMED = 3002;
    public static final int PARSING_CONTAINER_UNSUPPORTED = 3003;
    public static final int PARSING_MANIFEST_UNSUPPORTED = 3004;
    public static final int DECODER_INIT_FAILED = 4001;
    public static final int DECODING_FAILED = 4003;
    public static final int DECODING_FORMAT_EXCEEDS_CAPABILITIES = 4004;
    public static final int DECODING_FORMAT_UNSUPPORTED = 4005;

    private PlaybackFailure() {
    }

    /**
     * @param errorCode Exo {@code PlaybackException.errorCode}
     * @param mime      出错轨道的 mime，没有就传空
     */
    public static int classify(int errorCode, String mime) {
        if (errorCode == PARSING_CONTAINER_MALFORMED
                || errorCode == PARSING_MANIFEST_MALFORMED
                || errorCode == PARSING_CONTAINER_UNSUPPORTED
                || errorCode == PARSING_MANIFEST_UNSUPPORTED) {
            return PARSE;
        }
        if (errorCode == DECODER_INIT_FAILED
                || errorCode == DECODING_FAILED
                || errorCode == DECODING_FORMAT_EXCEEDS_CAPABILITIES
                || errorCode == DECODING_FORMAT_UNSUPPORTED) {
            String kind = mime == null ? "" : mime.toLowerCase();
            if (kind.startsWith("audio/")) {
                return AUDIO;
            }
            return DECODER;
        }
        String kind = mime == null ? "" : mime.toLowerCase();
        if (kind.startsWith("audio/")) {
            return AUDIO;
        }
        return OTHER;
    }
}
