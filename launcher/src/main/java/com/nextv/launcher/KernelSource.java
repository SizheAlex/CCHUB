package com.nextv.launcher;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NexDock 启动时按右上角的内核地址自己拉取配置和内核文件。
 * 这一步在本进程里完成，不启动 NexTV Player。
 */
final class KernelSource {
    private static final int CONFIG_LIMIT = 1024 * 1024;
    private static final int JAR_LIMIT = 8 * 1024 * 1024;
    private static final String AGENT =
            "Mozilla/5.0 (Linux; Android 9) AppleWebKit/537.36 Chrome/91.0.4472.120 Mobile Safari/537.36";
    private static final Pattern IMAGE_JAR = Pattern.compile("[A-Za-z0-9]{8}\\*\\*");

    static final class Loaded {
        final boolean ok;
        final String error;
        final int sites;

        Loaded(boolean ok, String error, int sites) {
            this.ok = ok;
            this.error = error == null ? "" : error;
            this.sites = sites;
        }
    }

    private KernelSource() {
    }

    static Loaded fetch(Context context, String address) {
        return fetch(context, address, 0);
    }

    private static Loaded fetch(Context context, String address, int depth) {
        String page = requestUrl(address);
        if (page.length() == 0) {
            return failed("内核地址没有取到");
        }
        byte[] body = download(page, CONFIG_LIMIT);
        if (body == null || body.length == 0) {
            return failed("内核地址没有取到");
        }
        String json = text(body);
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return failed("这个地址里没有内核");
        }
        json = json.substring(start, end + 1);
        try {
            JSONObject root = new JSONObject(json);
            if (!root.has("sites") && root.has("urls") && depth < 1) {
                String next = firstUrl(root.optJSONArray("urls"));
                if (next.length() > 0 && !page.equals(requestUrl(next))) {
                    return fetch(context, next, depth + 1);
                }
            }
            JSONArray sites = root.optJSONArray("sites");
            int count = sites == null ? 0 : sites.length();
            String spider = root.optString("spider", "");
            String jarUrl = spiderAddress(spider, page);
            if (count == 0 && jarUrl.length() == 0) {
                return failed("这个地址里没有内核");
            }
            File dir = new File(context.getFilesDir(), "kernel");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                return failed("内核没有写入这台硬件");
            }
            if (!write(new File(dir, "config.json"), json.getBytes("UTF-8"))) {
                return failed("内核没有写入这台硬件");
            }
            if (jarUrl.length() > 0 && !storeJar(dir, jarUrl, spiderDigest(spider))) {
                return failed("内核文件没有取到");
            }
            return new Loaded(true, "", count);
        } catch (Exception error) {
            Notice.warn(Notice.KERNEL, "kernel config " + error.getClass().getSimpleName());
            return failed("这个地址里没有内核");
        }
    }

    static String requestUrl(String address) {
        String raw = address == null ? "" : address.trim();
        int key = raw.indexOf(";pk;");
        if (key >= 0) {
            raw = raw.substring(0, key).trim();
        }
        if (raw.length() == 0 || raw.startsWith("clan://")) {
            return "";
        }
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) {
            raw = "http://" + raw;
        }
        return raw;
    }

    static String spiderAddress(String field, String page) {
        if (field == null) {
            return "";
        }
        String url = field.trim();
        int mark = url.indexOf(";md5;");
        if (mark >= 0) {
            url = url.substring(0, mark).trim();
        }
        if (url.startsWith("img+")) {
            url = url.substring(4).trim();
        }
        if (url.length() == 0 || url.startsWith("csp_")) {
            return "";
        }
        if (url.startsWith("./") && page != null) {
            int slash = page.lastIndexOf('/');
            if (slash < 0) {
                return "";
            }
            return page.substring(0, slash + 1) + url.substring(2);
        }
        if (url.startsWith("//")) {
            return "http:" + url;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return "";
        }
        return url;
    }

    static String spiderDigest(String field) {
        if (field == null) {
            return "";
        }
        int mark = field.indexOf(";md5;");
        if (mark < 0) {
            return "";
        }
        String digest = field.substring(mark + ";md5;".length()).trim();
        int end = digest.indexOf(';');
        if (end >= 0) {
            digest = digest.substring(0, end).trim();
        }
        return digest;
    }

    private static String firstUrl(JSONArray urls) {
        if (urls == null || urls.length() == 0) {
            return "";
        }
        JSONObject item = urls.optJSONObject(0);
        if (item == null) {
            return urls.optString(0, "").trim();
        }
        String url = item.optString("url", "").trim();
        if (url.length() == 0) {
            url = item.optString("api", "").trim();
        }
        return url;
    }

    private static boolean storeJar(File dir, String jarUrl, String digest) {
        File jar = new File(dir, "spider.jar");
        if (digest.length() > 0 && jar.isFile() && digest.equalsIgnoreCase(md5(read(jar)))) {
            return true;
        }
        byte[] packed = download(jarUrl, JAR_LIMIT);
        if (packed == null || packed.length == 0) {
            return false;
        }
        byte[] payload = jarBytes(packed);
        if (payload == null) {
            return false;
        }
        if (digest.length() > 0 && !digest.equalsIgnoreCase(md5(payload))) {
            Notice.warn(Notice.KERNEL, "kernel md5 mismatch");
            return false;
        }
        return write(jar, payload);
    }

    private static byte[] jarBytes(byte[] packed) {
        if (packed.length >= 2 && packed[0] == 'P' && packed[1] == 'K') {
            return packed;
        }
        String text = text(packed);
        Matcher matcher = IMAGE_JAR.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        int from = text.indexOf(matcher.group()) + 10;
        if (from < 10 || from >= text.length()) {
            return null;
        }
        try {
            byte[] decoded = Base64.decode(text.substring(from), Base64.DEFAULT);
            if (decoded.length >= 2 && decoded[0] == 'P' && decoded[1] == 'K') {
                return decoded;
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private static byte[] download(String address, int limit) {
        String current = address;
        for (int hop = 0; hop < 4 && current.length() > 0; hop++) {
            HttpURLConnection connection = null;
            InputStream input = null;
            try {
                connection = (HttpURLConnection) new URL(current).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(20000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent", AGENT);
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String next = connection.getHeaderField("Location");
                    current = next == null ? "" : new URL(new URL(current), next).toString();
                    continue;
                }
                if (code != 200) {
                    Notice.warn(Notice.KERNEL, "kernel http " + code + " " + current);
                    return null;
                }
                input = connection.getInputStream();
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (total + read > limit) {
                        return null;
                    }
                    output.write(buffer, 0, read);
                    total += read;
                }
                return output.toByteArray();
            } catch (Exception error) {
                Notice.warn(Notice.KERNEL, "kernel fetch " + error.getClass().getSimpleName());
                return null;
            } finally {
                if (input != null) {
                    try {
                        input.close();
                    } catch (Exception ignored) {
                    }
                }
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        return null;
    }

    private static byte[] read(File file) {
        FileInputStream input = null;
        try {
            input = new FileInputStream(file);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (Exception error) {
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static boolean write(File file, byte[] data) {
        File temporary = new File(file.getPath() + ".part");
        FileOutputStream output = null;
        try {
            output = new FileOutputStream(temporary);
            output.write(data);
            output.close();
            output = null;
            if (file.exists() && !file.delete()) {
                return false;
            }
            return temporary.renameTo(file);
        } catch (Exception error) {
            Notice.warn(Notice.KERNEL, "kernel write " + error.getClass().getSimpleName());
            return false;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static String md5(byte[] data) {
        if (data == null) {
            return "";
        }
        try {
            byte[] raw = MessageDigest.getInstance("MD5").digest(data);
            StringBuilder out = new StringBuilder(raw.length * 2);
            for (int i = 0; i < raw.length; i++) {
                int value = raw[i] & 0xff;
                if (value < 16) {
                    out.append('0');
                }
                out.append(Integer.toHexString(value));
            }
            return out.toString();
        } catch (Exception error) {
            return "";
        }
    }

    private static String text(byte[] data) {
        try {
            return new String(data, "UTF-8");
        } catch (Exception error) {
            return "";
        }
    }

    private static Loaded failed(String message) {
        Notice.warn(Notice.KERNEL, message);
        return new Loaded(false, message, 0);
    }
}
