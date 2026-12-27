package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** 背景视频的一帧静图，存在视频旁边（同名 .jpg），只截一次。 */
final class VideoStill {
    private static final long[] FRAME_US = {0L, 1L, 1000000L, -1L};
    private static final int[] OPTIONS = {
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            MediaMetadataRetriever.OPTION_CLOSEST,
            MediaMetadataRetriever.OPTION_PREVIOUS_SYNC,
            MediaMetadataRetriever.OPTION_NEXT_SYNC
    };

    private VideoStill() {
    }

    /** 阻塞调用，放在后台线程。 */
    static Bitmap load(String videoPath) {
        if (videoPath == null || videoPath.length() == 0) {
            return null;
        }
        File still = new File(videoPath + ".jpg");
        if (!still.isFile()) {
            capture(videoPath, still);
        }
        if (!still.isFile()) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(still.getAbsolutePath(), options);
    }

    /** 把已经拿到的画面存成静帧。已有文件就不动。 */
    static void save(String videoPath, Bitmap frame) {
        if (videoPath == null || videoPath.length() == 0 || frame == null || frame.isRecycled()) {
            return;
        }
        File still = new File(videoPath + ".jpg");
        if (still.isFile()) {
            return;
        }
        write(frame, still);
    }

    private static void capture(String videoPath, File still) {
        Bitmap frame = grab(videoPath, false);
        if (frame == null) {
            frame = grab(videoPath, true);
        }
        if (frame == null) {
            return;
        }
        try {
            write(frame, still);
        } finally {
            frame.recycle();
        }
    }

    private static Bitmap grab(String videoPath, boolean useFd) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        FileInputStream input = null;
        try {
            if (useFd) {
                input = new FileInputStream(videoPath);
                retriever.setDataSource(input.getFD());
            } else {
                retriever.setDataSource(videoPath);
            }
            return firstFrame(retriever);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "backdrop still", exception);
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
            if (input != null) {
                try {
                    input.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static Bitmap firstFrame(MediaMetadataRetriever retriever) {
        for (int i = 0; i < FRAME_US.length; i++) {
            long time = FRAME_US[i];
            if (time < 0L) {
                Bitmap frame = retriever.getFrameAtTime();
                if (frame != null) {
                    return frame;
                }
                continue;
            }
            for (int j = 0; j < OPTIONS.length; j++) {
                Bitmap frame = retriever.getFrameAtTime(time, OPTIONS[j]);
                if (frame != null) {
                    return frame;
                }
            }
        }
        return null;
    }

    private static void write(Bitmap frame, File still) {
        File temporary = new File(still.getAbsolutePath() + ".part");
        try {
            FileOutputStream output = new FileOutputStream(temporary);
            try {
                frame.compress(Bitmap.CompressFormat.JPEG, 88, output);
            } finally {
                output.close();
            }
            if (!temporary.renameTo(still)) {
                temporary.delete();
            }
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "backdrop still", exception);
            temporary.delete();
        }
    }
}
