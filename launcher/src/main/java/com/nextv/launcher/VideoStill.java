package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;

/** 背景视频的一帧静图，存在视频旁边（同名 .jpg），只截一次。 */
final class VideoStill {
    private VideoStill() {
    }

    /** 只在切换视频或重建桌面时从后台调用。独立视频图层不一定能用 PixelCopy 截图。 */
    static Bitmap load(String videoPath) {
        if (videoPath == null || videoPath.length() == 0) {
            return null;
        }
        File video = new File(videoPath);
        if (!video.isFile()) {
            return null;
        }
        File still = new File(videoPath + ".jpg");
        if (fresh(video, still)) {
            Bitmap cached = read(still);
            if (cached != null) {
                return cached;
            }
        }
        Bitmap frame = extract(videoPath);
        if (frame != null) {
            save(videoPath, frame);
        }
        return frame;
    }

    static boolean fresh(File video, File still) {
        return video.isFile() && still.isFile() && still.length() > 0
                && still.lastModified() >= video.lastModified();
    }

    private static Bitmap read(File still) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        // 旧版可能按原视频分辨率存了 4K 图，不让大图常驻内存。
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(still.getAbsolutePath(), options);
        options.inSampleSize = 1;
        while (options.outWidth / options.inSampleSize > DesignScaleLayout.DESIGN_WIDTH
                || options.outHeight / options.inSampleSize > DesignScaleLayout.DESIGN_HEIGHT) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap frame = BitmapFactory.decodeFile(still.getAbsolutePath(), options);
        if (!hasPicture(frame)) {
            PosterFace.recycle(frame);
            return null;
        }
        return frame;
    }

    /** 先找片头关键帧。遇到全黑片头再取一张接近视频淡入时刻的画面。 */
    private static Bitmap extract(String videoPath) {
        MediaMetadataRetriever retriever = null;
        try {
            retriever = new MediaMetadataRetriever();
            retriever.setDataSource(videoPath);
            for (int i = 0; i < 2; i++) {
                long timeUs = i == 0 ? 0L : 1_200_000L;
                int option = i == 0 ? MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        : MediaMetadataRetriever.OPTION_CLOSEST;
                Bitmap frame;
                if (Build.VERSION.SDK_INT >= 27) {
                    frame = retriever.getScaledFrameAtTime(timeUs, option, 1280, 720);
                } else {
                    frame = retriever.getFrameAtTime(timeUs, option);
                }
                if (hasPicture(frame)) {
                    return frame;
                }
                PosterFace.recycle(frame);
            }
        } catch (RuntimeException error) {
            Notice.warn(Notice.ART, "backdrop still extraction", error);
        } finally {
            if (retriever != null) {
                try {
                    retriever.release();
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    /** 旧版本可能把片头的全黑帧存成了封面。用稀疏采样保留正常的暗景。 */
    static boolean hasPicture(Bitmap frame) {
        if (frame == null || frame.isRecycled()) {
            return false;
        }
        int lit = 0;
        for (int y = 0; y < 9; y++) {
            for (int x = 0; x < 16; x++) {
                int color = frame.getPixel((2 * x + 1) * frame.getWidth() / 32,
                        (2 * y + 1) * frame.getHeight() / 18);
                if (((color >> 16) & 255) + ((color >> 8) & 255) + (color & 255) >= 40
                        && ++lit >= 4) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 完整写入后再替换，避免下一次打开时读到半张图。 */
    static void save(String videoPath, Bitmap frame) {
        if (!new File(videoPath).isFile()) {
            return;
        }
        File still = new File(videoPath + ".jpg");
        File temporary = new File(still.getAbsolutePath() + ".part");
        try {
            FileOutputStream output = new FileOutputStream(temporary);
            try {
                if (!frame.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                    temporary.delete();
                    return;
                }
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
