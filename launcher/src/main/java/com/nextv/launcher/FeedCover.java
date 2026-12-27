package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 订阅卡片的封面：订阅里排前 6 的海报一层压一层往右排开，铺满整张卡片，不加底图。
 * 画好存在 files/feed-covers/&lt;地址摘要&gt;-&lt;海报摘要&gt;.png，前 6 张海报变了才重画。
 */
final class FeedCover {
    static final int WIDTH = 640;
    static final int HEIGHT = 360;
    /** 画法改了就换这个值，旧封面会按新画法重画。 */
    private static final String STYLE = "stack-full\n";
    private static final int POSTERS = 6;
    private static final int POSTER_H = HEIGHT;
    private static final int POSTER_W = POSTER_H * 2 / 3;
    /** 第 2 到第 6 张各比前一张往右多露出的宽度，由疏到密，加起来正好铺满。 */
    private static final float[] REVEAL = {129f, 109f, 55f, 54f, 53f};
    private static final float RADIUS = 14f;

    private static final Object LOCK = new Object();
    private static final LinkedHashSet<String> PENDING = new LinkedHashSet<String>();
    /** 本次进程里已经为没有记录的订阅拉过一次列表；失败了也不反复拉。 */
    private static final Set<String> SCANNED = new HashSet<String>();
    private static boolean running;
    private static volatile Runnable changed;

    private FeedCover() {
    }

    /** 有封面画好时在主线程回调，用来刷新订阅首页。 */
    static void onChanged(Runnable listener) {
        changed = listener;
    }

    /** 已经画好的封面文件；还没有返回 null。 */
    static String path(Context context, String feedUrl) {
        if (context == null || feedUrl == null || feedUrl.length() == 0) {
            return null;
        }
        File[] files = dir(context).listFiles();
        if (files == null) {
            return null;
        }
        String prefix = digest(feedUrl) + "-";
        for (File file : files) {
            if (file.getName().startsWith(prefix) && file.getName().endsWith(".png")) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    /** 在后台把这些订阅的封面补齐或更新，一条一条来。 */
    static void ensure(Context context, List<String> feeds) {
        if (context == null || feeds == null || feeds.isEmpty()) {
            return;
        }
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (LOCK) {
            PENDING.addAll(feeds);
            if (running) {
                return;
            }
            running = true;
        }
        Tasks.io("feed-cover", new Runnable() {
            @Override
            public void run() {
                while (true) {
                    String feed;
                    synchronized (LOCK) {
                        if (PENDING.isEmpty()) {
                            running = false;
                            return;
                        }
                        feed = PENDING.iterator().next();
                        PENDING.remove(feed);
                    }
                    if (build(app, feed)) {
                        Runnable listener = changed;
                        if (listener != null) {
                            Tasks.main(listener);
                        }
                    }
                }
            }
        });
    }

    private static boolean build(Context context, String feed) {
        List<String> pictures = FeedIndex.pictures(context, feed, POSTERS);
        if (pictures.isEmpty() && path(context, feed) == null) {
            boolean first;
            synchronized (LOCK) {
                first = SCANNED.add(feed);
            }
            if (first) {
                pictures = firstPictures(PageScan.open(context, feed).cards);
            }
        }
        if (pictures.isEmpty()) {
            return false;
        }
        StringBuilder joined = new StringBuilder(STYLE);
        for (String picture : pictures) {
            joined.append(picture).append('\n');
        }
        String prefix = digest(feed) + "-";
        File target = new File(dir(context), prefix + digest(joined.toString()) + ".png");
        if (target.exists()) {
            return false;
        }
        List<Bitmap> posters = new ArrayList<Bitmap>();
        for (String picture : pictures) {
            Bitmap bitmap = PosterLoader.fetchNow(picture, 480);
            if (bitmap != null) {
                posters.add(bitmap);
            }
        }
        if (posters.isEmpty()) {
            return false;
        }
        Bitmap cover = compose(posters);
        File temp = new File(target.getPath() + ".tmp");
        FileOutputStream output = null;
        try {
            output = new FileOutputStream(temp);
            cover.compress(Bitmap.CompressFormat.PNG, 100, output);
            output.close();
            output = null;
            if (!temp.renameTo(target)) {
                temp.delete();
                return false;
            }
        } catch (Exception error) {
            Notice.warn(Notice.ART, "feed cover " + error.getClass().getSimpleName());
            temp.delete();
            return false;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
            cover.recycle();
        }
        File[] files = dir(context).listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.getName().startsWith(prefix) && !file.equals(target)) {
                    file.delete();
                }
            }
        }
        return true;
    }

    private static List<String> firstPictures(LauncherContent.Card[] cards) {
        List<String> pictures = new ArrayList<String>();
        for (int i = 0; cards != null && i < cards.length && pictures.size() < POSTERS; i++) {
            String picture = cards[i] == null ? null : cards[i].picture;
            if (picture != null && picture.length() > 0) {
                pictures.add(picture);
            }
        }
        return pictures;
    }

    /**
     * 第一张在最左最上，后面每张往右压在前一张底下，露出的宽度由宽到窄，整组铺满整张卡片。
     * 不满 6 张就按同样的疏密比例拉开；只有一张就裁成整张。
     */
    static Bitmap compose(List<Bitmap> posters) {
        Bitmap out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        int count = Math.min(posters.size(), REVEAL.length + 1);
        if (count == 1) {
            Bitmap whole = cropTo(posters.get(0), WIDTH, HEIGHT);
            canvas.drawBitmap(whole, 0f, 0f, null);
            whole.recycle();
            return out;
        }
        float reveal = 0f;
        for (int i = 1; i < count; i++) {
            reveal += REVEAL[i - 1];
        }
        float stretch = (WIDTH - POSTER_W) / reveal;
        float[] left = new float[count];
        for (int i = 1; i < count; i++) {
            left[i] = left[i - 1] + REVEAL[i - 1] * stretch;
        }
        float middle = HEIGHT / 2f;
        for (int i = count - 1; i >= 0; i--) {
            drawPoster(canvas, posters.get(i), left[i] + POSTER_W / 2f, middle);
        }
        return out;
    }

    private static Bitmap cropTo(Bitmap source, int width, int height) {
        float scale = Math.max(width / (float) source.getWidth(), height / (float) source.getHeight());
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate((width - source.getWidth() * scale) / 2f, (height - source.getHeight() * scale) / 2f);
        canvas.drawBitmap(source, matrix, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private static void drawPoster(Canvas canvas, Bitmap poster, float x, float y) {
        RectF frame = new RectF(-POSTER_W / 2f, -POSTER_H / 2f, POSTER_W / 2f, POSTER_H / 2f);
        canvas.save();
        canvas.translate(x, y);
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(0xFF000000);
        shadow.setShadowLayer(14f, 5f, 0f, 0x99000000);
        canvas.drawRoundRect(frame, RADIUS, RADIUS, shadow);
        float fit = Math.max(POSTER_W / (float) poster.getWidth(), POSTER_H / (float) poster.getHeight());
        Matrix matrix = new Matrix();
        matrix.setScale(fit, fit);
        matrix.postTranslate(-poster.getWidth() * fit / 2f, -poster.getHeight() * fit / 2f);
        BitmapShader shader = new BitmapShader(poster, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);
        Paint face = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        face.setShader(shader);
        canvas.drawRoundRect(frame, RADIUS, RADIUS, face);
        canvas.restore();
    }

    private static File dir(Context context) {
        File dir = new File(context.getFilesDir(), "feed-covers");
        if (!dir.isDirectory()) {
            dir.mkdirs();
        }
        return dir;
    }

    static String digest(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("MD5").digest(text.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                hex.append(String.format("%02x", hash[i] & 0xFF));
            }
            return hex.toString();
        } catch (Exception error) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
