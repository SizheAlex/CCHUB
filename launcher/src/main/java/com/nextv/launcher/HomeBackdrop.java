package com.nextv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** 启动器背景：内置背景图，或从背景面板下载到本地的一段视频。 */
final class HomeBackdrop {
    private static final String PREF = "nextv_launcher";
    private static final String MODE = "backdrop_mode";
    private static final String VIDEO_ID = "backdrop_video_id";
    private static final String VIDEO_PATH = "backdrop_video_path";
    private static final String MODE_VIDEO = "video";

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

    static int videoId(Context context) {
        return video(context) == null ? 0 : prefs(context).getInt(VIDEO_ID, 0);
    }

    /** 背景实际要播的视频：不是视频模式时为 null。 */
    static String playing(Context context) {
        if (!videoMode(context)) {
            return null;
        }
        File file = video(context);
        return file == null ? null : file.getAbsolutePath();
    }

    static void useImage(Context context) {
        prefs(context).edit().putString(MODE, "image").commit();
    }

    static void useVideo(Context context) {
        prefs(context).edit().putString(MODE, MODE_VIDEO).commit();
    }

    /** 换成新下载的视频，并删掉之前下载的，盒子空间有限。 */
    static void useVideo(Context context, int id, File file) {
        prefs(context).edit()
                .putString(MODE, MODE_VIDEO)
                .putInt(VIDEO_ID, id)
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
