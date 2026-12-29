package com.nextv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * 详情页上的源：分组芯片和横排地址卡片，以及"已提交"的线路记忆。
 * 列表打开期间（listing）承接方向键；关闭时按本次是否连上过决定回退到进入时的选择。
 * 共用状态（lines/selected/zone/moved）放在 PlayPicker 上，剧集游标放在 EpisodeStrip 上。
 */
final class SourceList {
    /** 「播放源选择」面板贴在右侧：上面一排分组，下面竖排这一组的线路。 */
    private static final int PANEL_LEFT = 1200;
    private static final int PANEL_INNER = PANEL_LEFT + 60;
    private static final int TAB_PITCH = 152;
    private static final int TAB_WIDTH = 136;
    private static final int TAB_TOP = 156;
    private static final int ADDRESS_TOP = 268;
    private static final int ADDRESS_PITCH = 96;
    private static final int ADDRESS_FULL = 8;
    private static final int ADDRESS_ROWS = ADDRESS_FULL;
    private static final int ADDRESS_ROW_HEIGHT = 80;
    private static final int ADDRESS_WIDTH = 600;

    private final PlayPicker picker;
    private final Typeface regular;
    private final Typeface medium;
    private final FrameLayout panel;
    private final TextView[] tabs = new TextView[PickerStyle.TAB_NAMES.length];
    private final View categoryMark;
    private final FrameLayout addressHost;
    private final AddressRow[] addresses = new AddressRow[ADDRESS_ROWS];
    private final TextView empty;

    Row[] rows = new Row[0];
    int tab;
    /** 0 is 倒序, 1–4 are 直连、夸克、百度、迅雷. */
    int chip = 1;
    int cursor;
    int scroll;
    boolean listing;
    boolean panelOpen;
    /** 用户在面板里选过一条线路。没选过时，播放交给播放器自己寻源。 */
    boolean chosen;
    /** 只选分类时用户选定的那一组（tab 下标），没选是 -1。 */
    private int chosenTab = -1;
    /** CCHub：豆瓣「去哪儿看」选定下标，没选是 -1。 */
    int chosenWatch = -1;
    /**
     * CCHub：用户在侧栏明确选了 VVPlay 网络源。为 true 时按播放走 VVPlay；
     * 否则有豆瓣平台时优先导流默认平台。
     */
    private boolean preferNetwork;
    private boolean switchRequested;
    private boolean listJustOpened;
    private boolean currentConnected = true;
    private boolean connectedThisVisit;
    private boolean playbackBroken;
    private int entryGroup;
    private int entryEpisode;
    private String entryName = "";
    private String entryFlag = "";
    private String entryUrl = "";
    private int committedGroup;
    int committedTab;
    private int committedEpisode;
    String committedName = "";
    private String committedFlag = "";
    private String committedUrl = "";
    private String committedFid = "";
    private int entryTab;
    private String entryFid = "";
    private PlayPicker.GroupWatch groupWatch;
    private int watchedGroup = -2;
    private final LoadingSpinner loading;
    private final WatchSourceRail rail;

    /** Builds the tab and address views and adds them to the picker, in the picker's original z-order. */
    SourceList(PlayPicker picker, Context context, Typeface regular, Typeface medium) {
        this.picker = picker;
        this.regular = regular;
        this.medium = medium;
        panel = new FrameLayout(context);
        panel.setVisibility(View.GONE);
        picker.addView(panel, PickerStyle.params(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        View dim = new View(context);
        dim.setBackgroundColor(0x99000000);
        panel.addView(dim, PickerStyle.params(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        if (picker.categoryOnly) {
            loading = new LoadingSpinner(context, 32, 3.5f);
            loading.setVisibility(View.GONE);
            categoryMark = new View(context);
            addressHost = new FrameLayout(context);
            empty = PickerStyle.text(context, "", 22, regular, Color.WHITE);
            rail = new WatchSourceRail(picker, this, panel, medium);
            return;
        }
        rail = null;
        View sheet = new View(context);
        sheet.setBackgroundColor(0xFF161616);
        panel.addView(sheet, PickerStyle.params(PANEL_LEFT, 0, DesignScaleLayout.DESIGN_WIDTH - PANEL_LEFT,
                DesignScaleLayout.DESIGN_HEIGHT));
        TextView heading = PickerStyle.text(context, Text.of(context, R.string.detail_source_pick), 36, medium,
                Color.WHITE);
        panel.addView(heading, PickerStyle.params(PANEL_INNER, 72, 600, 48));
        int headingWidth = (int) Math.ceil(heading.getPaint().measureText(heading.getText().toString()));
        loading = new LoadingSpinner(context, 32, 3.5f);
        loading.setVisibility(View.GONE);
        panel.addView(loading, PickerStyle.params(PANEL_INNER + headingWidth + 16, 72, 48, 48));
        for (int i = 0; i < tabs.length; i++) {
            tabs[i] = PickerStyle.text(context, PickerStyle.tabName(context, i), 26, regular, Color.WHITE);
            tabs[i].setGravity(android.view.Gravity.CENTER);
            tabs[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
            panel.addView(tabs[i], PickerStyle.params(PANEL_INNER + i * TAB_PITCH, TAB_TOP, TAB_WIDTH, 72));
        }
        categoryMark = new View(context);
        categoryMark.setVisibility(View.GONE);

        addressHost = new FrameLayout(context);
        addressHost.setClipChildren(true);
        panel.addView(addressHost, PickerStyle.params(PANEL_INNER, ADDRESS_TOP, ADDRESS_WIDTH,
                ADDRESS_ROWS * ADDRESS_PITCH));
        for (int i = 0; i < addresses.length; i++) {
            AddressRow row = new AddressRow(context);
            row.setPadding(28, 0, 28, 0);
            row.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28);
            row.setTypeface(regular);
            row.setIncludeFontPadding(false);
            addresses[i] = row;
            addressHost.addView(row, PickerStyle.params(0, i * ADDRESS_PITCH, ADDRESS_WIDTH, ADDRESS_ROW_HEIGHT));
        }
        empty = PickerStyle.text(context, Text.of(context, R.string.source_parsing), 22, regular, Color.WHITE);
        empty.setGravity(android.view.Gravity.CENTER_VERTICAL);
        addressHost.addView(empty, PickerStyle.params(24, 18, 395, 34));
        // Own children are already in place; anything a source script adds later is dropped.
        PickerStyle.dropForeignText(addressHost);
    }

    /** Back to the state of a freshly built picker, including the committed and entry memories. */
    void reset() {
        rows = new Row[0];
        committedFid = "";
        entryFid = "";
        committedTab = 0;
        committedGroup = 0;
        committedEpisode = 0;
        committedName = "";
        committedFlag = "";
        committedUrl = "";
        entryTab = 0;
        entryGroup = 0;
        entryEpisode = 0;
        entryName = "";
        entryFlag = "";
        entryUrl = "";
        tab = 0;
        chip = 1;
        cursor = 0;
        scroll = 0;
        listing = false;
        panelOpen = false;
        chosen = false;
        chosenTab = -1;
        chosenWatch = -1;
        preferNetwork = false;
        watchedGroup = -2;
        switchRequested = false;
        listJustOpened = false;
        currentConnected = true;
        connectedThisVisit = false;
        playbackBroken = false;
    }

    void setGroupWatch(PlayPicker.GroupWatch watch) {
        groupWatch = watch;
    }

    boolean takeListOpened() {
        if (!listJustOpened) {
            return false;
        }
        listJustOpened = false;
        return true;
    }

    boolean takeSourceSwitch() {
        if (!switchRequested) {
            return false;
        }
        switchRequested = false;
        return true;
    }

    void noteSourceConnected() {
        currentConnected = true;
        playbackBroken = false;
        if (listing) {
            connectedThisVisit = true;
        }
    }

    void noteSourceFailed(boolean playbackStopped) {
        currentConnected = false;
        if (playbackStopped) {
            playbackBroken = true;
        }
    }

    int listedGroup() {
        return PickerStyle.groupForTab(tab);
    }

    /** 网盘线路在当前网络下拉不到数据时，把列表切回直连分组，让用户有路可走。返回是否真的切了。 */
    boolean showDirectGroup() {
        if (!listing || tab == PickerStyle.TAB_DIRECT || count(PickerStyle.groupForTab(PickerStyle.TAB_DIRECT)) == 0) {
            return false;
        }
        tab = PickerStyle.TAB_DIRECT;
        if (panelOpen && !showingWatches()) {
            picker.enterZone(PlayPicker.ZONE_ADDRESS);
        }
        rebuildVisible();
        cursor = 0;
        scroll = 0;
        picker.bind();
        publishGroup();
        return true;
    }

    boolean needsQuark() {
        return tab == PickerStyle.TAB_QUARK;
    }

    void reloadSaved() {
        if (!listing) {
            return;
        }
        picker.bind();
    }

    boolean closeSources() {
        if (!listing) {
            return false;
        }
        EpisodeStrip strip = picker.strip;
        boolean replay = !connectedThisVisit && playbackBroken;
        if (!connectedThisVisit) {
            committedGroup = entryGroup;
            committedTab = entryTab;
            committedEpisode = entryEpisode;
            committedName = entryName;
            committedFlag = entryFlag;
            committedUrl = entryUrl;
            committedFid = entryFid;
            strip.episode = entryEpisode;
        }
        tab = committedTab;
        rebuildVisible();
        int found = indexOfCommitted();
        picker.select(found < 0 ? 0 : found);
        cursor = picker.selected();
        if (strip.episodeCount() > 0 && strip.episode >= strip.episodeCount()) {
            strip.episode = strip.episodeCount() - 1;
        }
        listing = false;
        watchedGroup = -2;
        picker.enterZone(PlayPicker.ZONE_EPISODE);
        strip.orderFocus = false;
        picker.showChrome();
        return replay;
    }

    /** 第一次打开，或历史源播失败：列表亮着，等用户选一条再播。 */
    void openForChoice() {
        listing = true;
        listJustOpened = false;
        switchRequested = false;
        currentConnected = false;
        connectedThisVisit = false;
        playbackBroken = false;
        picker.enterZone(PlayPicker.ZONE_ACTION);
        picker.actionFocus = 0;
        rebuildVisible();
        publishGroup();
        cursor = picker.selected();
        keepAddressVisible();
    }

    void openList() {
        listing = true;
        listJustOpened = true;
        switchRequested = false;
        currentConnected = true;
        connectedThisVisit = false;
        playbackBroken = false;
        rememberCommitted(picker.selection());
        entryGroup = committedGroup;
        entryTab = committedTab;
        entryEpisode = picker.strip.episode;
        entryName = committedName;
        entryFlag = committedFlag;
        entryUrl = committedUrl;
        entryFid = committedFid;
        picker.enterZone(PlayPicker.ZONE_ADDRESS);
        rebuildVisible();
        publishGroup();
        int found = indexOfCommitted();
        cursor = found < 0 ? picker.selected() : found;
        picker.select(cursor);
        keepAddressVisible();
    }

    void commitFocused() {
        if (cursor < 0 || cursor >= rows.length) {
            return;
        }
        Row row = rows[cursor];
        picker.select(cursor);
        if (row.line < 0 || row.line >= picker.lines().length) {
            return;
        }
        EpisodeStrip strip = picker.strip;
        SourceCatalog.PlayLine line = picker.lines()[row.line];
        if (PickerStyle.fileTab(tab)) {
            strip.episode = row.episode;
        }
        boolean same = sameLine(line, committedGroup, committedName, committedFlag, committedUrl)
                && (!PickerStyle.fileTab(committedTab) || strip.episode == committedEpisode);
        tab = PickerStyle.tabForGroup(line.group);
        boolean fromDouban = picker.doubanEpisodes() > 0;
        if (!fromDouban && line.episodes.length == 0) {
            strip.episode = 0;
        } else if (!fromDouban && strip.episode >= line.episodes.length) {
            strip.episode = line.episodes.length - 1;
        }
        rememberCommitted(line);
        if (same && currentConnected) {
            switchRequested = false;
        } else {
            currentConnected = false;
            switchRequested = true;
        }
    }

    private void rememberCommitted(SourceCatalog.PlayLine line) {
        int episode = picker.strip.episode;
        if (line == null) {
            committedTab = tab;
            committedGroup = PickerStyle.groupForTab(tab);
            committedEpisode = episode;
            committedName = "";
            committedFlag = "";
            committedUrl = "";
            committedFid = "";
            return;
        }
        committedTab = PickerStyle.tabForGroup(line.group);
        committedGroup = line.group;
        committedEpisode = episode;
        committedName = line.name;
        committedFlag = line.flag;
        committedUrl = line.episodes.length == 0 ? "" : line.episodes[0].url;
        committedFid = "";
    }

    int indexOfCommitted() {
        for (int i = 0; i < rows.length; i++) {
            Row row = rows[i];
            if (row.line < 0 || row.line >= picker.lines().length) {
                continue;
            }
            SourceCatalog.PlayLine line = picker.lines()[row.line];
            if (!sameLine(line, committedGroup, committedName, committedFlag, committedUrl)) {
                continue;
            }
            if (PickerStyle.fileTab(committedTab) && row.episode != committedEpisode) {
                continue;
            }
            return i;
        }
        return -1;
    }

    /** The group the picker falls back to when the selection is gone (setLines). */
    int committedGroup() {
        return committedGroup;
    }

    static boolean sameLine(SourceCatalog.PlayLine line, int group, String name, String flag, String url) {
        if (line == null || line.group != group) {
            return false;
        }
        boolean named = name != null && name.length() > 0 && line.name.equals(name)
                && (flag == null || flag.length() == 0 || line.flag.equals(flag));
        String first = line.episodes.length == 0 ? "" : line.episodes[0].url;
        boolean linked = url != null && url.length() > 0 && url.equals(first);
        if (named && linked) {
            return true;
        }
        if (name != null && name.length() > 0 && url != null && url.length() > 0) {
            return false;
        }
        return named || linked;
    }

    void applyListVisibility() {
        boolean shown = panelOpen && picker.chromeVisible();
        panel.setVisibility(shown ? View.VISIBLE : View.GONE);
        boolean searching = shown && picker.loading() && rail == null;
        loading.setVisibility(searching ? View.VISIBLE : View.GONE);
        loading.spin(searching);
    }

    void lift() {
        panel.bringToFront();
    }

    /** 有内容的分类，按直连、夸克、百度、迅雷的顺序。 */
    int[] shownTabs() {
        int[] shown = new int[tabs.length];
        int n = 0;
        for (int i = 0; i < tabs.length; i++) {
            if (count(PickerStyle.groupForTab(i)) > 0) {
                shown[n++] = i;
            }
        }
        int[] result = new int[n];
        System.arraycopy(shown, 0, result, 0, n);
        return result;
    }

    /**
     * CCHub 详情侧栏：豆瓣平台与 VVPlay 网络源合并成同一列表（平台在上，网络源追加在下）。
     */
    boolean showingWatches() {
        return picker.categoryOnly;
    }

    boolean hasSources() {
        if (picker.categoryOnly) {
            // 豆瓣平台 + VVPLAY；扫描中也可以打开中央列表。
            return true;
        }
        if (shownTabs().length > 0) {
            return true;
        }
        // FilmPlay 扫源中：仍可聚焦「播放源选择」并打开面板。
        return !picker.isDone();
    }

    /** 用户是否在侧栏选了 VVPlay 网络源（优先于豆瓣导流）。 */
    boolean preferNetwork() {
        return preferNetwork;
    }

    void chooseWatchTile(int index) {
        chosenWatch = index;
        picker.chooseWatch(index);
        preferNetwork = false;
        chosenTab = -1;
        chosen = true;
        closePanel();
    }

    void chooseVvplay() {
        preferNetwork = true;
        chosenWatch = -1;
        picker.chooseWatch(-1);
        chosenTab = -1;
        chosen = true;
        closePanel();
    }

    void preferNetworkDefault() {
        preferNetwork = true;
        chosenWatch = -1;
        picker.chooseWatch(-1);
    }

    void clearNetworkDefault() {
        preferNetwork = false;
    }

    void applyDefaultSource() {
        if (rail != null) {
            rail.applyDefaultIfNeeded();
        }
    }

    boolean panelOpen() {
        return panelOpen;
    }


    boolean hasNetworkSources() {
        return networkLineCount() > 0;
    }

    private int networkLineCount() {
        SourceCatalog.PlayLine[] lines = picker.lines();
        return lines == null ? 0 : lines.length;
    }

    /** CCHub 中央列表：豆瓣平台 + VVPLAY。 */
    int dockRowCount() {
        return rail == null ? picker.watchSources().length + networkLineCount() : rail.count();
    }

    /**
     * 侧栏已明确选中的 VVPlay 网络源；没选过或当前列表里找不到时返回 null。
     * 扫源未完成也可以返回已出现并选中的那一条。
     */
    PlayHistory.Source preferredNetworkLine() {
        if (!preferNetwork || !chosen) {
            return null;
        }
        SourceCatalog.PlayLine[] lines = picker.lines();
        if (lines == null) {
            return null;
        }
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (sameLine(line, committedGroup, committedName, committedFlag, committedUrl)) {
                return new PlayHistory.Source(line.group, line.name, line.flag, line.sourceKey);
            }
        }
        if (committedName.length() == 0 && committedUrl.length() == 0) {
            return null;
        }
        return new PlayHistory.Source(committedGroup, committedName, committedFlag, "");
    }

    /** 只选分类时用户选定的分组（LineGroup），没选或那一组已经没有源时是 -1。 */
    int chosenGroup() {
        if (preferNetwork && chosenTab >= 0) {
            return PickerStyle.groupForTab(chosenTab);
        }
        if (chosenTab < 0 || count(PickerStyle.groupForTab(chosenTab)) == 0) {
            return -1;
        }
        return PickerStyle.groupForTab(chosenTab);
    }

    /** 打开「播放源选择」：停在已选的线路上，没选过就停在当前分组第一条。 */
    void openPanel() {
        if (showingWatches()) {
            panelOpen = true;
            if (rail != null) {
                cursor = rail.cursorForCurrentChoice();
            }
            scroll = 0;
            keepAddressVisible();
            picker.enterZone(PlayPicker.ZONE_ADDRESS);
            return;
        }
        panelOpen = true;
        if (chosen) {
            tab = committedTab;
        }
        rebuildVisible();
        int found = chosen ? indexOfCommitted() : -1;
        cursor = Math.max(0, found);
        scroll = 0;
        keepAddressVisible();
        chip = tab + 1;
        picker.enterZone(rows.length > 0 ? PlayPicker.ZONE_ADDRESS : PlayPicker.ZONE_CATEGORY);
        publishGroup();
    }

    boolean closePanel() {
        if (!panelOpen) {
            return false;
        }
        panelOpen = false;
        if (chosen && !showingWatches()) {
            tab = committedTab;
            rebuildVisible();
            int found = indexOfCommitted();
            picker.select(found < 0 ? 0 : found);
        }
        picker.enterZone(PlayPicker.ZONE_ACTION);
        picker.actionFocus = 1;
        return true;
    }

    /** 面板里按确认：选中这条线路，只记下来，不播放。 */
    void panelConfirm() {
        if (showingWatches()) {
            if (rail != null) {
                rail.confirm();
                return;
            }
            return;
        }
        if (picker.zone() != PlayPicker.ZONE_ADDRESS) {
            if (rows.length > 0) {
                picker.enterZone(PlayPicker.ZONE_ADDRESS);
            }
            return;
        }
        if (cursor < 0 || cursor >= rows.length) {
            return;
        }
        commitFocused();
        chosen = true;
        closePanel();
    }

    /** Direction keys on the detail page. */
    void move(int keyCode) {
        if (panelOpen) {
            movePanel(keyCode);
            return;
        }
        if (picker.zone() == PlayPicker.ZONE_ACTION) {
            moveAction(keyCode);
        } else if (picker.zone() == PlayPicker.ZONE_RELATED) {
            picker.related.move(keyCode);
        } else if (picker.moviePage()) {
            picker.enterZone(PlayPicker.ZONE_ACTION);
            moveAction(keyCode);
        } else {
            picker.strip.move(keyCode);
        }
    }

    private void movePanel(int keyCode) {
        if (showingWatches()) {
            if (rail != null) {
                rail.move(keyCode);
            }
            return;
        }
        if (picker.zone() == PlayPicker.ZONE_CATEGORY) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (rows.length > 0) {
                    picker.enterZone(PlayPicker.ZONE_ADDRESS);
                }
                picker.bind();
                return;
            }
            moveCategory(keyCode);
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && cursor == 0) {
            chip = tab + 1;
            picker.enterZone(PlayPicker.ZONE_CATEGORY);
            picker.bind();
            return;
        }
        if (rows.length == 0) {
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            cursor = Math.max(0, cursor - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            cursor = Math.min(rows.length - 1, cursor + 1);
        } else {
            return;
        }
        picker.markMoved();
        keepAddressVisible();
        picker.bind();
    }

    private void moveAction(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            picker.actionFocus = Math.max(0, picker.actionFocus - 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            picker.actionFocus = Math.min(picker.categoryOnly || hasSources() ? 1 : 0, picker.actionFocus + 1);
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (picker.moviePage()) {
                picker.related.enterFromAbove();
            } else {
                picker.strip.enterFromAbove();
            }
        } else {
            return;
        }
        picker.bind();
    }

    private void moveCategory(int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return;
        }
        int next = chip + (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
        if (next < 1 || next > PickerStyle.TAB_NAMES.length) {
            return;
        }
        chip = next;
        if (chip > 0 && chip - 1 != tab) {
            tab = chip - 1;
            picker.markMoved();
            rebuildVisible();
            cursor = 0;
            scroll = 0;
            publishGroup();
        }
        picker.bind();
    }

    private void publishGroup() {
        if (!listing || tab == watchedGroup) {
            return;
        }
        watchedGroup = tab;
        if (groupWatch != null) {
            groupWatch.onGroup(tab);
        }
    }

    void keepAddressVisible() {
        if (rail != null) {
            return;
        }
        if (cursor < scroll) {
            scroll = cursor;
        }
        if (cursor >= scroll + ADDRESS_FULL) {
            scroll = cursor - ADDRESS_FULL + 1;
        }
        if (scroll < 0) {
            scroll = 0;
        }
    }

    /** Tabs, the committed-tab underline, then the address rows. Called from PlayPicker.bind(). */
    void bind() {
        if (showingWatches()) {
            bindCategories();
            return;
        }
        for (int i = 0; i < tabs.length; i++) {
            boolean selected = i == tab;
            boolean focused = panelOpen && picker.zone() == PlayPicker.ZONE_CATEGORY && chip == i + 1;
            int found = count(PickerStyle.groupForTab(i));
            String name = PickerStyle.tabName(picker.getContext(), i);
            tabs[i].setText(found > 0 ? name + " " + found : name);
            PickerStyle.paint(tabs[i], selected, focused);
        }
        rebuildVisible();
        bindAddresses();
    }

    /**
     * CCHub：右侧栏合并列表——上面豆瓣「去哪儿看」平台，下面追加 VVPlay 扫到的网络源。
     * 选平台则导流；选网络源则交给 VVPlay。
     */
    private void bindCategories() {
        if (rail != null) {
            rail.bind();
            return;
        }
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setVisibility(View.GONE);
        }
        DoubanArt.WatchSource[] watches = picker.watchSources();
        SourceCatalog.PlayLine[] lines = picker.lines();
        int watchCount = watches.length;
        int netCount = lines == null ? 0 : lines.length;
        int total = watchCount + netCount;
        addressHost.setVisibility(View.VISIBLE);
        FrameLayout.LayoutParams host = (FrameLayout.LayoutParams) addressHost.getLayoutParams();
        if (host.topMargin != TAB_TOP) {
            host.topMargin = TAB_TOP;
            addressHost.setLayoutParams(host);
        }
        int remembered = picker.chosenWatch();
        if (!preferNetwork && remembered >= 0) {
            chosenWatch = remembered;
        }
        empty.setVisibility(total == 0 ? View.VISIBLE : View.GONE);
        if (total == 0) {
            if (!picker.watchDone()) {
                empty.setText(R.string.source_watch_scanning);
            } else if (SourceCatalog.externalPlayer(picker.getContext()) && !picker.isDone()) {
                empty.setText(R.string.source_network_scanning);
            } else if (watchCount == 0 && netCount == 0) {
                empty.setText(SourceCatalog.externalPlayer(picker.getContext())
                        ? R.string.source_none_parsed
                        : R.string.source_watch_empty);
            } else {
                empty.setText(R.string.source_none_parsed);
            }
        }
        for (int i = 0; i < addresses.length; i++) {
            int index = scroll + i;
            AddressRow row = addresses[i];
            if (index >= total) {
                row.setVisibility(View.GONE);
                continue;
            }
            boolean focused = panelOpen && index == cursor;
            row.setVisibility(View.VISIBLE);
            if (index < watchCount) {
                DoubanArt.WatchSource source = watches[index];
                boolean picked = !preferNetwork && index == chosenWatch;
                PickerStyle.paint(row, picked, focused);
                String label = Text.of(picker.getContext(), R.string.source_watch_label, source.title);
                row.show(label, focused);
                continue;
            }
            SourceCatalog.PlayLine line = lines[index - watchCount];
            boolean picked = preferNetwork && chosen
                    && sameLine(line, committedGroup, committedName, committedFlag, committedUrl);
            PickerStyle.paint(row, picked, focused);
            String name = line == null || line.name == null ? "" : line.name;
            String label = Text.of(picker.getContext(), R.string.source_network_label, name);
            row.show(label, focused);
        }
    }

    /** 合并列表里网络源行的绝对下标；找不到返回 -1。 */
    private int indexOfNetworkCommitted(int watchCount) {
        SourceCatalog.PlayLine[] lines = picker.lines();
        if (lines == null) {
            return -1;
        }
        for (int i = 0; i < lines.length; i++) {
            if (sameLine(lines[i], committedGroup, committedName, committedFlag, committedUrl)) {
                return watchCount + i;
            }
        }
        return -1;
    }

    private void bindAddresses() {
        int count = rows.length;
        int committedIndex = chosen && tab == committedTab ? indexOfCommitted() : -1;
        empty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        if (count == 0) {
            if (!picker.isDone()) {
                empty.setText(picker.categoryOnly
                        ? R.string.source_network_scanning
                        : (PickerStyle.fileTab(tab) ? R.string.source_sorting_files : R.string.source_parsing));
            } else if (PickerStyle.fileTab(tab)) {
                empty.setText(R.string.source_no_files);
            } else if (picker.lines().length == 0) {
                empty.setText(R.string.source_none_parsed);
            } else {
                empty.setText(R.string.source_group_empty);
            }
        }
        for (int i = 0; i < addresses.length; i++) {
            int index = scroll + i;
            AddressRow row = addresses[i];
            if (index >= count) {
                row.setVisibility(View.GONE);
                continue;
            }
            boolean picked = chosen && index == committedIndex;
            boolean focused = panelOpen && picker.zone() == PlayPicker.ZONE_ADDRESS && index == cursor;
            row.setVisibility(View.VISIBLE);
            PickerStyle.paint(row, picked, focused);
            row.show(rows[index].label, focused);
        }
    }

    void rebuildVisible() {
        rows = buildRows(tab);
    }

    Row[] buildRows(int shown) {
        SourceCatalog.PlayLine[] lines = picker.lines();
        ArrayList<Row> found = new ArrayList<Row>();
        int group = PickerStyle.groupForTab(shown);
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (line == null || line.group != group) {
                continue;
            }
            if (!PickerStyle.fileTab(shown)) {
                found.add(new Row(i, 0, line.name, ""));
                continue;
            }
            if (line.episodes.length == 0) {
                found.add(new Row(i, 0, line.name, ""));
                continue;
            }
            for (int e = 0; e < line.episodes.length; e++) {
                SourceCatalog.Episode episode = line.episodes[e];
                String name = episode == null ? "" : episode.name.trim();
                if (name.length() == 0) {
                    name = line.name;
                }
                found.add(new Row(i, e, name, ""));
            }
        }
        return found.toArray(new Row[0]);
    }

    private int count(int group) {
        SourceCatalog.PlayLine[] lines = picker.lines();
        int count = 0;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].group == group) {
                count += 1;
            }
        }
        return count;
    }

    /** One visible address row: which line, which file (for 网盘 tabs), and its label. */
    static final class Row {
        final int line;
        final int episode;
        final String label;
        final String fid;

        Row(int line, int episode, String label, String fid) {
            this.line = line;
            this.episode = episode;
            this.label = label == null ? "" : label;
            this.fid = fid == null ? "" : fid;
        }
    }

    /** Focused overflow scrolls once. A second copy is never drawn behind it. */
    private static final class AddressRow extends TextView {
        private String label = "";
        private boolean rowFocused;
        private long start;
        private boolean ticking;
        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                ticking = false;
                invalidate();
            }
        };

        AddressRow(Context context) {
            super(context);
            setSingleLine(true);
            setEllipsize(null);
            setHorizontallyScrolling(false);
        }

        void show(String value, boolean focused) {
            String next = value == null ? "" : value;
            if (focused && (!rowFocused || !next.equals(label))) {
                start = android.os.SystemClock.uptimeMillis();
            }
            label = next;
            rowFocused = focused;
            setContentDescription(label);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Paint paint = getPaint();
            paint.setColor(getCurrentTextColor());
            float left = getPaddingLeft();
            float right = getWidth() - getPaddingRight();
            float width = Math.max(1f, right - left);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float baseline = (getHeight() - metrics.ascent - metrics.descent) / 2f;
            canvas.save();
            canvas.clipRect(left, 0f, right, getHeight());
            float textWidth = paint.measureText(label);
            if (!rowFocused || textWidth <= width + 1f) {
                canvas.drawText(fit(paint, width), left, baseline, paint);
                canvas.restore();
                return;
            }
            float overflow = textWidth - width;
            float elapsed = (android.os.SystemClock.uptimeMillis() - start) / 1000f;
            float moved = Math.max(0f, elapsed - 0.6f) * 90f;
            if (moved >= overflow + 54f) {
                canvas.drawText(fit(paint, width), left, baseline, paint);
                canvas.restore();
                return;
            }
            canvas.drawText(label, left - Math.min(moved, overflow), baseline, paint);
            canvas.restore();
            if (!ticking) {
                ticking = true;
                postOnAnimation(tick);
            }
        }

        private String fit(Paint paint, float width) {
            if (paint.measureText(label) <= width) {
                return label;
            }
            int end = label.length();
            while (end > 0 && paint.measureText(label.substring(0, end) + "…") > width) {
                end -= 1;
            }
            return (end <= 0 ? "" : label.substring(0, end)) + "…";
        }
    }
}
