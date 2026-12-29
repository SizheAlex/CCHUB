package com.nextv.launcher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 背景视频下载。先写到 .part，完整下完才改名。 */
final class BackdropDownload {
    private BackdropDownload() {
    }

    interface Progress {
        /** 在下载线程里回调。返回 false 表示放弃下载。 */
        boolean onProgress(long done, long total);
    }

    /** 先写到 .part，完整下完才改名，半截文件不会被当成背景。阻塞调用。 */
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
            Notice.warn(Notice.ART, "backdrop download", exception);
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
}
