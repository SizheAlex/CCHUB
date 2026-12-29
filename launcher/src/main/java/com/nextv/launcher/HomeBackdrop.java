package com.nextv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** 启动器背景：默认是 Apple TV 的格陵兰大冰川，也可在背景面板里换成别的视频。 */
final class HomeBackdrop {
    static final String DEFAULT_ID = "B8F204CE-6024-49AB-85F9-7CA2F6DCD226";
    static final String DEFAULT_KEY = "apple:" + DEFAULT_ID;
    static final String DEFAULT_FILE = "apple-" + DEFAULT_ID + ".mov";
    static final String DEFAULT_URL =
            "https://sylvan.apple.com/itunes-assets/Aerials116/v4/97/e9/06/97e90616-1227-c670-6118-bd5ae991b43b/comp_GL_G004_C010_PSNK_v04_SDR_PS_FINAL_20180709_SDR_2K_AVC.mov";
    static final long DEFAULT_SIZE = 220186694L;

    private static final String PREF = "nextv_launcher";
    private static final String MODE = "backdrop_mode";
    private static final String VIDEO_ID = "backdrop_video_id";
    private static final String VIDEO_KEY = "backdrop_video_key";
    private static final String VIDEO_PATH = "backdrop_video_path";
    private static final String MODE_VIDEO = "video";
    private static volatile boolean ensuring;

    interface Ready {
        void onReady();
    }

    private HomeBackdrop() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static File folder(Context context) {
        return new File(context.getFilesDir(), "backdrop");
    }

    static boolean videoMode(Context context) {
        return MODE_VIDEO.equals(prefs(context).getString(MODE, "")) && video(context) != null;
    }

    /** 已下载的背景视频；文件不在了就当没有。 */
    static File video(Context context) {
        String path = prefs(context).getString(VIDEO_PATH, "");
        if (path.length() == 0) {
            return null;
        }
        File file = new File(path);
        return file.isFile() ? file : null;
    }

    static String videoKey(Context context) {
        if (video(context) == null) {
            return "";
        }
        String key = prefs(context).getString(VIDEO_KEY, "");
        if (key.startsWith("pixabay:")) {
            key = "legacy:" + key.substring("pixabay:".length());
            prefs(context).edit().putString(VIDEO_KEY, key).commit();
        }
        if (key.length() > 0) {
            return key;
        }
        int id = prefs(context).getInt(VIDEO_ID, 0);
        return id == 0 ? "" : "legacy:" + id;
    }

    /** 背景实际要播的视频：不是视频模式时为 null。 */
    static String playing(Context context) {
        if (!videoMode(context)) {
            return null;
        }
        File file = video(context);
        return file == null ? null : file.getAbsolutePath();
    }

    static void useVideo(Context context) {
        prefs(context).edit().putString(MODE, MODE_VIDEO).commit();
    }

    /**
     * 还没选过视频时，落到默认的格陵兰大冰川。
     * 文件已经在本地就立刻启用；否则后台下载，完成后再回调。
     */
    static void ensureDefault(final Context context, final Ready ready) {
        if (videoMode(context)) {
            return;
        }
        final File target = new File(folder(context), DEFAULT_FILE);
        if (target.isFile() && target.length() > 0) {
            useVideo(context, DEFAULT_KEY, target);
            if (ready != null) {
                ready.onReady();
            }
            return;
        }
        if (ensuring) {
            return;
        }
        ensuring = true;
        final Context app = context.getApplicationContext();
        Tasks.io("backdrop-default", new Runnable() {
            @Override
            public void run() {
                boolean ok = BackdropDownload.download(DEFAULT_URL, DEFAULT_SIZE, target, null);
                ensuring = false;
                if (!ok) {
                    Notice.warn(Notice.ART, "default backdrop download failed");
                    return;
                }
                if (videoMode(app)) {
                    return;
                }
                useVideo(app, DEFAULT_KEY, target);
                if (ready != null) {
                    ready.onReady();
                }
            }
        });
    }

    /** 换成新下载的视频，并删掉之前下载的，盒子空间有限。 */
    static void useVideo(Context context, String key, File file) {
        prefs(context).edit()
                .putString(MODE, MODE_VIDEO)
                .putString(VIDEO_KEY, key == null ? "" : key)
                .putString(VIDEO_PATH, file.getAbsolutePath())
                .commit();
        File[] old = folder(context).listFiles();
        if (old == null) {
            return;
        }
        for (File item : old) {
            if (!item.equals(file) && !item.getName().endsWith(".part")) {
                item.delete();
            }
        }
    }
}
