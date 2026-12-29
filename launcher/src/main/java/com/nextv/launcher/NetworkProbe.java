package com.nextv.launcher;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;

/** 系统设置里的网络检测和测速。普通应用能做的检查都走这里。 */
final class NetworkProbe {
    static final int QUALITY_LOW = 0;
    static final int QUALITY_MID = 1;
    static final int QUALITY_HIGH = 2;

    static final class Check {
        final boolean lanOk;
        final boolean wanOk;
        final boolean dnsOk;
        final boolean wifiOk;
        final String wifiLabel;

        Check(boolean lanOk, boolean wanOk, boolean dnsOk, boolean wifiOk, String wifiLabel) {
            this.lanOk = lanOk;
            this.wanOk = wanOk;
            this.dnsOk = dnsOk;
            this.wifiOk = wifiOk;
            this.wifiLabel = wifiLabel;
        }
    }

    static final class Speed {
        final boolean ok;
        final int lossPercent;
        final int currentKBps;
        final int averageKBps;
        final int quality;

        Speed(boolean ok, int lossPercent, int currentKBps, int averageKBps, int quality) {
            this.ok = ok;
            this.lossPercent = lossPercent;
            this.currentKBps = currentKBps;
            this.averageKBps = averageKBps;
            this.quality = quality;
        }
    }

    private static final String[] SPEED_URLS = {
            "https://mirrors.cloud.tencent.com/gradle/gradle-8.13-bin.zip",
            "https://speed.cloudflare.com/__down?bytes=1572864"
    };
    private static final String[] WAN_URLS = {
            "https://www.baidu.com",
            "https://connectivitycheck.gstatic.com/generate_204"
    };

    private NetworkProbe() {
    }

    static Check detect(Context context) {
        WifiBook.Link link = WifiBook.current(context);
        boolean lanOk = (link.connected || link.ethernet) && link.ipv4 != null && link.gateway != null;
        boolean dnsOk = resolve("www.baidu.com") || resolve("www.qq.com");
        boolean wanOk = reachAny(WAN_URLS);
        int rssi = rssi(context);
        boolean wifiOk = link.ethernet || (link.connected && rssi > -80);
        return new Check(lanOk, wanOk, dnsOk, wifiOk, wifiSignalLabel(rssi, link.ethernet, link.connected));
    }

    static Speed measure() {
        int probes = 4;
        int lost = 0;
        for (int i = 0; i < probes; i++) {
            if (!reachAny(WAN_URLS)) {
                lost++;
            }
        }
        long started = System.currentTimeMillis();
        long bytes = download(SPEED_URLS, 1572864);
        long elapsed = Math.max(1L, System.currentTimeMillis() - started);
        int kbps = bytes <= 0 ? 0 : (int) (bytes / elapsed);
        int quality = qualityOf(kbps);
        return new Speed(bytes > 0, lost * 100 / probes, kbps, kbps, quality);
    }

    static int qualityOf(int kbps) {
        if (kbps >= 512) {
            return QUALITY_HIGH;
        }
        if (kbps >= 256) {
            return QUALITY_MID;
        }
        return QUALITY_LOW;
    }

    static String wifiSignalLabel(int rssi, boolean ethernet, boolean wifiConnected) {
        if (ethernet) {
            return "有线网络";
        }
        if (!wifiConnected) {
            return "未连接";
        }
        if (rssi >= -55) {
            return "信号强";
        }
        if (rssi >= -66) {
            return "信号较好";
        }
        if (rssi >= -77) {
            return "信号一般";
        }
        return "信号弱";
    }

    static int rssi(Context context) {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifi == null ? null : wifi.getConnectionInfo();
            return info == null ? -127 : info.getRssi();
        } catch (Throwable error) {
            return -127;
        }
    }

    private static boolean resolve(String host) {
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            return addresses != null && addresses.length > 0;
        } catch (Throwable error) {
            return false;
        }
    }

    private static boolean reachAny(String[] urls) {
        for (int i = 0; i < urls.length; i++) {
            if (reach(urls[i])) {
                return true;
            }
        }
        return false;
    }

    private static boolean reach(String address) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(3500);
            connection.setReadTimeout(3500);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            int code = connection.getResponseCode();
            return code >= 200 && code < 400;
        } catch (Throwable error) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static long download(String[] urls, int limit) {
        for (int i = 0; i < urls.length; i++) {
            long bytes = download(urls[i], limit);
            if (bytes > 32 * 1024) {
                return bytes;
            }
        }
        return 0L;
    }

    private static long download(String address, int limit) {
        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Range", "bytes=0-" + (limit - 1));
            connection.connect();
            int code = connection.getResponseCode();
            if (code < 200 || code >= 400) {
                return 0L;
            }
            input = connection.getInputStream();
            byte[] buffer = new byte[16 * 1024];
            long total = 0L;
            int read;
            while (total < limit && (read = input.read(buffer)) > 0) {
                total += read;
            }
            return total;
        } catch (Throwable error) {
            return 0L;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
