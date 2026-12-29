package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Pixabay 视频接口。网页本身挡在 Cloudflare 后面取不到，只能走官方 API；
 * 返回的数据和网页同一个库，带封面和各档清晰度的 mp4 直链。
 */
final class PixabayVideos {
    static final int PER_PAGE = 24;
    private static final int WANT_WIDTH = 1920;
    private static final String[] SIZES = {"large", "medium", "small", "tiny"};

    private PixabayVideos() {
    }

    static final class Video {
        final int id;
        final String title;
        final String cover;
        final String url;
        final long size;
        final int duration;

        Video(int id, String title, String cover, String url, long size, int duration) {
            this.id = id;
            this.title = title;
            this.cover = cover;
            this.url = url;
            this.size = size;
            this.duration = duration;
        }
    }

    static final class Page {
        final List<Video> videos;
        final boolean more;
        final String error;

        Page(List<Video> videos, boolean more, String error) {
            this.videos = videos;
            this.more = more;
            this.error = error;
        }
    }

    interface Progress {
        /** 在下载线程里回调。返回 false 表示放弃下载。 */
        boolean onProgress(long done, long total);
    }

    /** 第 page 页（从 1 开始）。阻塞调用，放在后台线程。 */
    static Page fetch(int page) {
        HttpURLConnection connection = null;
        try {
            String url = "https://pixabay.com/api/videos/?key=" + ApiConfig.PIXABAY_KEY
                    + "&q=" + URLEncoder.encode(ApiConfig.PIXABAY_QUERY, "UTF-8")
                    + "&lang=zh&video_type=film&safesearch=true&per_page=" + PER_PAGE + "&page=" + page;
            connection = open(url);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Notice.info(Notice.ART, "pixabay " + code);
                return new Page(new ArrayList<Video>(), false, "HTTP " + code);
            }
            JSONObject body = new JSONObject(read(connection.getInputStream()));
            JSONArray hits = body.optJSONArray("hits");
            List<Video> videos = new ArrayList<Video>();
            int count = hits == null ? 0 : hits.length();
            for (int i = 0; i < count; i++) {
                Video video = video(hits.optJSONObject(i));
                if (video != null) {
                    videos.add(video);
                }
            }
            boolean more = count == PER_PAGE && page * PER_PAGE < body.optInt("totalHits", 0);
            return new Page(videos, more, null);
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "pixabay list", exception);
            return new Page(new ArrayList<Video>(), false, exception.getClass().getSimpleName());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** 挑一档最接近 1080P 的横屏视频；竖屏的跳过。 */
    private static Video video(JSONObject hit) {
        if (hit == null) {
            return null;
        }
        JSONObject files = hit.optJSONObject("videos");
        if (files == null) {
            return null;
        }
        JSONObject best = null;
        JSONObject largest = null;
        for (String size : SIZES) {
            JSONObject file = files.optJSONObject(size);
            if (file == null || file.optString("url", "").length() == 0) {
                continue;
            }
            int width = file.optInt("width", 0);
            if (width <= file.optInt("height", 0)) {
                return null;
            }
            if (largest == null) {
                largest = file;
            }
            if (width >= WANT_WIDTH) {
                best = file;
            }
        }
        JSONObject chosen = best != null ? best : largest;
        if (chosen == null) {
            return null;
        }
        String cover = thumbnail(files, "small", "medium", "tiny");
        return new Video(hit.optInt("id", 0), title(hit), cover, chosen.optString("url"),
                chosen.optLong("size", 0L), hit.optInt("duration", 0));
    }

    private static String thumbnail(JSONObject files, String... order) {
        for (String size : order) {
            JSONObject file = files.optJSONObject(size);
            if (file != null && file.optString("thumbnail", "").length() > 0) {
                return file.optString("thumbnail");
            }
        }
        return "";
    }

    private static String title(JSONObject hit) {
        String heading = hit.optString("heading", "").trim();
        if (heading.endsWith(" Video")) {
            heading = heading.substring(0, heading.length() - 6).trim();
        }
        if (heading.length() > 0) {
            return heading;
        }
        String tags = hit.optString("tags", "");
        int comma = tags.indexOf(',');
        return (comma < 0 ? tags : tags.substring(0, comma)).trim();
    }

    /** 先写到 .part，完整下完才改名，半截文件不会被当成背景。阻塞调用。 */
    static boolean download(Video video, File destination, Progress progress) {
        return download(video.url, video.size, destination, progress);
    }

    static boolean download(String url, long size, File destination, Progress progress) {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        File temporary = new File(destination.getAbsolutePath() + ".part");
        HttpURLConnection connection = null;
        FileOutputStream output = null;
        boolean ok = false;
        try {
            connection = open(url);
            connection.setReadTimeout(30000);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Notice.info(Notice.ART, "backdrop video " + code);
                return false;
            }
            long total = connection.getContentLength();
            if (total <= 0) {
                total = size;
            }
            InputStream input = connection.getInputStream();
            output = new FileOutputStream(temporary);
            byte[] chunk = new byte[64 * 1024];
            long done = 0;
            int read;
            while ((read = input.read(chunk)) != -1) {
                output.write(chunk, 0, read);
                done += read;
                if (progress != null && !progress.onProgress(done, total)) {
                    input.close();
                    return false;
                }
            }
            input.close();
            output.close();
            output = null;
            if (destination.exists() && !destination.delete()) {
                return false;
            }
            ok = temporary.renameTo(destination);
            return ok;
        } catch (Exception exception) {
            Notice.warn(Notice.ART, "pixabay download", exception);
            return false;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
            if (!ok) {
                temporary.delete();
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/91.0.4472.120 Mobile Safari/537.36");
        return connection;
    }

    private static String read(InputStream input) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = input.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        input.close();
        return buffer.toString("UTF-8");
    }
}
