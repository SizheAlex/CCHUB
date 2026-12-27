package xyz.doikki.videoplayer.exo;

/** 这次播放要不要在第一帧之前问一下出画方式。探测窗口和已经直出的播放不拦。 */
public final class PictureGate {
    public static volatile boolean holdWide;
    /** 容器没写色彩，但解码器输出已经不是贴图合成能正确显示的普通 SDR。 */
    public static volatile boolean outputWide;
    public static volatile Runnable outputWideListener;

    private PictureGate() {
    }

    /**
     * 贴图合成只稳得住 BT.709、SDR、未标或全幅的 8 位画面。
     * 数值跟 MediaFormat / Exo ColorInfo 一致：SDR=3，BT.709=1，Limited=2。
     * 非 SDR 传输（PQ、HLG、线性）、BT.2020、BT.601、电视限幅都会把颜色做偏。
     */
    public static boolean wideSignal(int transfer, int standard, int range) {
        if (transfer > 0 && transfer != 3) {
            return true;
        }
        if (standard > 0 && standard != 1) {
            return true;
        }
        return range == 2;
    }

    /** 10 位、HDR10、HDR10+、杜比。8 位 Main / Main Still 留下。 */
    public static boolean wideProfile(String mime, int profile) {
        if (profile <= 0) {
            return false;
        }
        String kind = mime == null ? "" : mime.toLowerCase();
        if (kind.contains("dolby")) {
            return true;
        }
        if (kind.contains("hevc") || kind.contains("hev1") || kind.contains("hvc1")) {
            return profile == 2 || profile == 4096 || profile == 8192;
        }
        if (kind.contains("av01") || kind.contains("av1")) {
            return profile == 2 || profile >= 4096;
        }
        if (kind.contains("vp9") || kind.contains("vp09")) {
            return profile == 4 || profile == 8 || profile >= 4096;
        }
        return false;
    }

    /** COLOR_FormatYUVP010。10 位YUV 进贴图会被收成 8 位。 */
    public static boolean wideColorFormat(int colorFormat) {
        return colorFormat == 54;
    }
}
