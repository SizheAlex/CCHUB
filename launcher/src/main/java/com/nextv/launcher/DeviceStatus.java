package com.nextv.launcher;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.List;
import java.util.Locale;

/**
 * 快捷面板里展示的真实设备状态。全部尽力而为：读不到就返回 null，面板那一行就不显示。
 * Wi-Fi 已连接时标题用网络名，状态是“已连接”加几格再接局域网 IPv4。
 * 名字优先取 NetworkInfo 附带的 SSID：Android 9 上 WifiInfo 没定位权限会变成 unknown。
 */
final class DeviceStatus {
    static final class Row {
        final String title;
        final String status;

        Row(String title, String status) {
            this.title = title;
            this.status = status;
        }
    }

    private DeviceStatus() {
    }

    /** 占位符，不占宽度。快捷面板把它画成 16px 间距。 */
    static final String CONNECTED_GAP = "\u200b";

    /** 当前网络：Wi-Fi 显示名称和局域网地址；有线则显示“有线网络”；读失败返回 null。 */
    static Row network(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo info = cm == null ? null : cm.getActiveNetworkInfo();
            if (info == null || !info.isConnected()) {
                return new Row(Text.of(context, R.string.device_network), Text.of(context, R.string.device_disconnected));
            }
            if (info.getType() == ConnectivityManager.TYPE_ETHERNET) {
                return new Row(Text.of(context, R.string.device_ethernet), Text.of(context, R.string.device_connected));
            }
            if (info.getType() == ConnectivityManager.TYPE_WIFI) {
                String ssid = cleanSsid(info.getExtraInfo());
                if (ssid == null) {
                    ssid = wifiSsid(context);
                }
                String title = ssid == null ? "Wi-Fi" : ssid;
                return new Row(title, connectedStatus(Text.of(context, R.string.device_connected), lanIpv4(context)));
            }
            return new Row(Text.of(context, R.string.device_network), Text.of(context, R.string.device_connected));
        } catch (Throwable error) {
            return null;
        }
    }

    static String connectedStatus(String connected, String ip) {
        if (ip == null || ip.length() == 0) {
            return connected;
        }
        return connected + CONNECTED_GAP + ip;
    }

    /** 去掉引号；系统藏起来的 &lt;unknown ssid&gt; 当成没有名字。 */
    static String cleanSsid(String raw) {
        if (raw == null) {
            return null;
        }
        String ssid = raw.replace("\"", "").trim();
        if (ssid.length() == 0 || "<unknown ssid>".equalsIgnoreCase(ssid) || "unknown ssid".equalsIgnoreCase(ssid)) {
            return null;
        }
        return ssid;
    }

    /** WifiInfo 里的地址是小端整数。0 表示还没有地址。 */
    static String dottedIpv4(int littleEndian) {
        if (littleEndian == 0) {
            return null;
        }
        return (littleEndian & 0xff) + "."
                + ((littleEndian >> 8) & 0xff) + "."
                + ((littleEndian >> 16) & 0xff) + "."
                + ((littleEndian >>> 24) & 0xff);
    }

    private static String wifiSsid(Context context) {
        if (!WifiBook.hasScanPermission(context)) {
            return null;
        }
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo detail = wifi == null ? null : wifi.getConnectionInfo();
            String direct = detail == null ? null : cleanSsid(detail.getSSID());
            if (direct != null) {
                return direct;
            }
            String saved = ssidFromSavedNetworks(wifi, detail);
            if (saved != null) {
                return saved;
            }
            return ssidFromCapabilities(context);
        } catch (Throwable error) {
            return null;
        }
    }

    /** 部分电视只返回 networkId，授权后可从已保存的网络匹配名称。 */
    private static String ssidFromSavedNetworks(WifiManager wifi, WifiInfo detail) {
        if (wifi == null || detail == null || detail.getNetworkId() < 0) {
            return null;
        }
        try {
            List<WifiConfiguration> networks = wifi.getConfiguredNetworks();
            if (networks == null) {
                return null;
            }
            int id = detail.getNetworkId();
            for (int i = 0; i < networks.size(); i++) {
                WifiConfiguration config = networks.get(i);
                if (config != null && config.networkId == id) {
                    return cleanSsid(config.SSID);
                }
            }
        } catch (SecurityException denied) {
            return null;
        }
        return null;
    }

    /**
     * 部分电视系统把 SSID 写在 NetworkCapabilities 里（toString 形如 SSID: "名字"），
     * 授权后可作为 WifiInfo 缺少名称时的备用来源。
     */
    private static String ssidFromCapabilities(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network network = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = network == null || cm == null ? null : cm.getNetworkCapabilities(network);
            if (caps == null) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= 29 && caps.getTransportInfo() instanceof WifiInfo) {
                String fromTransport = cleanSsid(((WifiInfo) caps.getTransportInfo()).getSSID());
                if (fromTransport != null) {
                    return fromTransport;
                }
            }
            return ssidInDump(caps.toString());
        } catch (Throwable error) {
            return null;
        }
    }

    static String ssidInDump(String text) {
        if (text == null) {
            return null;
        }
        int at = text.indexOf("SSID:");
        if (at < 0) {
            return null;
        }
        String rest = text.substring(at + "SSID:".length()).trim();
        if (rest.startsWith("\"")) {
            int end = rest.indexOf('"', 1);
            return end > 1 ? cleanSsid(rest.substring(1, end)) : null;
        }
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == ',' || c == '}' || c == ' ') {
                end = i;
                break;
            }
        }
        return cleanSsid(rest.substring(0, end));
    }

    /** 当前局域网 IPv4。没有地址时返回 null。 */
    static String lanAddress(Context context) {
        return lanIpv4(context);
    }

    private static String lanIpv4(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= 23) {
                Network network = cm.getActiveNetwork();
                String fromLink = ipv4(network == null ? null : cm.getLinkProperties(network));
                if (fromLink != null) {
                    return fromLink;
                }
            }
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo detail = wifi == null ? null : wifi.getConnectionInfo();
            return detail == null ? null : dottedIpv4(detail.getIpAddress());
        } catch (Throwable error) {
            return null;
        }
    }

    private static String ipv4(LinkProperties links) {
        if (links == null) {
            return null;
        }
        List<LinkAddress> addresses = links.getLinkAddresses();
        for (int i = 0; i < addresses.size(); i++) {
            InetAddress ip = addresses.get(i).getAddress();
            if (ip instanceof Inet4Address && !ip.isLoopbackAddress() && !ip.isLinkLocalAddress()) {
                return ip.getHostAddress();
            }
        }
        return null;
    }

    /** 第一块可移除存储（U 盘/移动硬盘）的名字和剩余空间；没插返回 null。 */
    static Row removableStorage(Context context) {
        try {
            StorageManager manager = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            if (manager == null) {
                return null;
            }
            List<StorageVolume> volumes = manager.getStorageVolumes();
            for (int i = 0; i < volumes.size(); i++) {
                StorageVolume volume = volumes.get(i);
                if (!volume.isRemovable() || !"mounted".equals(volume.getState())) {
                    continue;
                }
                File directory = directoryOf(volume);
                String name = volume.getDescription(context);
                if (name == null || name.length() == 0) {
                    name = Text.of(context, R.string.device_storage);
                }
                if (directory == null) {
                    return new Row(name, Text.of(context, R.string.device_connected));
                }
                StatFs stat = new StatFs(directory.getPath());
                long free = stat.getAvailableBytes();
                return new Row(name, Text.of(context, R.string.device_free, size(free)));
            }
        } catch (Throwable error) {
            return null;
        }
        return null;
    }

    /** 这台设备的名字，给“投屏/本机”这一行用。 */
    static String deviceName(Context context) {
        try {
            String name = android.provider.Settings.Global.getString(context.getContentResolver(), "device_name");
            if (name != null && name.trim().length() > 0) {
                return name.trim();
            }
        } catch (Throwable ignored) {
        }
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        return model.length() == 0 ? Text.of(context, R.string.device_this_tv) : model;
    }

    private static File directoryOf(StorageVolume volume) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                return volume.getDirectory();
            } catch (Throwable ignored) {
            }
        }
        try {
            Method method = StorageVolume.class.getMethod("getPath");
            Object path = method.invoke(volume);
            return path instanceof String ? new File((String) path) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String size(long bytes) {
        double gb = bytes / (1024d * 1024d * 1024d);
        if (gb >= 1000) {
            return String.format(Locale.US, "%.1f T", gb / 1024d);
        }
        if (gb >= 10) {
            return String.format(Locale.US, "%.0f G", gb);
        }
        if (gb >= 1) {
            return String.format(Locale.US, "%.1f G", gb);
        }
        return String.format(Locale.US, "%.0f M", bytes / (1024d * 1024d));
    }
}
