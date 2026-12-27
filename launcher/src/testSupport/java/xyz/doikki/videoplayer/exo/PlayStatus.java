package xyz.doikki.videoplayer.exo;

/**
 * 出画之前，播放器把当前步骤交给界面。界面负责显示，这里只报步骤名。
 */
public final class PlayStatus {
    public static final String OPENING = "opening";
    public static final String SNIFF = "sniff";
    public static final String AUDIO = "audio";
    public static final String VIDEO = "video";
    public static final String SURFACE = "surface";
    public static final String BASE = "base";

    public interface Listener {
        void onStatus(String step);
    }

    private static volatile Listener listener;

    private PlayStatus() {
    }

    public static void setListener(Listener next) {
        listener = next;
    }

    public static void report(String step) {
        Listener current = listener;
        if (current != null && step != null && step.length() > 0) {
            current.onStatus(step);
        }
    }
}
