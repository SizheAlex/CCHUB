package com.nextv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;

/** Downloads a poster URL onto a card. A late result is dropped if the card has moved on. */
final class PosterLoader {
    private static final int MAX_EDGE = 360;
    /**
     * LIFO 队列：最近请求的（也就是用户正看着的）卡片先加载，滚过去的排后面。
     * 背景封面单张接近 1 MB，线程太少时第一屏会拖很久。
     */
    private static final ExecutorService EXECUTOR = new java.util.concurrent.ThreadPoolExecutor(
            5, 5, 30L, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.LinkedBlockingDeque<Runnable>() {
                @Override
                public boolean offer(Runnable runnable) {
                    return offerFirst(runnable);
                }
            });
    /** 背景封面按提交顺序加载，第一行先出来，再往下铺。 */
    private static final ExecutorService ORDERED = new java.util.concurrent.ThreadPoolExecutor(
            5, 5, 30L, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.LinkedBlockingQueue<Runnable>());
    // 同时限制条数和解码后的字节数。单张超大图片也不能挤占整个进程的内存。
    private static final LruCache<String, Bitmap> CACHE = bitmapCache(48, 12);
    private static final LruCache<String, Bitmap> BACKDROP_CACHE = bitmapCache(4, 8);
    static final long FACE_RETRY_MS = 5000L;

    private static LruCache<String, Bitmap> bitmapCache(int count, int mib) {
        int budget = mib * 1024 * 1024;
        return new LruCache<String, Bitmap>(budget) {
            @Override
            protected int sizeOf(String key, Bitmap bitmap) {
                return Math.max(budget / count, bitmap.getAllocationByteCount());
            }
        };
    }
    /** 最近失败过的 URL → 失败时刻。FAIL_TTL 内不再重试，坏链接不会在每次滚动时反复请求。 */
    private static final LruCache<String, Long> FAILED = new LruCache<String, Long>(128);
    private static final long FAIL_TTL = 5L * 60L * 1000L;
    private static volatile File diskCache;

    private PosterLoader() {
    }

    static void useDiskCache(File directory) {
        diskCache = directory;
    }

    interface Ready {
        void onReady(Bitmap bitmap);

        default boolean active() {
            return true;
        }
    }

    static void loadBitmap(final View host, final String picture, final Ready ready) {
        loadBitmap(host, picture, MAX_EDGE, 2000000, ready);
    }

    static void loadBitmap(final View host, final String picture, final int maxEdge, final int maxBytes,
                           final Ready ready) {
        if (host == null || picture == null || picture.length() == 0 || ready == null) {
            return;
        }
        Bitmap cached;
        synchronized (CACHE) {
            cached = CACHE.get(picture);
        }
        if (cached != null && !cached.isRecycled()
                && Math.max(cached.getWidth(), cached.getHeight()) + 8 >= maxEdge) {
            ready.onReady(cached);
            return;
        }
        if (recentlyFailed(picture)) {
            return;
        }
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = fetch(picture, maxEdge, maxBytes);
                if (bitmap == null) {
                    noteFailure(picture);
                    return;
                }
                synchronized (CACHE) {
                    keepLarger(picture, bitmap);
                }
                host.post(new Runnable() {
                    @Override
                    public void run() {
                        ready.onReady(bitmap);
                    }
                });
            }
        });
    }

    /**
     * 片库和搜索要的是最终显示尺寸的圆角海报。裁切和 clipPath 放在加载线程，
     * 主线程只收已经烘焙好的图，避免海报陆续到达时把换焦动画卡住。
     */
    static void loadFace(View host, String picture, int maxEdge, int maxBytes,
                         int width, int height, float radius, Ready ready) {
        loadFace(EXECUTOR, host, picture, maxEdge, maxBytes, width, height, radius, ready);
    }

    static void loadFaceInOrder(View host, String picture, int maxEdge, int maxBytes,
                                int width, int height, float radius, Ready ready) {
        loadFace(ORDERED, host, picture, maxEdge, maxBytes, width, height, radius, ready);
    }

    private static void loadFace(ExecutorService executor, View host, String picture, int maxEdge,
                                 int maxBytes, int width, int height, float radius, Ready ready) {
        if (host == null || picture == null || picture.isEmpty() || ready == null) {
            return;
        }
        executor.execute(() -> {
            if (!ready.active()) {
                return;
            }
            Bitmap source = CACHE.get(picture);
            if (source == null || source.isRecycled()
                    || Math.max(source.getWidth(), source.getHeight()) + 8 < maxEdge) {
                Long failed = FAILED.get(picture);
                if (failed == null || System.currentTimeMillis() - failed >= FACE_RETRY_MS) {
                    Bitmap fetched = fetch(picture, maxEdge, maxBytes);
                    if (fetched == null) {
                        noteFailure(picture);
                    } else {
                        FAILED.remove(picture);
                        synchronized (CACHE) {
                            keepLarger(picture, fetched);
                        }
                        source = fetched;
                    }
                }
            }
            if (!ready.active()) {
                return;
            }
            Bitmap face = PosterFace.cover(source, width, height, radius);
            if (!ready.active()) {
                PosterFace.recycle(face);
                return;
            }
            if (face != null) {
                face.prepareToDraw();
            }
            // 失败也要通知调用方，避免 URL 永远留在加载集合中。
            host.post(() -> ready.onReady(face));
        });
    }

    static void load(final ImageView view, final String picture) {
        view.setTag(picture);
        Bitmap cached;
        synchronized (CACHE) {
            cached = CACHE.get(picture);
        }
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
            view.setVisibility(ImageView.VISIBLE);
            return;
        }
        view.setImageDrawable(null);
        view.setVisibility(ImageView.GONE);
        if (recentlyFailed(picture)) {
            return;
        }
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = fetch(picture, MAX_EDGE, 2000000);
                if (bitmap == null) {
                    noteFailure(picture);
                    return;
                }
                synchronized (CACHE) {
                    keepLarger(picture, bitmap);
                }
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!picture.equals(view.getTag())) {
                            return;
                        }
                        view.setImageBitmap(bitmap);
                        view.setVisibility(ImageView.VISIBLE);
                    }
                });
            }
        });
    }

    static void loadBackdropBitmap(final View host, final String picture, final Ready ready) {
        if (host == null || picture == null || picture.length() == 0 || ready == null) {
            return;
        }
        Bitmap cached;
        synchronized (BACKDROP_CACHE) {
            cached = BACKDROP_CACHE.get(picture);
        }
        if (cached != null && !cached.isRecycled()) {
            ready.onReady(cached);
            return;
        }
        if (recentlyFailed(picture)) {
            ready.onReady(null);
            return;
        }
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                if (!ready.active()) {
                    return;
                }
                final Bitmap bitmap = fetch(picture, 1920, 5000000);
                if (!ready.active()) {
                    PosterFace.recycle(bitmap);
                    return;
                }
                if (bitmap == null) {
                    noteFailure(picture);
                } else {
                    synchronized (BACKDROP_CACHE) {
                        BACKDROP_CACHE.put(picture, bitmap);
                    }
                }
                host.post(new Runnable() {
                    @Override
                    public void run() {
                        ready.onReady(bitmap);
                    }
                });
            }
        });
    }

    static void loadBackdrop(final ImageView view, final String picture, final Runnable ready) {
        view.setTag(picture);
        Bitmap cached;
        synchronized (BACKDROP_CACHE) {
            cached = BACKDROP_CACHE.get(picture);
        }
        if (cached != null && !cached.isRecycled()) {
            view.setImageBitmap(cached);
            view.post(ready);
            return;
        }
        if (recentlyFailed(picture)) {
            return;
        }
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = fetch(picture, 1920, 5000000);
                if (bitmap == null) {
                    noteFailure(picture);
                    return;
                }
                synchronized (BACKDROP_CACHE) {
                    BACKDROP_CACHE.put(picture, bitmap);
                }
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!picture.equals(view.getTag())) {
                            return;
                        }
                        view.setImageBitmap(bitmap);
                        ready.run();
                    }
                });
            }
        });
    }

    private static boolean recentlyFailed(String url) {
        Long at;
        synchronized (FAILED) {
            at = FAILED.get(url);
        }
        return at != null && System.currentTimeMillis() - at < FAIL_TTL;
    }

    private static void noteFailure(String url) {
        synchronized (FAILED) {
            FAILED.put(url, System.currentTimeMillis());
        }
    }

    /** 在调用线程里直接取一张图，不进缓存也不排队。 */
    static Bitmap fetchNow(String picture, int maxEdge) {
        if (picture == null || picture.length() == 0) {
            return null;
        }
        return fetch(picture, maxEdge, 3000000);
    }

    private static Bitmap fetch(String raw) {
        return fetch(raw, MAX_EDGE, 2000000);
    }

    private static Bitmap fetch(String raw, int maxEdge, int maxBytes) {
        HttpURLConnection connection = null;
        try {
            String url = raw;
            String referer = null;
            String agent = null;
            int marker = url.indexOf('@');
            if (marker > 0) {
                String extra = url.substring(marker + 1);
                url = url.substring(0, marker);
                referer = field(extra, "Referer");
                agent = field(extra, "User-Agent");
            }
            if (url.length() == 0 || url.startsWith("data:")) {
                return null;
            }
            if (url.startsWith("/")) {
                return decodeFile(url, maxEdge);
            }
            File cached = diskFile(url);
            if (cached != null && cached.isFile() && cached.length() > 0) {
                Bitmap fromDisk = decodeFile(cached.getAbsolutePath(), maxEdge);
                if (fromDisk != null) {
                    return fromDisk;
                }
                cached.delete();
            }
            if (referer == null && url.contains("doubanio.com")) {
                referer = "https://movie.douban.com/";
            }
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(12000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", agent != null ? agent
                    : "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/91.0.4472.120 Mobile Safari/537.36");
            if (referer != null) {
                connection.setRequestProperty("Referer", referer);
            }
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Notice.info(Notice.ART, "poster " + code + " " + url);
                return null;
            }
            InputStream input = connection.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int total = 0;
            int read;
            boolean complete = true;
            while ((read = input.read(chunk)) != -1) {
                if (total + read > maxBytes) {
                    complete = false;
                    break;
                }
                buffer.write(chunk, 0, read);
                total += read;
            }
            input.close();
            byte[] bytes = buffer.toByteArray();
            if (complete) {
                writeDisk(cached, bytes);
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            options.inSampleSize = sample(bounds.outWidth, bounds.outHeight, maxEdge);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "poster failed " + exception.getClass().getSimpleName());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    static boolean save(String picture, java.io.File destination) {
        Bitmap bitmap = fetch(picture, 1280, 4000000);
        if (bitmap == null) {
            return false;
        }
        java.io.File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        java.io.File temporary = new java.io.File(destination.getAbsolutePath() + ".part");
        java.io.FileOutputStream output = null;
        try {
            output = new java.io.FileOutputStream(temporary);
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 86, output)) {
                return false;
            }
            output.close();
            output = null;
            if (destination.exists() && !destination.delete()) {
                return false;
            }
            return temporary.renameTo(destination);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "poster save " + exception.getClass().getSimpleName());
            return false;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
            if (!bitmap.isRecycled()) {
                bitmap.recycle();
            }
            if (temporary.exists() && !destination.exists()) {
                temporary.delete();
            }
        }
    }

    private static File diskFile(String url) {
        File directory = diskCache;
        if (directory == null || url == null || url.length() == 0) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder(hash.length * 2);
            for (int i = 0; i < hash.length; i++) {
                name.append(String.format("%02x", hash[i] & 0xFF));
            }
            return new File(directory, name.toString());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeDisk(File destination, byte[] bytes) {
        if (destination == null || bytes == null || bytes.length == 0) {
            return;
        }
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return;
        }
        File temporary = new File(destination.getAbsolutePath() + ".part");
        FileOutputStream output = null;
        try {
            output = new FileOutputStream(temporary);
            output.write(bytes);
            output.close();
            output = null;
            if (destination.exists() && !destination.delete()) {
                return;
            }
            if (!temporary.renameTo(destination)) {
                temporary.delete();
            }
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "poster disk " + exception.getClass().getSimpleName());
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static Bitmap decodeFile(String path, int maxEdge) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = sample(bounds.outWidth, bounds.outHeight, maxEdge);
        return BitmapFactory.decodeFile(path, options);
    }

    private static String field(String extra, String name) {
        String token = name + "=";
        int start = extra.indexOf(token);
        if (start < 0) {
            return null;
        }
        start += token.length();
        int end = extra.indexOf('@', start);
        String value = end < 0 ? extra.substring(start) : extra.substring(start, end);
        return value.length() == 0 ? null : value;
    }

    private static void keepLarger(String picture, Bitmap bitmap) {
        Bitmap have = CACHE.get(picture);
        if (have != null && !have.isRecycled()
                && Math.max(have.getWidth(), have.getHeight())
                > Math.max(bitmap.getWidth(), bitmap.getHeight())) {
            return;
        }
        CACHE.put(picture, bitmap);
    }

    private static int sample(int width, int height, int maxEdge) {
        int longest = Math.max(width, height);
        int sample = 1;
        while (longest / (sample * 2) >= maxEdge && sample < 16) {
            sample *= 2;
        }
        return sample;
    }
}
