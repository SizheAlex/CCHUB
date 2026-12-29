package com.nextv.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * 小米风格的系统设置。首页左分类右预览，右键或确认进入子页；返回按层退回。
 */
final class SettingsBoard {
    private static final int BG = 0xFF141719;
    private static final int ROW = 0xFF2A2E33;
    private static final int FOCUS = 0xFF0084FF;
    private static final int HINT = 0x99FFFFFF;
    private static final int HOME_LEFT = 160;
    private static final int HOME_WIDTH = 480;
    private static final int HOME_TOP = 184;
    private static final int PREVIEW_LEFT = 820;
    private static final int PREVIEW_WIDTH = 900;
    private static final int PAGE_LEFT = 180;
    private static final int PAGE_WIDTH = 900;
    private static final int PAGE_TOP = 200;
    private static final int ROW_H = 110;
    private static final int PITCH = 122;
    private static final int SELECTOR_MS = 130;
    private static final int SCROLL_MS = 220;
    private static final int WIFI_VIEW_TOP = 178;
    private static final int WIFI_VIEW_BOTTOM = 886;
    private static final int WIFI_PIN_Y = 676;
    private static final int FADE = 100;
    private static final int ICON = 42;
    private static final int KEY_W = 72;
    private static final int KEY_H = 64;
    private static final int KEY_GAP = 10;
    private static final String[] LETTER_ROWS = {
            "1234567890",
            "qwertyuiop",
            "asdfghjkl",
            "zxcvbnm"
    };
    private static final String[] SYMBOL_ROWS = {
            "1234567890",
            "!@#$%^&*()",
            "-_+=[]{}\\|",
            ";:'\",.<>/?"
    };
    private static final String[] ACTION_KEYS = {"shift", "symbol", "delete", "space", "done"};

    private final LauncherScreen screen;
    private final Fonts fonts;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout layer;
    private TextView title;
    private TextView hint;
    private View hintMark;
    private View selector;
    private View fadeTop;
    private View fadeBottom;
    private boolean open;
    private boolean selectorReady;
    private int wifiScroll;
    private ValueAnimator selectorAnim;
    private ValueAnimator scrollAnim;
    private NetworkProbe.Check detectResult;
    private NetworkProbe.Speed speedResult;
    private boolean probing;
    private int probeToken;
    private int page = SettingsCatalog.HOME;
    private int focus;
    private int homeFocus;
    private int networkFocus;
    private int wifiFocus;
    private int playFocus;
    private boolean moving;
    private String[] sourceKeys = new String[0];
    private WifiBook.NetworkItem[] networks = new WifiBook.NetworkItem[0];
    private WifiBook.Link link = new WifiBook.Link(null, false, false, null, null, null, null);
    private final java.util.ArrayList<Row> rows = new java.util.ArrayList<Row>();
    private final java.util.ArrayList<View> extras = new java.util.ArrayList<View>();
    private String pendingSsid;
    private boolean pendingSecured = true;
    private boolean addingNetwork;
    private String typed = "";
    private boolean shift;
    private boolean symbols;
    private int keyRow;
    private int keyCol;
    private String connectingSsid;
    private int pollLeft;
    private boolean receiverOn;
    private final BroadcastReceiver wifiWatch = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (open) {
                refreshData();
                paint();
            }
        }
    };
    private final Runnable pollConnect = new Runnable() {
        @Override
        public void run() {
            if (!open) {
                return;
            }
            refreshData();
            if (connectingSsid != null && link.connected && connectingSsid.equals(link.ssid)) {
                connectingSsid = null;
                Notice.brief(screen.getContext(), Text.of(screen.getContext(), R.string.device_connected)
                        + " " + link.ssid);
            } else if (pollLeft > 0) {
                pollLeft--;
                handler.postDelayed(this, 800L);
            } else if (connectingSsid != null) {
                connectingSsid = null;
                Notice.alert(screen.getContext(), Text.of(screen.getContext(), R.string.settings_wifi_connect_failed));
            }
            paint();
        }
    };

    SettingsBoard(LauncherScreen screen, Fonts fonts) {
        this.screen = screen;
        this.fonts = fonts;
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        ensure();
        page = SettingsCatalog.HOME;
        homeFocus = 0;
        focus = 0;
        moving = false;
        connectingSsid = null;
        selectorReady = false;
        wifiScroll = 0;
        detectResult = null;
        speedResult = null;
        probing = false;
        refreshData();
        open = true;
        watchWifi(true);
        layer.setVisibility(View.VISIBLE);
        layer.setAlpha(0f);
        layer.animate().alpha(1f).setDuration(MenuColumn.MENU_MS).setInterpolator(LauncherScreen.MOTION).start();
        layer.bringToFront();
        paint();
    }

    void close() {
        open = false;
        moving = false;
        connectingSsid = null;
        probing = false;
        probeToken++;
        cancelMotion();
        handler.removeCallbacks(pollConnect);
        watchWifi(false);
        if (layer != null) {
            layer.animate().cancel();
            layer.setVisibility(View.GONE);
        }
    }

    void refresh() {
        if (!open) {
            return;
        }
        refreshData();
        if (page == SettingsCatalog.WIFI) {
            WifiBook.startScan(screen.getContext());
        }
        paint();
    }

    /** @return false 表示该关掉设置页 */
    boolean onKey(int keyCode, int repeat) {
        if (!open) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_MENU) {
            if (moving) {
                moving = false;
                paint();
                return true;
            }
            if (repeat > 0) {
                return true;
            }
            return goBack();
        }
        if (typingPage()) {
            return onTypeKey(keyCode, repeat);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            step(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            step(1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (page == SettingsCatalog.GENERAL) {
                toggleHome(false);
                return true;
            }
            if (moving) {
                moving = false;
                paint();
                return true;
            }
            if (repeat > 0) {
                return page != SettingsCatalog.HOME;
            }
            return goBack();
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (page == SettingsCatalog.GENERAL) {
                toggleHome(true);
            } else if (repeat == 0) {
                confirm();
            }
            return true;
        }
        if (isConfirm(keyCode) && repeat == 0) {
            confirm();
            return true;
        }
        return true;
    }

    private boolean typingPage() {
        return page == SettingsCatalog.WIFI_PASSWORD || page == SettingsCatalog.WIFI_ADD;
    }

    private boolean onTypeKey(int keyCode, int repeat) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            moveKey(0, -1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            moveKey(0, 1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            moveKey(-1, 0);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            moveKey(1, 0);
            return true;
        }
        if (isConfirm(keyCode) && repeat == 0) {
            typeCurrent();
            return true;
        }
        return true;
    }

    private void confirm() {
        if (page == SettingsCatalog.HOME) {
            homeFocus = focus;
            page = SettingsCatalog.pageOf(focus);
            focus = 0;
            if (page == SettingsCatalog.NETWORK) {
                networkFocus = 0;
            }
            paint();
            return;
        }
        if (page == SettingsCatalog.NETWORK) {
            if (focus == SettingsCatalog.NET_WIFI) {
                enterWifi();
            } else if (focus == SettingsCatalog.NET_ETHERNET && link.ethernet) {
                page = SettingsCatalog.ETHERNET;
                focus = 0;
                paint();
            } else if (focus == SettingsCatalog.NET_DETECT) {
                page = SettingsCatalog.DETECT;
                focus = 0;
                startDetect();
            } else if (focus == SettingsCatalog.NET_SPEED) {
                page = SettingsCatalog.SPEED;
                focus = 0;
                startSpeed();
            }
            return;
        }
        if (page == SettingsCatalog.DETECT) {
            startDetect();
            return;
        }
        if (page == SettingsCatalog.SPEED) {
            startSpeed();
            return;
        }
        if (page == SettingsCatalog.WIFI) {
            openWifiItem();
            return;
        }
        if (page == SettingsCatalog.WIFI_DETAIL) {
            if (focus == 5) {
                beginConnect(link.ssid, WifiBook.reconnect(screen.getContext()));
            } else if (focus == 6) {
                if (WifiBook.forget(screen.getContext(), link.ssid)) {
                    page = SettingsCatalog.WIFI;
                    focus = wifiFocus;
                    refreshData();
                    settleWifiScroll(false);
                    paint();
                }
            }
            return;
        }
        if (page == SettingsCatalog.GENERAL) {
            toggleHome(!HomeMode.enabled(screen.getContext()));
            return;
        }
        if (page == SettingsCatalog.PLAY) {
            page = SettingsCatalog.SOURCE;
            playFocus = focus;
            focus = 0;
            moving = false;
            refreshData();
            paint();
            return;
        }
        if (page == SettingsCatalog.SOURCE) {
            moving = !moving;
            paint();
        }
    }

    private void enterWifi() {
        page = SettingsCatalog.WIFI;
        wifiScroll = 0;
        refreshData();
        focus = connectedWifiFocus();
        wifiFocus = focus;
        settleWifiScroll(false);
        Context context = screen.getContext();
        if (context instanceof Activity) {
            WifiBook.requestScanPermission((Activity) context);
        }
        if (!WifiBook.hasScanPermission(context)) {
            Notice.brief(context, Text.of(context, R.string.settings_wifi_need_location));
        }
        WifiBook.startScan(context);
        refreshData();
        paint();
    }

    private void openWifiItem() {
        if (focus == 0) {
            addingNetwork = true;
            pendingSsid = null;
            pendingSecured = true;
            typed = "";
            shift = false;
            symbols = false;
            keyRow = 0;
            keyCol = 0;
            page = SettingsCatalog.WIFI_ADD;
            paint();
            return;
        }
        int index = focus - 1;
        if (index < 0 || index >= networks.length) {
            WifiBook.startScan(screen.getContext());
            refreshData();
            paint();
            return;
        }
        WifiBook.NetworkItem item = networks[index];
        wifiFocus = focus;
        if (item.connected) {
            page = SettingsCatalog.WIFI_DETAIL;
            focus = 0;
            paint();
            return;
        }
        if (item.saved && WifiBook.connectSaved(screen.getContext(), item.ssid)) {
            beginConnect(item.ssid, true);
            return;
        }
        if (!item.secured) {
            beginConnect(item.ssid, WifiBook.connect(screen.getContext(), item.ssid, null, false));
            return;
        }
        pendingSsid = item.ssid;
        pendingSecured = true;
        addingNetwork = false;
        typed = "";
        shift = false;
        symbols = false;
        keyRow = 0;
        keyCol = 0;
        page = SettingsCatalog.WIFI_PASSWORD;
        paint();
    }

    private void beginConnect(String ssid, boolean started) {
        if (!started) {
            Notice.alert(screen.getContext(), Text.of(screen.getContext(), R.string.settings_wifi_connect_failed));
            paint();
            return;
        }
        connectingSsid = ssid;
        pollLeft = 15;
        Notice.brief(screen.getContext(), Text.of(screen.getContext(), R.string.settings_wifi_connecting)
                + " " + ssid);
        handler.removeCallbacks(pollConnect);
        handler.postDelayed(pollConnect, 800L);
        paint();
    }

    private void toggleHome(boolean enable) {
        Context context = screen.getContext();
        if (context instanceof Activity) {
            HomeMode.setEnabled((Activity) context, enable);
        }
        paint();
    }

    private void step(int direction) {
        if (page == SettingsCatalog.SOURCE && moving) {
            int next = focus + direction;
            if (next < 0 || next >= sourceKeys.length) {
                return;
            }
            sourceKeys = WatchSourceOrder.swap(sourceKeys, focus, next);
            WatchSourceOrder.save(screen.getContext(), sourceKeys);
            focus = next;
            paint();
            return;
        }
        int count = rowCount();
        int next = SettingsFocus.step(focus, direction, count, enabledRows());
        if (next == focus) {
            return;
        }
        focus = next;
        rememberFocus();
        if (page == SettingsCatalog.WIFI) {
            settleWifiScroll(true);
        }
        paint();
    }

    private void rememberFocus() {
        if (page == SettingsCatalog.HOME) {
            homeFocus = focus;
        } else if (page == SettingsCatalog.NETWORK) {
            networkFocus = focus;
        } else if (page == SettingsCatalog.WIFI) {
            wifiFocus = focus;
        } else if (page == SettingsCatalog.PLAY) {
            playFocus = focus;
        }
    }

    private int focusFor(int target) {
        if (target == SettingsCatalog.HOME) {
            return homeFocus;
        }
        if (target == SettingsCatalog.NETWORK) {
            return networkFocus;
        }
        if (target == SettingsCatalog.WIFI) {
            return wifiFocus;
        }
        if (target == SettingsCatalog.PLAY) {
            return playFocus;
        }
        return 0;
    }

    private int rowCount() {
        if (page == SettingsCatalog.HOME) {
            return SettingsCatalog.categoryCount();
        }
        if (page == SettingsCatalog.NETWORK) {
            return 4;
        }
        if (page == SettingsCatalog.WIFI) {
            return 1 + Math.max(1, networks.length);
        }
        if (page == SettingsCatalog.WIFI_DETAIL) {
            return 7;
        }
        if (page == SettingsCatalog.ETHERNET) {
            return 4;
        }
        if (page == SettingsCatalog.DETECT || page == SettingsCatalog.SPEED) {
            return 1;
        }
        if (page == SettingsCatalog.GENERAL) {
            return 1;
        }
        if (page == SettingsCatalog.PLAY) {
            return 1;
        }
        if (page == SettingsCatalog.SOURCE) {
            return sourceKeys.length;
        }
        return 0;
    }

    private void refreshData() {
        link = WifiBook.current(screen.getContext());
        networks = WifiBook.scan(screen.getContext());
        sourceKeys = WatchSourceOrder.settingsKeys(WatchSourceOrder.load(screen.getContext()));
        if (!typingPage()) {
            focus = SettingsFocus.clamp(focus, rowCount(), enabledRows());
        }
    }

    private void paint() {
        clearRows();
        title.setText(pageTitle());
        boolean home = page == SettingsCatalog.HOME;
        int left = home ? HOME_LEFT : PAGE_LEFT;
        int width = home ? HOME_WIDTH : PAGE_WIDTH;
        int top = home ? HOME_TOP : PAGE_TOP;
        if (typingPage()) {
            addTypePage();
        } else if (page == SettingsCatalog.WIFI_DETAIL) {
            addGroup(left, top - 48, wifiTitle());
            addDetailRows(left, top, width);
        } else if (page == SettingsCatalog.NETWORK) {
            addGroup(left, top - 48, Text.of(screen.getContext(), R.string.settings_wifi_group));
            addNetworkPage(left, top, width);
        } else if (page == SettingsCatalog.WIFI) {
            addWifiRows(left, top, width);
        } else if (page == SettingsCatalog.SOURCE) {
            addHintLine(left, 148, moving
                    ? R.string.source_priority_moving : R.string.source_priority_hint);
            addSourceRows(left, top, width);
        } else if (home) {
            addHomeRows();
            addHomePreview();
        } else if (page == SettingsCatalog.GENERAL) {
            addGroup(left, top - 48, Text.of(screen.getContext(), R.string.settings_personal));
            addGeneralRows(left, top, width);
        } else if (page == SettingsCatalog.PLAY) {
            addPlayRows(left, top, width);
        } else if (page == SettingsCatalog.ETHERNET) {
            addEthernetRows(left, top, width);
        } else if (page == SettingsCatalog.DETECT) {
            addDetectRows(left, top, width);
        } else if (page == SettingsCatalog.SPEED) {
            addSpeedRows(left, top, width);
        }
        paintHint();
        paintFades();
        placeSelector();
        if (selector != null) {
            selector.bringToFront();
        }
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).bringToFront();
        }
        if (fadeTop != null) {
            fadeTop.bringToFront();
        }
        if (fadeBottom != null) {
            fadeBottom.bringToFront();
        }
        title.bringToFront();
    }

    private String pageTitle() {
        if (page == SettingsCatalog.NETWORK) {
            return Text.of(screen.getContext(), R.string.settings_connect);
        }
        if (page == SettingsCatalog.WIFI || page == SettingsCatalog.WIFI_DETAIL
                || page == SettingsCatalog.WIFI_PASSWORD || page == SettingsCatalog.WIFI_ADD
                || page == SettingsCatalog.ETHERNET) {
            return page == SettingsCatalog.ETHERNET
                    ? Text.of(screen.getContext(), R.string.device_ethernet)
                    : Text.of(screen.getContext(), R.string.settings_wifi);
        }
        if (page == SettingsCatalog.DETECT) {
            return Text.of(screen.getContext(), R.string.settings_detect);
        }
        if (page == SettingsCatalog.SPEED) {
            return Text.of(screen.getContext(), R.string.settings_speed);
        }
        if (page == SettingsCatalog.GENERAL) {
            return Text.of(screen.getContext(), R.string.settings_general);
        }
        if (page == SettingsCatalog.PLAY) {
            return Text.of(screen.getContext(), R.string.settings_play);
        }
        if (page == SettingsCatalog.SOURCE) {
            return Text.of(screen.getContext(), R.string.source_priority_title);
        }
        return Text.of(screen.getContext(), R.string.settings_title);
    }

    private String wifiTitle() {
        if (link.ssid != null && link.ssid.length() > 0) {
            return link.ssid;
        }
        return Text.of(screen.getContext(), R.string.settings_wifi);
    }

    private void addHomeRows() {
        for (int i = 0; i < SettingsCatalog.categoryCount(); i++) {
            Row row = new Row(HOME_LEFT, HOME_TOP + i * PITCH, HOME_WIDTH);
            row.bindCategory(SettingsCatalog.iconOf(i),
                    Text.of(screen.getContext(), SettingsCatalog.titleOf(i)), i == focus);
            rows.add(row);
        }
    }

    private void addHomePreview() {
        int category = focus;
        if (category == SettingsCatalog.CAT_NETWORK) {
            addGroup(PREVIEW_LEFT, HOME_TOP - 48, Text.of(screen.getContext(), R.string.settings_wifi_group));
            Row wifi = new Row(PREVIEW_LEFT, HOME_TOP, PREVIEW_WIDTH);
            wifi.bindLink(Text.of(screen.getContext(), R.string.settings_wifi), wifiValue(), false, true);
            rows.add(wifi);
            Row ethernet = new Row(PREVIEW_LEFT, HOME_TOP + PITCH, PREVIEW_WIDTH);
            ethernet.bindLink(Text.of(screen.getContext(), R.string.device_ethernet),
                    Text.of(screen.getContext(), link.ethernet
                            ? R.string.device_connected : R.string.device_disconnected),
                    false, link.ethernet);
            ethernet.setEnabledLook(link.ethernet);
            rows.add(ethernet);
            addGroup(PREVIEW_LEFT, HOME_TOP + 2 * PITCH + 8, Text.of(screen.getContext(), R.string.settings_detect_group));
            Row detect = new Row(PREVIEW_LEFT, HOME_TOP + 2 * PITCH + 52, PREVIEW_WIDTH);
            detect.bindLink(Text.of(screen.getContext(), R.string.settings_detect), null, false, true);
            rows.add(detect);
            Row speed = new Row(PREVIEW_LEFT, HOME_TOP + 3 * PITCH + 52, PREVIEW_WIDTH);
            speed.bindLink(Text.of(screen.getContext(), R.string.settings_speed), null, false, true);
            rows.add(speed);
            return;
        }
        if (category == SettingsCatalog.CAT_GENERAL) {
            addGroup(PREVIEW_LEFT, HOME_TOP - 48, Text.of(screen.getContext(), R.string.settings_personal));
            Row home = new Row(PREVIEW_LEFT, HOME_TOP, PREVIEW_WIDTH);
            home.bindSwitch(Text.of(screen.getContext(), R.string.quick_home),
                    homeStatus(), HomeMode.enabled(screen.getContext()), false);
            rows.add(home);
            return;
        }
        addGroup(PREVIEW_LEFT, HOME_TOP - 48, Text.of(screen.getContext(), R.string.settings_play));
        Row source = new Row(PREVIEW_LEFT, HOME_TOP, PREVIEW_WIDTH);
        source.bindLink(Text.of(screen.getContext(), R.string.quick_source_priority), null, false, true);
        rows.add(source);
    }

    private void addNetworkPage(int left, int top, int width) {
        Row wifi = new Row(left, top, width);
        wifi.bindLink(Text.of(screen.getContext(), R.string.settings_wifi), wifiValue(),
                focus == SettingsCatalog.NET_WIFI, true);
        rows.add(wifi);
        Row ethernet = new Row(left, top + PITCH, width);
        ethernet.bindLink(Text.of(screen.getContext(), R.string.device_ethernet),
                Text.of(screen.getContext(), link.ethernet
                        ? R.string.device_connected : R.string.device_disconnected),
                focus == SettingsCatalog.NET_ETHERNET, link.ethernet);
        ethernet.setEnabledLook(link.ethernet);
        rows.add(ethernet);
        addGroup(left, top + 2 * PITCH + 8, Text.of(screen.getContext(), R.string.settings_detect_group));
        Row detect = new Row(left, top + 2 * PITCH + 52, width);
        detect.bindLink(Text.of(screen.getContext(), R.string.settings_detect), null,
                focus == SettingsCatalog.NET_DETECT, true);
        rows.add(detect);
        Row speed = new Row(left, top + 3 * PITCH + 52, width);
        speed.bindLink(Text.of(screen.getContext(), R.string.settings_speed), null,
                focus == SettingsCatalog.NET_SPEED, true);
        rows.add(speed);
    }

    private void addWifiRows(int left, int top, int width) {
        int addTop = top - wifiScroll;
        if (addTop + ROW_H > WIFI_VIEW_TOP - 20 && addTop < WIFI_VIEW_BOTTOM) {
            addGroup(left, addTop - 48, Text.of(screen.getContext(), R.string.settings_wifi));
            Row add = new Row(left, addTop, width);
            add.bindLink(Text.of(screen.getContext(), R.string.settings_wifi_add), null, focus == 0, true);
            add.setFade(fadeAmount(addTop));
            rows.add(add);
        }
        int listTop = top + PITCH + 56 - wifiScroll;
        if (listTop > WIFI_VIEW_TOP - 40 && listTop < WIFI_VIEW_BOTTOM) {
            addGroup(left, listTop - 44, Text.of(screen.getContext(), R.string.settings_wifi_list));
        }
        if (networks.length == 0) {
            Row empty = new Row(left, listTop, width);
            empty.bindLink(Text.of(screen.getContext(), R.string.settings_wifi_empty), null, focus == 1, false);
            rows.add(empty);
            return;
        }
        for (int i = 0; i < networks.length; i++) {
            int rowTop = listTop + i * PITCH;
            if (rowTop + ROW_H < WIFI_VIEW_TOP - 10 || rowTop > WIFI_VIEW_BOTTOM) {
                continue;
            }
            WifiBook.NetworkItem item = networks[i];
            Row row = new Row(left, rowTop, width);
            row.bindWifi(item, i + 1 == focus, connectingSsid != null && connectingSsid.equals(item.ssid));
            row.setFade(fadeAmount(rowTop));
            rows.add(row);
        }
    }

    private void addDetailRows(int left, int top, int width) {
        String[] labels = {
                Text.of(screen.getContext(), R.string.settings_wifi_status),
                Text.of(screen.getContext(), R.string.settings_ipv4),
                Text.of(screen.getContext(), R.string.settings_mask),
                Text.of(screen.getContext(), R.string.settings_gateway),
                Text.of(screen.getContext(), R.string.settings_dns)
        };
        String[] values = {
                Text.of(screen.getContext(), connectingSsid != null
                        ? R.string.settings_wifi_connecting
                        : link.connected ? R.string.device_connected : R.string.device_disconnected),
                emptyDash(link.ipv4),
                emptyDash(link.mask),
                emptyDash(link.gateway),
                emptyDash(link.dns)
        };
        for (int i = 0; i < labels.length; i++) {
            Row row = new Row(left, top + i * PITCH, width);
            row.bindValue(labels[i], values[i], i == focus, false);
            rows.add(row);
        }
        Row reconnect = new Row(left, top + 5 * PITCH, width);
        reconnect.bindLink(Text.of(screen.getContext(), R.string.settings_wifi_reconnect), null, focus == 5, true);
        rows.add(reconnect);
        Row forget = new Row(left, top + 6 * PITCH, width);
        forget.bindLink(Text.of(screen.getContext(), R.string.settings_wifi_forget), null, focus == 6, true);
        rows.add(forget);
    }

    private void addGeneralRows(int left, int top, int width) {
        Row home = new Row(left, top, width);
        home.bindSwitch(Text.of(screen.getContext(), R.string.quick_home),
                homeStatus(), HomeMode.enabled(screen.getContext()), focus == 0);
        rows.add(home);
    }

    private String homeStatus() {
        Context context = screen.getContext();
        if (HomeMode.enabled(context)) {
            return Text.of(context, R.string.home_on);
        }
        if (!HomeMode.authorized(context)) {
            return Text.of(context, R.string.settings_home_need_service);
        }
        return Text.of(context, R.string.home_off);
    }

    private void addPlayRows(int left, int top, int width) {
        Row source = new Row(left, top, width);
        source.bindLink(Text.of(screen.getContext(), R.string.quick_source_priority), null, focus == 0, true);
        rows.add(source);
    }

    private void addSourceRows(int left, int top, int width) {
        int visible = Math.min(sourceKeys.length, 6);
        int start = 0;
        if (focus >= visible) {
            start = focus - visible + 1;
        }
        for (int i = 0; i < visible && start + i < sourceKeys.length; i++) {
            int index = start + i;
            Row row = new Row(left, top + i * PITCH, width);
            row.bindSource(index, sourceKeys[index], index == focus, moving && index == focus);
            rows.add(row);
        }
    }

    private void addTypePage() {
        String heading = page == SettingsCatalog.WIFI_ADD
                ? Text.of(screen.getContext(), R.string.settings_wifi_ssid)
                : pendingSsid;
        addGroup(PAGE_LEFT, PAGE_TOP - 48, heading);
        Row field = new Row(PAGE_LEFT, PAGE_TOP, PAGE_WIDTH);
        String shown = typed.length() == 0
                ? Text.of(screen.getContext(), page == SettingsCatalog.WIFI_ADD
                ? R.string.settings_wifi_ssid : R.string.settings_wifi_password)
                : (page == SettingsCatalog.WIFI_PASSWORD ? dots(typed.length()) : typed);
        field.bindLink(shown, null, false, false);
        rows.add(field);
        String[] keys = symbols ? SYMBOL_ROWS : LETTER_ROWS;
        int top = PAGE_TOP + PITCH + 12;
        for (int r = 0; r < keys.length; r++) {
            String line = displayLine(keys[r]);
            for (int c = 0; c < line.length(); c++) {
                addKey(PAGE_LEFT + c * (KEY_W + KEY_GAP), top + r * (KEY_H + KEY_GAP),
                        KEY_W, String.valueOf(line.charAt(c)), keyRow == r && keyCol == c);
            }
        }
        int actionTop = top + keys.length * (KEY_H + KEY_GAP) + 8;
        int actionW = 150;
        for (int i = 0; i < ACTION_KEYS.length; i++) {
            addKey(PAGE_LEFT + i * (actionW + KEY_GAP), actionTop, actionW,
                    actionLabel(ACTION_KEYS[i]), keyRow == keys.length && keyCol == i);
        }
    }

    private void addKey(int left, int top, int width, String label, boolean focused) {
        TextView key = screen.label(label, 26, fonts.medium, Color.WHITE);
        key.setGravity(Gravity.CENTER);
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(12f);
        face.setColor(focused ? FOCUS : ROW);
        key.setBackground(face);
        key.setLayoutParams(LauncherScreen.params(left, top, width, KEY_H));
        layer.addView(key);
        extras.add(key);
    }

    private String displayLine(String line) {
        if (symbols || shift) {
            return line.toUpperCase();
        }
        return line;
    }

    private String actionLabel(String key) {
        if ("shift".equals(key)) {
            return shift ? "小写" : "大写";
        }
        if ("symbol".equals(key)) {
            return symbols ? "字母" : "符号";
        }
        if ("delete".equals(key)) {
            return "删除";
        }
        if ("space".equals(key)) {
            return "空格";
        }
        return page == SettingsCatalog.WIFI_ADD ? "下一步" : Text.of(screen.getContext(), R.string.settings_wifi_join);
    }

    private void moveKey(int rowDelta, int colDelta) {
        String[] keys = symbols ? SYMBOL_ROWS : LETTER_ROWS;
        int rowsCount = keys.length + 1;
        int nextRow = keyRow + rowDelta;
        if (nextRow < 0 || nextRow >= rowsCount) {
            return;
        }
        int maxCol = nextRow == keys.length ? ACTION_KEYS.length - 1 : displayLine(keys[nextRow]).length() - 1;
        int nextCol = keyCol + colDelta;
        if (rowDelta != 0) {
            nextCol = Math.min(keyCol, maxCol);
        }
        if (nextCol < 0 || nextCol > maxCol) {
            return;
        }
        keyRow = nextRow;
        keyCol = nextCol;
        paint();
    }

    private void typeCurrent() {
        String[] keys = symbols ? SYMBOL_ROWS : LETTER_ROWS;
        if (keyRow < keys.length) {
            String line = displayLine(keys[keyRow]);
            if (keyCol >= 0 && keyCol < line.length()) {
                typed += line.charAt(keyCol);
                if (shift && !symbols) {
                    shift = false;
                }
                paint();
            }
            return;
        }
        String action = ACTION_KEYS[Math.max(0, Math.min(keyCol, ACTION_KEYS.length - 1))];
        if ("shift".equals(action)) {
            shift = !shift;
            symbols = false;
        } else if ("symbol".equals(action)) {
            symbols = !symbols;
        } else if ("delete".equals(action)) {
            if (typed.length() > 0) {
                typed = typed.substring(0, typed.length() - 1);
            }
        } else if ("space".equals(action)) {
            typed += " ";
        } else if ("done".equals(action)) {
            submitTyped();
            return;
        }
        keyRow = Math.min(keyRow, (symbols ? SYMBOL_ROWS : LETTER_ROWS).length);
        paint();
    }

    private void submitTyped() {
        if (page == SettingsCatalog.WIFI_ADD) {
            if (typed.trim().length() == 0) {
                return;
            }
            pendingSsid = typed.trim();
            pendingSecured = true;
            typed = "";
            addingNetwork = true;
            page = SettingsCatalog.WIFI_PASSWORD;
            keyRow = 0;
            keyCol = 0;
            paint();
            return;
        }
        boolean started = WifiBook.connect(screen.getContext(), pendingSsid, typed, pendingSecured);
        page = SettingsCatalog.WIFI;
        focus = wifiFocus;
        beginConnect(pendingSsid, started);
    }

    private static String dots(int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            text.append('•');
        }
        return text.toString();
    }

    private String wifiValue() {
        if (link.connected && link.ssid != null) {
            return link.ssid;
        }
        return Text.of(screen.getContext(), R.string.device_disconnected);
    }

    private static String emptyDash(String value) {
        return value == null || value.length() == 0 ? "—" : value;
    }

    private void paintHint() {
        boolean show = page != SettingsCatalog.HOME && page != SettingsCatalog.SOURCE
                && page != SettingsCatalog.WIFI_DETAIL && page != SettingsCatalog.ETHERNET
                && page != SettingsCatalog.DETECT && page != SettingsCatalog.SPEED
                && !typingPage();
        hint.setVisibility(show ? View.VISIBLE : View.GONE);
        hintMark.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            return;
        }
        if (page == SettingsCatalog.NETWORK) {
            hint.setText(networkHint());
        } else if (page == SettingsCatalog.WIFI) {
            hint.setText(Text.of(screen.getContext(), R.string.settings_wifi_hint));
        } else if (page == SettingsCatalog.GENERAL) {
            hint.setText(Text.of(screen.getContext(), HomeMode.authorized(screen.getContext())
                    ? R.string.settings_home_hint : R.string.settings_home_need_service));
        } else {
            hint.setText(Text.of(screen.getContext(), R.string.settings_play_hint));
        }
    }

    private String networkHint() {
        if (focus == SettingsCatalog.NET_ETHERNET) {
            return Text.of(screen.getContext(), R.string.settings_ethernet_hint);
        }
        if (focus == SettingsCatalog.NET_DETECT) {
            return Text.of(screen.getContext(), R.string.settings_detect_hint);
        }
        if (focus == SettingsCatalog.NET_SPEED) {
            return Text.of(screen.getContext(), R.string.settings_speed_hint);
        }
        return Text.of(screen.getContext(), R.string.settings_wifi_hint_connect);
    }

    private boolean goBack() {
        if (page == SettingsCatalog.HOME) {
            return false;
        }
        probing = false;
        probeToken++;
        page = SettingsCatalog.parentOf(page);
        focus = focusFor(page);
        moving = false;
        if (page == SettingsCatalog.WIFI) {
            settleWifiScroll(false);
        }
        paint();
        return true;
    }

    private boolean[] enabledRows() {
        if (page != SettingsCatalog.NETWORK) {
            return null;
        }
        return new boolean[]{true, link.ethernet, true, true};
    }

    private int connectedWifiFocus() {
        for (int i = 0; i < networks.length; i++) {
            if (networks[i].connected) {
                return i + 1;
            }
        }
        return 0;
    }

    private int wifiRowTop(int row) {
        int top = PAGE_TOP - wifiScroll;
        if (row <= 0) {
            return top;
        }
        return top + PITCH + 56 + (row - 1) * PITCH;
    }

    private int wifiContentHeight() {
        int count = Math.max(1, networks.length);
        return PITCH + 56 + count * PITCH;
    }

    private void settleWifiScroll(boolean animate) {
        int rowTop = wifiRowTop(focus) + wifiScroll;
        int target = wifiScroll;
        int maxScroll = Math.max(0, wifiContentHeight() - (WIFI_VIEW_BOTTOM - PAGE_TOP));
        if (rowTop - target < WIFI_VIEW_TOP + 12) {
            target = Math.max(0, rowTop - WIFI_VIEW_TOP - 12);
        } else if (rowTop - target + ROW_H > WIFI_VIEW_BOTTOM - 12) {
            target = Math.min(maxScroll, rowTop - WIFI_PIN_Y);
        }
        target = Math.max(0, Math.min(maxScroll, target));
        if (!animate || target == wifiScroll) {
            wifiScroll = target;
            return;
        }
        animateScroll(target);
    }

    private void animateScroll(final int target) {
        if (scrollAnim != null) {
            scrollAnim.cancel();
        }
        scrollAnim = ValueAnimator.ofInt(wifiScroll, target);
        scrollAnim.setDuration(SCROLL_MS);
        scrollAnim.setInterpolator(LauncherScreen.MOTION);
        scrollAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                wifiScroll = (Integer) animation.getAnimatedValue();
                if (open && page == SettingsCatalog.WIFI) {
                    paint();
                }
            }
        });
        scrollAnim.start();
    }

    private float fadeAmount(int rowTop) {
        float alpha = 1f;
        if (rowTop < WIFI_VIEW_TOP + FADE) {
            alpha = Math.min(alpha, Math.max(0.18f, (rowTop + ROW_H - WIFI_VIEW_TOP) / (float) FADE));
        }
        if (rowTop + ROW_H > WIFI_VIEW_BOTTOM - FADE) {
            alpha = Math.min(alpha, Math.max(0.18f, (WIFI_VIEW_BOTTOM - rowTop) / (float) FADE));
        }
        return alpha;
    }

    private void startDetect() {
        probing = true;
        detectResult = null;
        final int token = ++probeToken;
        paint();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final NetworkProbe.Check result = NetworkProbe.detect(screen.getContext());
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!open || token != probeToken || page != SettingsCatalog.DETECT) {
                            return;
                        }
                        probing = false;
                        detectResult = result;
                        paint();
                    }
                });
            }
        }, "settings-detect").start();
    }

    private void startSpeed() {
        probing = true;
        speedResult = null;
        final int token = ++probeToken;
        paint();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final NetworkProbe.Speed result = NetworkProbe.measure();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!open || token != probeToken || page != SettingsCatalog.SPEED) {
                            return;
                        }
                        probing = false;
                        speedResult = result;
                        paint();
                    }
                });
            }
        }, "settings-speed").start();
    }

    private void addEthernetRows(int left, int top, int width) {
        String[] labels = {
                Text.of(screen.getContext(), R.string.settings_wifi_status),
                Text.of(screen.getContext(), R.string.settings_ipv4),
                Text.of(screen.getContext(), R.string.settings_mask),
                Text.of(screen.getContext(), R.string.settings_gateway)
        };
        String[] values = {
                Text.of(screen.getContext(), link.ethernet
                        ? R.string.device_connected : R.string.device_disconnected),
                emptyDash(link.ipv4),
                emptyDash(link.mask),
                emptyDash(link.gateway)
        };
        for (int i = 0; i < labels.length; i++) {
            Row row = new Row(left, top + i * PITCH, width);
            row.bindValue(labels[i], values[i], i == focus, false);
            rows.add(row);
        }
    }

    private void addDetectRows(int left, int top, int width) {
        if (probing || detectResult == null) {
            addGroup(left, top, Text.of(screen.getContext(), R.string.settings_detect_running));
        } else {
            addResultLine(left, top, detectResult.lanOk
                    ? R.string.settings_detect_lan_ok : R.string.settings_detect_lan_fail, detectResult.lanOk);
            addResultLine(left, top + 52, detectResult.wanOk
                    ? R.string.settings_detect_wan_ok : R.string.settings_detect_wan_fail, detectResult.wanOk);
            addResultLine(left, top + 104, detectResult.dnsOk
                    ? R.string.settings_detect_dns_ok : R.string.settings_detect_dns_fail, detectResult.dnsOk);
            TextView wifi = screen.label(Text.of(screen.getContext(), R.string.settings_detect_wifi,
                    detectResult.wifiLabel), 30, fonts.medium,
                    detectResult.wifiOk ? Color.WHITE : 0xFFFF6B6B);
            wifi.setLayoutParams(LauncherScreen.params(left, top + 156, width, 40));
            layer.addView(wifi);
            extras.add(wifi);
        }
        Row retry = new Row(left, top + 4 * PITCH, width);
        retry.bindLink(Text.of(screen.getContext(), R.string.settings_detect_retry), null, focus == 0, true);
        rows.add(retry);
    }

    private void addSpeedRows(int left, int top, int width) {
        if (probing || speedResult == null) {
            addGroup(left, top, Text.of(screen.getContext(), R.string.settings_speed_running));
        } else if (!speedResult.ok) {
            addGroup(left, top, Text.of(screen.getContext(), R.string.settings_speed_failed));
        } else {
            addResultLine(left, top, 0, true);
            TextView loss = screen.label(Text.of(screen.getContext(), R.string.settings_speed_loss,
                    speedResult.lossPercent), 30, fonts.medium, Color.WHITE);
            loss.setLayoutParams(LauncherScreen.params(left, top, width, 40));
            layer.addView(loss);
            extras.add(loss);
            TextView current = screen.label(Text.of(screen.getContext(), R.string.settings_speed_current,
                    speedResult.currentKBps), 30, fonts.medium, Color.WHITE);
            current.setLayoutParams(LauncherScreen.params(left, top + 52, width, 40));
            layer.addView(current);
            extras.add(current);
            TextView average = screen.label(Text.of(screen.getContext(), R.string.settings_speed_average,
                    speedResult.averageKBps), 30, fonts.medium, Color.WHITE);
            average.setLayoutParams(LauncherScreen.params(left, top + 104, width, 40));
            layer.addView(average);
            extras.add(average);
            int quality = speedResult.quality == NetworkProbe.QUALITY_HIGH
                    ? R.string.settings_speed_high
                    : speedResult.quality == NetworkProbe.QUALITY_MID
                    ? R.string.settings_speed_mid : R.string.settings_speed_low;
            TextView grade = screen.label(Text.of(screen.getContext(), quality), 36, fonts.medium, FOCUS);
            grade.setLayoutParams(LauncherScreen.params(left, top + 164, width, 48));
            layer.addView(grade);
            extras.add(grade);
        }
        Row retry = new Row(left, top + 4 * PITCH, width);
        retry.bindLink(Text.of(screen.getContext(), R.string.settings_speed_retry), null, focus == 0, true);
        rows.add(retry);
    }

    private void addResultLine(int left, int top, int stringId, boolean ok) {
        if (stringId == 0) {
            return;
        }
        TextView line = screen.label(Text.of(screen.getContext(), stringId), 30, fonts.medium,
                ok ? Color.WHITE : 0xFFFF6B6B);
        line.setLayoutParams(LauncherScreen.params(left, top, 900, 40));
        layer.addView(line);
        extras.add(line);
    }

    private void placeSelector() {
        if (selector == null || typingPage()) {
            if (selector != null) {
                selector.setVisibility(View.GONE);
            }
            return;
        }
        Row focused = focusedRow();
        if (focused == null) {
            selector.setVisibility(View.GONE);
            return;
        }
        selector.setVisibility(View.VISIBLE);
        final int targetX = focused.left;
        final int targetY = focused.top;
        final int targetW = focused.width;
        boolean scrolling = scrollAnim != null && scrollAnim.isRunning();
        if (!selectorReady || scrolling) {
            if (selectorAnim != null) {
                selectorAnim.cancel();
            }
            selector.setLayoutParams(LauncherScreen.params(targetX, targetY, targetW, ROW_H));
            selectorReady = true;
            return;
        }
        FrameLayout.LayoutParams current = (FrameLayout.LayoutParams) selector.getLayoutParams();
        if (current.leftMargin == targetX && current.topMargin == targetY && current.width == targetW) {
            return;
        }
        if (selectorAnim != null) {
            selectorAnim.cancel();
        }
        final int fromX = current.leftMargin;
        final int fromY = current.topMargin;
        final int fromW = current.width;
        selectorAnim = ValueAnimator.ofFloat(0f, 1f);
        selectorAnim.setDuration(SELECTOR_MS);
        selectorAnim.setInterpolator(LauncherScreen.MOTION);
        selectorAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                int x = Math.round(fromX + (targetX - fromX) * t);
                int y = Math.round(fromY + (targetY - fromY) * t);
                int w = Math.round(fromW + (targetW - fromW) * t);
                selector.setLayoutParams(LauncherScreen.params(x, y, w, ROW_H));
            }
        });
        selectorAnim.start();
    }

    private Row focusedRow() {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).focused) {
                return rows.get(i);
            }
        }
        return null;
    }

    private void paintFades() {
        boolean show = page == SettingsCatalog.WIFI && wifiContentHeight() > WIFI_VIEW_BOTTOM - PAGE_TOP;
        if (fadeTop != null) {
            fadeTop.setVisibility(show && wifiScroll > 0 ? View.VISIBLE : View.GONE);
        }
        if (fadeBottom != null) {
            fadeBottom.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void cancelMotion() {
        if (selectorAnim != null) {
            selectorAnim.cancel();
            selectorAnim = null;
        }
        if (scrollAnim != null) {
            scrollAnim.cancel();
            scrollAnim = null;
        }
    }

    private void addGroup(int left, int top, String text) {
        TextView group = screen.label(text, 28, fonts.medium, HINT);
        group.setLayoutParams(LauncherScreen.params(left, top, 600, 36));
        layer.addView(group);
        extras.add(group);
    }

    private void addHintLine(int left, int top, int stringId) {
        TextView line = screen.label(Text.of(screen.getContext(), stringId), 22, fonts.regular, HINT);
        line.setLayoutParams(LauncherScreen.params(left, top, 900, 32));
        layer.addView(line);
        extras.add(line);
    }

    private void clearRows() {
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).detach();
        }
        rows.clear();
        for (int i = 0; i < extras.size(); i++) {
            layer.removeView(extras.get(i));
        }
        extras.clear();
    }

    private void ensure() {
        if (layer != null) {
            return;
        }
        layer = new FrameLayout(screen.getContext());
        layer.setLayoutParams(LauncherScreen.params(0, 0, 1920, 1080));
        layer.setBackgroundColor(BG);
        title = screen.label("", 48, fonts.medium, Color.WHITE);
        title.setLayoutParams(LauncherScreen.params(160, 90, 800, 64));
        layer.addView(title);
        hintMark = new HintMark(screen.getContext());
        hintMark.setLayoutParams(LauncherScreen.params(1280, 360, 280, 280));
        layer.addView(hintMark);
        hint = screen.label("", 24, fonts.regular, HINT);
        hint.setGravity(Gravity.CENTER);
        hint.setLayoutParams(LauncherScreen.params(1180, 660, 480, 40));
        layer.addView(hint);
        selector = new View(screen.getContext());
        GradientDrawable face = new GradientDrawable();
        face.setCornerRadius(16f);
        face.setColor(FOCUS);
        selector.setBackground(face);
        selector.setLayoutParams(LauncherScreen.params(PAGE_LEFT, PAGE_TOP, PAGE_WIDTH, ROW_H));
        layer.addView(selector);
        fadeTop = new FadeEdge(screen.getContext(), true);
        fadeTop.setLayoutParams(LauncherScreen.params(PAGE_LEFT, WIFI_VIEW_TOP, PAGE_WIDTH, FADE));
        layer.addView(fadeTop);
        fadeBottom = new FadeEdge(screen.getContext(), false);
        fadeBottom.setLayoutParams(LauncherScreen.params(PAGE_LEFT, WIFI_VIEW_BOTTOM - FADE, PAGE_WIDTH, FADE));
        layer.addView(fadeBottom);
        screen.addView(layer);
        layer.setVisibility(View.GONE);
    }

    private void watchWifi(boolean on) {
        Context context = screen.getContext();
        if (on == receiverOn) {
            return;
        }
        try {
            if (on) {
                IntentFilter filter = new IntentFilter();
                filter.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
                filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
                filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
                context.registerReceiver(wifiWatch, filter);
            } else {
                context.unregisterReceiver(wifiWatch);
            }
            receiverOn = on;
        } catch (Throwable ignored) {
            receiverOn = false;
        }
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private final class Row {
        private final View plate;
        private final GradientDrawable face;
        private final ImageView icon;
        private final TextView titleView;
        private final TextView valueView;
        private final TextView subView;
        private final View chevron;
        private final SwitchMark toggle;
        private final int left;
        private final int top;
        private final int width;
        private boolean focused;

        Row(int left, int top, int width) {
            this.left = left;
            this.top = top;
            this.width = width;
            face = new GradientDrawable();
            face.setCornerRadius(16f);
            face.setColor(ROW);
            plate = new View(screen.getContext());
            plate.setBackground(face);
            plate.setLayoutParams(LauncherScreen.params(left, top, width, ROW_H));
            icon = new ImageView(screen.getContext());
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setLayoutParams(LauncherScreen.params(left + 28, top + 34, ICON, ICON));
            titleView = screen.label("", 32, fonts.medium, Color.WHITE);
            titleView.setGravity(Gravity.CENTER_VERTICAL);
            titleView.setLayoutParams(LauncherScreen.params(left + 88, top + 32, width - 280, 46));
            subView = screen.label("", 22, fonts.regular, HINT);
            subView.setLayoutParams(LauncherScreen.params(left + 88, top + 64, width - 280, 30));
            valueView = screen.label("", 28, fonts.regular, HINT);
            valueView.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            valueView.setLayoutParams(LauncherScreen.params(left + width - 360, top + 32, 280, 46));
            chevron = new Chevron(screen.getContext());
            chevron.setLayoutParams(LauncherScreen.params(left + width - 56, top + 40, 20, 30));
            toggle = new SwitchMark(screen.getContext());
            toggle.setLayoutParams(LauncherScreen.params(left + width - 112, top + 34, 84, 42));
            layer.addView(plate);
            layer.addView(icon);
            layer.addView(titleView);
            layer.addView(subView);
            layer.addView(valueView);
            layer.addView(chevron);
            layer.addView(toggle);
            hideExtras();
        }

        void bindCategory(int iconId, String title, boolean focused) {
            hideExtras();
            icon.setVisibility(View.VISIBLE);
            icon.setImageResource(iconId);
            icon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            titleView.setLayoutParams(LauncherScreen.params(left + 88, top + 32, width - 120, 46));
            titleView.setText(title);
            paintFocus(focused, true, true);
        }

        void bindLink(String title, String value, boolean focused, boolean enabled) {
            hideExtras();
            titleView.setLayoutParams(LauncherScreen.params(left + 36, top + 32, width - 280, 46));
            titleView.setText(title);
            if (value != null) {
                valueView.setVisibility(View.VISIBLE);
                valueView.setText(value);
            }
            chevron.setVisibility(enabled ? View.VISIBLE : View.GONE);
            paintFocus(focused, enabled, true);
        }

        void bindWifi(WifiBook.NetworkItem item, boolean focused, boolean connecting) {
            hideExtras();
            icon.setVisibility(View.VISIBLE);
            icon.setImageResource(R.drawable.ic_wifi);
            icon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            titleView.setText(item.ssid);
            String sub = null;
            if (connecting) {
                sub = Text.of(screen.getContext(), R.string.settings_wifi_connecting);
            } else if (item.connected) {
                sub = Text.of(screen.getContext(), R.string.device_connected);
            } else if (item.saved) {
                sub = Text.of(screen.getContext(), R.string.settings_wifi_saved);
            }
            if (sub != null) {
                titleView.setLayoutParams(LauncherScreen.params(left + 88, top + 18, width - 200, 40));
                subView.setVisibility(View.VISIBLE);
                subView.setText(sub);
            } else {
                titleView.setLayoutParams(LauncherScreen.params(left + 88, top + 32, width - 200, 46));
            }
            boolean enterable = item.connected || item.saved;
            chevron.setVisibility(enterable ? View.VISIBLE : View.GONE);
            if (item.band5) {
                valueView.setVisibility(View.VISIBLE);
                valueView.setText(Text.of(screen.getContext(), R.string.settings_wifi_5g));
                int tagRight = enterable ? 72 : 28;
                valueView.setLayoutParams(LauncherScreen.params(left + width - tagRight - 80, top + 32, 80, 46));
            }
            paintFocus(focused, true, true);
        }

        void setFade(float alpha) {
            plate.setAlpha(plate.getAlpha() * alpha);
            icon.setAlpha(alpha);
            titleView.setAlpha(titleView.getAlpha() * alpha);
            subView.setAlpha(alpha);
            valueView.setAlpha(alpha);
            chevron.setAlpha(alpha);
        }

        void bindSwitch(String title, String status, boolean on, boolean focused) {
            hideExtras();
            titleView.setText(title);
            if (status != null && status.length() > 0) {
                titleView.setLayoutParams(LauncherScreen.params(left + 36, top + 18, width - 180, 40));
                subView.setVisibility(View.VISIBLE);
                subView.setText(status);
            } else {
                titleView.setLayoutParams(LauncherScreen.params(left + 36, top + 32, width - 180, 46));
            }
            toggle.setVisibility(View.VISIBLE);
            toggle.setOn(on);
            toggle.setFocusedLook(focused);
            paintFocus(focused, true, true);
        }

        void bindValue(String title, String value, boolean focused, boolean editable) {
            hideExtras();
            titleView.setLayoutParams(LauncherScreen.params(left + 36, top + 32, 360, 46));
            titleView.setText(title);
            valueView.setVisibility(View.VISIBLE);
            valueView.setText(value);
            paintFocus(focused, editable, true);
        }

        void bindSource(int index, String key, boolean focused, boolean held) {
            hideExtras();
            icon.setVisibility(View.VISIBLE);
            icon.clearColorFilter();
            titleView.setLayoutParams(LauncherScreen.params(left + 140, top + 32, width - 200, 46));
            titleView.setText((index + 1) + "   " + WatchSourceOrder.titleOf(screen.getContext(), key));
            DoubanArt.WatchSource stub = WatchSourceOrder.stubOf(screen.getContext(), key);
            icon.setImageDrawable(WatchSourceIcons.tile(screen.getContext(), key, stub, new Runnable() {
                @Override
                public void run() {
                    if (open) {
                        paint();
                    }
                }
            }));
            paintFocus(focused, true, false);
            if (held) {
                plate.setScaleX(1.02f);
                plate.setScaleY(1.02f);
            }
        }

        void setEnabledLook(boolean enabled) {
            if (!enabled) {
                plate.setAlpha(0.45f);
                titleView.setAlpha(0.45f);
                valueView.setAlpha(0.45f);
            }
        }

        private void paintFocus(boolean focused, boolean enabled, boolean tintIcon) {
            this.focused = focused;
            plate.setAlpha(enabled ? 1f : 0.45f);
            titleView.setAlpha(enabled ? 1f : 0.45f);
            valueView.setAlpha(enabled ? 1f : 0.7f);
            face.setColor(ROW);
            plate.setBackground(focused ? null : face);
            int ink = Color.WHITE;
            titleView.setTextColor(ink);
            valueView.setTextColor(focused ? Color.WHITE : HINT);
            subView.setTextColor(focused ? 0xE6FFFFFF : HINT);
            if (tintIcon) {
                icon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            } else {
                icon.clearColorFilter();
            }
        }

        private void hideExtras() {
            icon.setVisibility(View.GONE);
            subView.setVisibility(View.GONE);
            valueView.setVisibility(View.GONE);
            chevron.setVisibility(View.GONE);
            toggle.setVisibility(View.GONE);
            plate.setScaleX(1f);
            plate.setScaleY(1f);
            plate.setAlpha(1f);
            titleView.setAlpha(1f);
            valueView.setAlpha(1f);
            icon.setAlpha(1f);
            chevron.setAlpha(1f);
            subView.setAlpha(1f);
            plate.setBackground(face);
            focused = false;
        }

        void detach() {
            layer.removeView(plate);
            layer.removeView(icon);
            layer.removeView(titleView);
            layer.removeView(subView);
            layer.removeView(valueView);
            layer.removeView(chevron);
            layer.removeView(toggle);
        }

        void bringToFront() {
            plate.bringToFront();
            icon.bringToFront();
            titleView.bringToFront();
            subView.bringToFront();
            valueView.bringToFront();
            chevron.bringToFront();
            toggle.bringToFront();
        }
    }

    private static final class Chevron extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Chevron(Context context) {
            super(context);
            paint.setColor(0xCCFFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float x = getWidth() * 0.3f;
            canvas.drawLine(x, 4, getWidth() - 4, getHeight() / 2f, paint);
            canvas.drawLine(getWidth() - 4, getHeight() / 2f, x, getHeight() - 4, paint);
        }
    }

    private static final class SwitchMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean on;

        private boolean focusedLook;

        SwitchMark(Context context) {
            super(context);
        }

        void setOn(boolean on) {
            this.on = on;
            invalidate();
        }

        void setFocusedLook(boolean focusedLook) {
            this.focusedLook = focusedLook;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            if (focusedLook) {
                paint.setColor(on ? Color.WHITE : 0x66FFFFFF);
            } else {
                paint.setColor(on ? FOCUS : 0xFF5C6168);
            }
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), getHeight() / 2f, getHeight() / 2f, paint);
            paint.setColor(focusedLook && on ? FOCUS : Color.WHITE);
            float r = getHeight() / 2f - 5f;
            float cx = on ? getWidth() - r - 5f : r + 5f;
            canvas.drawCircle(cx, getHeight() / 2f, r, paint);
        }
    }

    private static final class FadeEdge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean top;

        FadeEdge(Context context, boolean top) {
            super(context);
            this.top = top;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int height = getHeight();
            for (int y = 0; y < height; y++) {
                float t = top ? 1f - y / (float) height : y / (float) height;
                paint.setColor(Color.argb(Math.round(220 * t), 0x14, 0x17, 0x19));
                canvas.drawRect(0, y, getWidth(), y + 1, paint);
            }
        }
    }

    private static final class HintMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        HintMark(Context context) {
            super(context);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(10f);
            paint.setColor(0x33FFFFFF);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            canvas.drawCircle(cx, cy, 88, paint);
            canvas.drawCircle(cx, cy, 52, paint);
            canvas.drawLine(cx - 70, cy, cx + 70, cy, paint);
        }
    }
}
