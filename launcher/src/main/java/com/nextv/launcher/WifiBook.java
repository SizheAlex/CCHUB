package com.nextv.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** 系统设置里的 Wi-Fi 状态、扫描和连接。读不到的字段留空。 */
final class WifiBook {
    static final int PERMISSION_SCAN = 71;

    static final class NetworkItem {
        final String ssid;
        final boolean connected;
        final boolean secured;
        final boolean saved;
        final int level;
        final int networkId;
        final boolean band5;

        NetworkItem(String ssid, boolean connected, boolean secured, boolean saved, int level, int networkId) {
            this(ssid, connected, secured, saved, level, networkId, false);
        }

        NetworkItem(String ssid, boolean connected, boolean secured, boolean saved, int level,
                int networkId, boolean band5) {
            this.ssid = ssid;
            this.connected = connected;
            this.secured = secured;
            this.saved = saved;
            this.level = level;
            this.networkId = networkId;
            this.band5 = band5;
        }
    }

    static final class Link {
        final String ssid;
        final boolean connected;
        final boolean ethernet;
        final String ipv4;
        final String mask;
        final String gateway;
        final String dns;

        Link(String ssid, boolean connected, boolean ethernet, String ipv4, String mask,
                String gateway, String dns) {
            this.ssid = ssid;
            this.connected = connected;
            this.ethernet = ethernet;
            this.ipv4 = ipv4;
            this.mask = mask;
            this.gateway = gateway;
            this.dns = dns;
        }
    }

    private WifiBook() {
    }

    static Link current(Context context) {
        DeviceStatus.Row row = DeviceStatus.network(context);
        boolean ethernet = row != null && Text.of(context, R.string.device_ethernet).equals(row.title);
        boolean connected = row != null && row.status != null
                && row.status.startsWith(Text.of(context, R.string.device_connected));
        String ssid = null;
        if (row != null && !ethernet && connected) {
            ssid = row.title;
        }
        if (ssid == null && !ethernet) {
            ssid = wifiSsid(context);
            if (ssid != null) {
                connected = true;
            }
        }
        String ipv4 = DeviceStatus.lanAddress(context);
        String mask = null;
        String gateway = null;
        String dns = null;
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network network = cm == null || Build.VERSION.SDK_INT < 23 ? null : cm.getActiveNetwork();
            LinkProperties links = network == null ? null : cm.getLinkProperties(network);
            if (links != null) {
                mask = maskOf(links);
                gateway = gatewayOf(links);
                dns = dnsOf(links);
            }
        } catch (Throwable ignored) {
        }
        if (mask == null || gateway == null || dns == null) {
            DhcpInfo dhcp = dhcp(context);
            if (dhcp != null) {
                if (ipv4 == null) {
                    ipv4 = DeviceStatus.dottedIpv4(dhcp.ipAddress);
                }
                if (mask == null) {
                    mask = DeviceStatus.dottedIpv4(dhcp.netmask);
                }
                if (gateway == null) {
                    gateway = DeviceStatus.dottedIpv4(dhcp.gateway);
                }
                if (dns == null) {
                    dns = DeviceStatus.dottedIpv4(dhcp.dns1);
                }
            }
        }
        return new Link(ssid, connected && !ethernet, ethernet, ipv4, mask, gateway, dns);
    }

    static boolean hasScanPermission(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 23) {
            return true;
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    static void requestScanPermission(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 23 || hasScanPermission(activity)) {
            return;
        }
        activity.requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, PERMISSION_SCAN);
    }

    static boolean wifiEnabled(Context context) {
        WifiManager wifi = manager(context);
        try {
            return wifi != null && wifi.isWifiEnabled();
        } catch (Throwable error) {
            return false;
        }
    }

    static boolean setWifiEnabled(Context context, boolean enabled) {
        WifiManager wifi = manager(context);
        try {
            return wifi != null && wifi.setWifiEnabled(enabled);
        } catch (Throwable error) {
            return false;
        }
    }

    static void startScan(Context context) {
        if (!hasScanPermission(context)) {
            return;
        }
        WifiManager wifi = manager(context);
        try {
            if (wifi != null) {
                if (!wifi.isWifiEnabled()) {
                    wifi.setWifiEnabled(true);
                }
                wifi.startScan();
            }
        } catch (Throwable ignored) {
        }
    }

    static NetworkItem[] scan(Context context) {
        if (!hasScanPermission(context)) {
            return new NetworkItem[0];
        }
        LinkedHashMap<String, NetworkItem> found = new LinkedHashMap<String, NetworkItem>();
        Link current = current(context);
        WifiManager wifi = manager(context);
        if (current.connected && current.ssid != null) {
            found.put(current.ssid, new NetworkItem(current.ssid, true, true, true, 4, networkIdOf(wifi, current.ssid)));
        }
        try {
            List<WifiConfiguration> saved = configured(wifi);
            if (saved != null) {
                for (int i = 0; i < saved.size(); i++) {
                    WifiConfiguration config = saved.get(i);
                    String ssid = DeviceStatus.cleanSsid(config == null ? null : config.SSID);
                    if (ssid == null || found.containsKey(ssid)) {
                        continue;
                    }
                    boolean connected = current.connected && ssid.equals(current.ssid);
                    found.put(ssid, new NetworkItem(ssid, connected, true, true, connected ? 4 : 1, config.networkId));
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            if (wifi != null) {
                List<ScanResult> results = wifi.getScanResults();
                if (results != null) {
                    for (int i = 0; i < results.size(); i++) {
                        ScanResult result = results.get(i);
                        String ssid = DeviceStatus.cleanSsid(result == null ? null : result.SSID);
                        if (ssid == null) {
                            continue;
                        }
                        boolean connected = current.connected && ssid.equals(current.ssid);
                        boolean secured = secured(result.capabilities);
                        int level = signalLevel(result.level);
                        int networkId = networkIdOf(wifi, ssid);
                        boolean saved = networkId >= 0;
                        boolean band5 = result.frequency >= 4900;
                        NetworkItem previous = found.get(ssid);
                        if (previous == null || connected || level > previous.level) {
                            found.put(ssid, new NetworkItem(ssid, connected, secured, saved || previous != null && previous.saved,
                                    level, networkId >= 0 ? networkId : previous == null ? -1 : previous.networkId,
                                    band5 || previous != null && previous.band5));
                        }
                    }
                }
            }
        } catch (SecurityException denied) {
            // 扫描期间权限可能被撤回。
            return new NetworkItem[0];
        } catch (RuntimeException ignored) {
        }
        ArrayList<NetworkItem> items = new ArrayList<NetworkItem>(found.values());
        Collections.sort(items, new Comparator<NetworkItem>() {
            @Override
            public int compare(NetworkItem left, NetworkItem right) {
                if (left.connected != right.connected) {
                    return left.connected ? -1 : 1;
                }
                if (left.saved != right.saved) {
                    return left.saved ? -1 : 1;
                }
                return right.level - left.level;
            }
        });
        return items.toArray(new NetworkItem[items.size()]);
    }

    static boolean connectSaved(Context context, String ssid) {
        WifiManager wifi = manager(context);
        int id = networkIdOf(wifi, ssid);
        return id >= 0 && enable(wifi, id);
    }

    static boolean connect(Context context, String ssid, String password, boolean secured) {
        WifiManager wifi = manager(context);
        if (wifi == null || ssid == null || ssid.length() == 0) {
            return false;
        }
        try {
            if (!wifi.isWifiEnabled()) {
                wifi.setWifiEnabled(true);
            }
            int existing = networkIdOf(wifi, ssid);
            if (existing >= 0 && (password == null || password.length() == 0)) {
                return enable(wifi, existing);
            }
            if (secured && (password == null || password.length() < 8)) {
                return false;
            }
            WifiConfiguration config = new WifiConfiguration();
            config.SSID = quote(ssid);
            if (!secured) {
                config.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else {
                config.preSharedKey = quote(password);
                config.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
            }
            int id;
            if (existing >= 0) {
                config.networkId = existing;
                id = wifi.updateNetwork(config);
                if (id < 0) {
                    id = existing;
                }
            } else {
                id = wifi.addNetwork(config);
            }
            if (id < 0) {
                return false;
            }
            try {
                wifi.saveConfiguration();
            } catch (Throwable ignored) {
            }
            return enable(wifi, id);
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "wifi connect", error);
            return false;
        }
    }

    static boolean reconnect(Context context) {
        WifiManager wifi = manager(context);
        if (wifi == null) {
            return false;
        }
        try {
            if (!wifi.isWifiEnabled()) {
                wifi.setWifiEnabled(true);
            }
            Link link = current(context);
            if (link.ssid != null) {
                int id = networkIdOf(wifi, link.ssid);
                if (id >= 0) {
                    return enable(wifi, id);
                }
            }
            wifi.disconnect();
            return wifi.reconnect();
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "wifi reconnect", error);
            return false;
        }
    }

    static boolean forget(Context context, String ssid) {
        WifiManager wifi = manager(context);
        int id = networkIdOf(wifi, ssid);
        if (wifi == null || id < 0) {
            return false;
        }
        try {
            boolean removed = wifi.removeNetwork(id);
            try {
                wifi.saveConfiguration();
            } catch (Throwable ignored) {
            }
            wifi.reconnect();
            return removed;
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "wifi forget", error);
            return false;
        }
    }

    static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value;
        }
        return "\"" + value + "\"";
    }

    static boolean secured(String capabilities) {
        if (capabilities == null) {
            return false;
        }
        String caps = capabilities.toUpperCase();
        return caps.contains("WEP") || caps.contains("WPA") || caps.contains("PSK") || caps.contains("EAP");
    }

    static String maskFromPrefix(int prefix) {
        if (prefix <= 0 || prefix > 32) {
            return null;
        }
        int mask = prefix == 32 ? 0xffffffff : 0xffffffff << (32 - prefix);
        return ((mask >>> 24) & 0xff) + "."
                + ((mask >>> 16) & 0xff) + "."
                + ((mask >>> 8) & 0xff) + "."
                + (mask & 0xff);
    }

    static boolean ethernetConnected(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 23) {
                Network network = cm.getActiveNetwork();
                NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
                return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            }
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected() && info.getType() == ConnectivityManager.TYPE_ETHERNET;
        } catch (Throwable error) {
            return false;
        }
    }

    private static boolean enable(WifiManager wifi, int networkId) {
        if (wifi == null || networkId < 0) {
            return false;
        }
        try {
            wifi.disconnect();
            boolean enabled = wifi.enableNetwork(networkId, true);
            wifi.reconnect();
            return enabled;
        } catch (Throwable error) {
            Notice.warn(Notice.SHELL, "wifi enable", error);
            return false;
        }
    }

    private static int networkIdOf(WifiManager wifi, String ssid) {
        if (wifi == null || ssid == null) {
            return -1;
        }
        try {
            List<WifiConfiguration> networks = configured(wifi);
            if (networks == null) {
                return -1;
            }
            for (int i = 0; i < networks.size(); i++) {
                WifiConfiguration config = networks.get(i);
                if (config != null && ssid.equals(DeviceStatus.cleanSsid(config.SSID))) {
                    return config.networkId;
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static List<WifiConfiguration> configured(WifiManager wifi) {
        if (wifi == null) {
            return null;
        }
        try {
            return wifi.getConfiguredNetworks();
        } catch (SecurityException denied) {
            return null;
        }
    }

    private static int signalLevel(int rssi) {
        if (rssi >= -55) {
            return 4;
        }
        if (rssi >= -66) {
            return 3;
        }
        if (rssi >= -77) {
            return 2;
        }
        return 1;
    }

    private static String maskOf(LinkProperties links) {
        List<LinkAddress> addresses = links.getLinkAddresses();
        for (int i = 0; i < addresses.size(); i++) {
            LinkAddress address = addresses.get(i);
            if (address.getAddress() instanceof Inet4Address) {
                return maskFromPrefix(address.getPrefixLength());
            }
        }
        return null;
    }

    private static String gatewayOf(LinkProperties links) {
        List<RouteInfo> routes = links.getRoutes();
        for (int i = 0; i < routes.size(); i++) {
            RouteInfo route = routes.get(i);
            InetAddress gateway = route.getGateway();
            if (route.isDefaultRoute() && gateway instanceof Inet4Address && !gateway.isAnyLocalAddress()) {
                return gateway.getHostAddress();
            }
        }
        return null;
    }

    private static String dnsOf(LinkProperties links) {
        List<InetAddress> servers = links.getDnsServers();
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i) instanceof Inet4Address) {
                return servers.get(i).getHostAddress();
            }
        }
        return null;
    }

    private static DhcpInfo dhcp(Context context) {
        try {
            WifiManager wifi = manager(context);
            return wifi == null ? null : wifi.getDhcpInfo();
        } catch (Throwable error) {
            return null;
        }
    }

    static String wifiSsid(Context context) {
        if (!hasScanPermission(context)) {
            return null;
        }
        try {
            WifiManager wifi = manager(context);
            WifiInfo detail = wifi == null ? null : wifi.getConnectionInfo();
            String direct = detail == null ? null : DeviceStatus.cleanSsid(detail.getSSID());
            if (direct != null) {
                return direct;
            }
            if (detail != null && detail.getNetworkId() >= 0) {
                List<WifiConfiguration> networks = configured(wifi);
                if (networks != null) {
                    for (int i = 0; i < networks.size(); i++) {
                        WifiConfiguration config = networks.get(i);
                        if (config != null && config.networkId == detail.getNetworkId()) {
                            return DeviceStatus.cleanSsid(config.SSID);
                        }
                    }
                }
            }
            return null;
        } catch (Throwable error) {
            return null;
        }
    }

    private static WifiManager manager(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        } catch (Throwable error) {
            return null;
        }
    }
}
