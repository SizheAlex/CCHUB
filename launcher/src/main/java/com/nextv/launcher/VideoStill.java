package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;

/** 背景视频的一帧静图，存在视频旁边（同名 .jpg），只截一次。 */
final class VideoStill {
    private VideoStill() {
    }

    /** 阻塞调用，放在后台线程。 */
    static Bitmap load(String videoPath) {
        if (videoPath == null || videoPath.length() == 0) {
            return null;
        }
        File still = new File(videoPath + ".jpg");
        if (!still.isFile()) {
            return null;
        }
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

    /** 只有缓存缺失或全黑时才从播放中的 Surface 补一张，无需再启动解码器截帧。 */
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
