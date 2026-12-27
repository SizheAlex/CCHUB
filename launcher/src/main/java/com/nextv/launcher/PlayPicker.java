package com.nextv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * One film's sources. Direct, Quark, Baidu and Xunlei each have their own list.
 * 这是播放页对外的门面：按键路由、窗口与提示文字、以及各块共用的状态（线路、选中、焦点区）。
 * 线路列表在 {@link SourceList}，剧集条在 {@link EpisodeStrip}，进度条在 {@link PlaybackTransport}。
 */
final class PlayPicker extends FrameLayout {
    private static final int CHROME_MS = 15000;
    static final int ZONE_ADDRESS = 0;
    static final int ZONE_CATEGORY = 1;
    static final int ZONE_EPISODE = 2;
    static final int ZONE_RANGE = 3;
    static final int ZONE_ACTION = 4;
    static final int ZONE_RELATED = 5;

    /** 豆瓣横版封面贴在右上角，16:9；左缘和下缘渐隐进黑底。 */
    private static final int ART_LEFT = 420;
    /** 底部不再放源列表，整块资料往下压，选集行贴近底边。 */
    private static final int TITLE_TOP = 490;
    private static final int ART_WIDTH = DesignScaleLayout.DESIGN_WIDTH - ART_LEFT;
    private static final int ART_HEIGHT = ART_WIDTH * 9 / 16;
    private static final int ART_FADE_LEFT = 600;
    private static final int ART_FADE_BOTTOM = 420;

    private final FrameLayout window;
    private final FrameLayout backdropHost;
    private final ImageView backdrop;
    private final View playShade;
    private final TextView windowLabel;
    private final LoadPanel loadPanel;
    private final FrameLayout chromeHost;
    private final TextView titleView;
    private final TextView countView;
    private final TextView metaView;
    private final TextView actorView;
    private final TextView playButton;
    private final TextView followButton;
    private final TextView sourceButton;
    private final LoadingSpinner sourceSpin;
    /** CCHub 只管影片资料：面板里只选分类，具体哪一条交给 VVPlay 在这个分类里找。 */
    final boolean categoryOnly;
    private final TextView orderTitle;
    final SourceList list;
    final EpisodeStrip strip;
    final RelatedStrip related;
    private final PlaybackTransport transport;
    private boolean chromeOn = true;
    /** 推荐海报上移时，介绍和按钮跟着走的像素。 */
    private float relatedLiftY;
    private boolean started;
    private boolean followed;
    private String filmTitle = "";
    private String filmYear = "";
    private String filmArea = "";
    private String filmDirector = "";
    private String filmActor = "";
    /** 豆瓣 episodes_count，没查到或是电影就是 0。卡片自带的集数文字不算。 */
    private int doubanCount;
    /** {@link FilmCatalog} 的电影 / 电视剧 / 综艺；豆瓣还没回来是 -1。 */
    private int filmKind = -1;
    /** 卡片自己写着「N 集」时，豆瓣回来之前先按剧集处理。 */
    private boolean seriesHint;
    /** 豆瓣「去哪儿看」扫描结果；与 VVPlay lines 独立。 */
    private DoubanArt.WatchSource[] watchSources = new DoubanArt.WatchSource[0];
    /** 「去哪儿看」是否已扫完（成功或失败都算完）。 */
    private boolean watchDone;
    /** 豆瓣扫完后要立刻跑的任务（通常是 VVPlay lines）；未排队时为 null。 */
    private Runnable afterWatchScan;
    /** 用户在侧栏选定的「去哪儿看」下标，没选是 -1。 */
    private int chosenWatch = -1;
    private LauncherContent.Card filmCard;
    int actionFocus;
    /** 详情页写入追更后通知首页重载追更栏。 */
    private Runnable followWatch;
    private RelatedPick relatedPick;
    private final Runnable hideChromeLater = new Runnable() {
        @Override
        public void run() {
            hideChrome();
        }
    };

    private SourceCatalog.PlayLine[] lines = new SourceCatalog.PlayLine[0];
    private boolean starPulse;
    private boolean playPulse;
    private int selected;
    private int zone = ZONE_ADDRESS;
    private boolean done;
    private boolean moved;
    private boolean fullscreen;
    private String playingId = "";

    interface GroupWatch {
        void onGroup(int group);
    }

    interface RelatedPick {
        void onPick(LauncherContent.Card card);
    }

    PlayPicker(Context context, Typeface regular, Typeface medium) {
        super(context);
        setClipChildren(false);
        setBackground(new PickerStyle.PlayGround());

        categoryOnly = !PlayerApp.PACKAGE.equals(context.getPackageName());
        list = new SourceList(this, context, regular, medium);

        window = new FrameLayout(context);
        window.setBackgroundColor(Color.BLACK);
        window.setClipChildren(true);
        addView(window, PickerStyle.params(0, 0, DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        backdropHost = new FrameLayout(context);
        backdropHost.setVisibility(GONE);
        // 横图和两侧渐隐合成一层，扫源转圈时不必把底图再拆开画。
        backdropHost.setLayerType(LAYER_TYPE_HARDWARE, null);
        addView(backdropHost, PickerStyle.params(ART_LEFT, 0, ART_WIDTH, ART_HEIGHT));
        backdrop = new ImageView(context);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdropHost.addView(backdrop, new LayoutParams(ART_WIDTH, ART_HEIGHT));
        View fromLeft = ShadeView.leftRight(context, 0xFF000000, 0xB3000000, 0x40000000, 0x00000000);
        backdropHost.addView(fromLeft, new LayoutParams(ART_FADE_LEFT, ART_HEIGHT));
        View fromBottom = ShadeView.topBottom(context, 0x00000000, 0x40000000, 0xB3000000, 0xFF000000);
        backdropHost.addView(fromBottom, PickerStyle.params(0, ART_HEIGHT - ART_FADE_BOTTOM, ART_WIDTH, ART_FADE_BOTTOM));
        windowLabel = PickerStyle.text(context, "", 28, regular, Color.WHITE);
        windowLabel.setSingleLine(false);
        windowLabel.setMaxLines(8);
        windowLabel.setEllipsize(null);
        windowLabel.setGravity(Gravity.CENTER);
        windowLabel.setPadding(28, 24, 28, 24);
        windowLabel.setLineSpacing(12f, 1f);
        windowLabel.setVisibility(GONE);
        addView(windowLabel, PickerStyle.params(780, 160, 1000, 400));
        loadPanel = new LoadPanel(context, regular, medium);
        loadPanel.setVisibility(GONE);
        addView(loadPanel, PickerStyle.params(720, 400, 480, 248));

        chromeHost = new FrameLayout(context);
        chromeHost.setClipChildren(true);
        addView(chromeHost, new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        playShade = ShadeView.leftRight(context, 0xE6000000, 0xA6000000, 0x40000000, 0x00000000);
        playShade.setVisibility(GONE);
        chromeHost.addView(playShade, PickerStyle.params(0, 0, 1280, DesignScaleLayout.DESIGN_HEIGHT));
        TextView back = PickerStyle.text(context, "←", 26, regular, Color.WHITE);
        back.setGravity(Gravity.CENTER);
        chromeHost.addView(back, PickerStyle.params(60, 56, 40, 40));
        titleView = PickerStyle.text(context, "", 56, medium, Color.WHITE);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setLayerType(LAYER_TYPE_HARDWARE, null);
        chromeHost.addView(titleView, PickerStyle.params(70, TITLE_TOP, 900, 72));
        countView = PickerStyle.text(context, "", 22, regular, 0xFFCCCCCC);
        countView.setGravity(Gravity.CENTER_VERTICAL);
        countView.setLayerType(LAYER_TYPE_HARDWARE, null);
        chromeHost.addView(countView, PickerStyle.params(70, TITLE_TOP + 30, 160, 32));
        metaView = PickerStyle.text(context, "", 22, regular, 0xFFCCCCCC);
        metaView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        metaView.setLayerType(LAYER_TYPE_HARDWARE, null);
        chromeHost.addView(metaView, PickerStyle.params(70, TITLE_TOP + 104, 1000, 28));
        actorView = PickerStyle.text(context, "", 22, regular, 0xFFCCCCCC);
        actorView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        actorView.setLayerType(LAYER_TYPE_HARDWARE, null);
        chromeHost.addView(actorView, PickerStyle.params(70, TITLE_TOP + 160, 1000, 28));
        playButton = actionButton(context, "", 22, medium);
        chromeHost.addView(playButton, PickerStyle.params(70, TITLE_TOP + 231, 168, 112));
        followButton = actionButton(context, "", 22, medium);
        chromeHost.addView(followButton, PickerStyle.params(254, TITLE_TOP + 231, 168, 112));
        sourceButton = actionButton(context, "", 22, medium);
        chromeHost.addView(sourceButton, PickerStyle.params(438, TITLE_TOP + 231, 168, 112));
        sourceSpin = new LoadingSpinner(context, ActionIcon.SIZE, Math.max(2f, ActionIcon.SIZE * 0.1f));
        sourceSpin.setLayerType(LAYER_TYPE_HARDWARE, null);
        sourceSpin.setVisibility(GONE);
        chromeHost.addView(sourceSpin, PickerStyle.params(
                438 + (168 - ActionIcon.SIZE) / 2, TITLE_TOP + 231 + 24, ActionIcon.SIZE, ActionIcon.SIZE));
        orderTitle = PickerStyle.text(context, Text.of(context, R.string.detail_episodes), 26, medium, Color.WHITE);
        orderTitle.setGravity(Gravity.CENTER_VERTICAL);
        chromeHost.addView(orderTitle, PickerStyle.params(70, EpisodeStrip.HEAD_TOP, 90, 48));

        strip = new EpisodeStrip(this, context, chromeHost, regular);
        related = new RelatedStrip(this, context, chromeHost, regular, medium);

        transport = new PlaybackTransport(this, window, regular);
        addView(transport.view(), new LayoutParams(DesignScaleLayout.DESIGN_WIDTH, DesignScaleLayout.DESIGN_HEIGHT));
        // A source script injects its own "弹幕" button into this page when an episode starts.
        PickerStyle.dropForeignText(this);
        PickerStyle.dropForeignText(window);
        PickerStyle.dropForeignText(chromeHost);
        bind();
    }

    View window() {
        return window;
    }

    SourceCatalog.PlayLine[] lines() {
        return lines;
    }

    String filmTitle() {
        return filmTitle;
    }

    /** 海报点进来的资料。年份、地区、导演、演员和海报都画在详情页上。 */
    void showFilm(LauncherContent.Card card) {
        filmCard = card;
        followed = card != null && PlayFollow.has(getContext(), card.id);
        filmYear = card == null || card.year == null ? "" : card.year;
        filmArea = card == null || card.area == null ? "" : card.area;
        filmDirector = card == null || card.director == null ? "" : card.director;
        filmActor = card == null || card.actor == null ? "" : card.actor;
        doubanCount = 0;
        filmKind = -1;
        seriesHint = card != null && card.episodes != null && card.episodes.contains("集");
        related.reset();
        watchSources = new DoubanArt.WatchSource[0];
        watchDone = false;
        afterWatchScan = null;
        chosenWatch = -1;
        backdrop.setImageDrawable(null);
        backdropHost.setVisibility(GONE);
        bind();
        loadDouban(card);
        loadLandscape(card);
    }

    /**
     * 豆瓣「去哪儿看」扫完后再跑 {@code next}。非 CCHub、或已经扫完时立刻执行。
     * 换片 / reset 会清掉未跑的排队。
     */
    void runAfterWatchScan(Runnable next) {
        if (next == null) {
            return;
        }
        if (!categoryOnly || watchDone) {
            next.run();
            return;
        }
        afterWatchScan = next;
    }

    private void fireAfterWatchScan() {
        Runnable next = afterWatchScan;
        afterWatchScan = null;
        if (next != null) {
            next.run();
        }
    }

    private static String doubanSubject(LauncherContent.Card card) {
        String id = card == null || card.id == null ? "" : card.id.trim();
        if (id.startsWith("nextv:")) {
            id = id.substring("nextv:".length());
        }
        return FilmMatcher.doubanOf(id);
    }

    /** 底图取豆瓣横版封面：有编号按编号取，没有按片名年份查；都取不到才用卡片自己的图。 */
    private void loadLandscape(final LauncherContent.Card card) {
        if (card == null || started) {
            return;
        }
        final String subject = doubanSubject(card);
        final String title = card.title == null ? "" : card.title;
        final String year = card.year == null ? "" : card.year;
        Tasks.io("detail-landscape", new Runnable() {
            @Override
            public void run() {
                String[] urls = subject.length() > 0
                        ? DoubanArt.landscapePosters(getContext(), "msearch:" + subject)
                        : DoubanArt.landscapeForTitle(getContext(), title, year);
                final String url = urls != null && urls.length > 0 ? urls[0] : "";
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (filmCard == card && !started) {
                            showArt(url.length() > 0 ? url : (card.picture == null ? "" : card.picture));
                        }
                    }
                });
            }
        });
    }

    private void showArt(String picture) {
        if (picture.length() == 0) {
            return;
        }
        if (picture.startsWith("/")) {
            Bitmap bitmap = BitmapFactory.decodeFile(picture);
            if (bitmap == null) {
                return;
            }
            backdrop.setImageBitmap(bitmap);
            backdropHost.setVisibility(VISIBLE);
            return;
        }
        backdropHost.setVisibility(VISIBLE);
        PosterLoader.loadBackdrop(backdrop, picture, new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    /**
     * 集数只认豆瓣：有编号按编号查，没有按片名年份找到条目再查。
     * 年份、地区、导演、演员顺带补齐，已有的不覆盖。
     * 同一次详情 JSON 顺带扫「去哪儿看」，不再多打请求。
     */
    private void loadDouban(final LauncherContent.Card card) {
        if (card == null) {
            watchDone = true;
            list.applyDefaultSource();
            fireAfterWatchScan();
            return;
        }
        final String known = doubanSubject(card);
        final String title = card.title == null ? "" : card.title;
        final String year = card.year == null ? "" : card.year;
        Tasks.io("detail-douban", new Runnable() {
            @Override
            public void run() {
                String subject = known.length() > 0 ? known : DoubanArt.subjectForTitle(title, year);
                final DoubanArt.SubjectDetail detail = subject.length() == 0
                        ? null : DoubanArt.fetchSubject("msearch:" + subject);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (filmCard != card) {
                            return;
                        }
                        watchDone = true;
                        if (detail != null) {
                            filmKind = detail.kind;
                        }
                        if (detail != null && detail.card != null) {
                            LauncherContent.Card info = detail.card;
                            filmYear = orElse(filmYear, info.year);
                            filmArea = orElse(filmArea, info.area);
                            filmDirector = orElse(filmDirector, info.director);
                            filmActor = orElse(filmActor, info.actor);
                            doubanCount = moviePage() ? 0 : leadingNumber(info.episodes);
                        }
                        if (moviePage()) {
                            loadRelated(card, subject);
                        }
                        watchSources = detail == null ? new DoubanArt.WatchSource[0] : detail.watches;
                        if (chosenWatch >= watchSources.length) {
                            chosenWatch = -1;
                        }
                        // 默认源跟用户排好的优先级走，第一项就是打开详情后的默认选择。
                        list.applyDefaultSource();
                        Notice.info(Notice.ART, "watch sources " + watchSources.length
                                + (chosenWatch >= 0 && watchSources.length > 0
                                ? " default=" + watchSources[chosenWatch].title : "")
                                + (title.length() == 0 ? "" : " " + title));
                        bind();
                        // 豆瓣很快结束；完成后立刻放行 VVPlay lines，侧栏/按钮继续反映扫源进度。
                        fireAfterWatchScan();
                    }
                });
            }
        });
    }

    /** 电影详情页底部的豆瓣推荐。失败或没有编号时保持空列表。 */
    private void loadRelated(final LauncherContent.Card card, final String subject) {
        if (subject == null || subject.length() == 0) {
            return;
        }
        Tasks.io("detail-related", new Runnable() {
            @Override
            public void run() {
                final LauncherContent.Card[] cards = DoubanArt.recommendations(subject, 10);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (filmCard != card || !moviePage()) {
                            return;
                        }
                        related.setCards(cards);
                        bind();
                    }
                });
                if (cards.length == 0) {
                    return;
                }
                final LauncherContent.Card[] scored = DoubanArt.fillRelatedScores(cards);
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (filmCard != card || !moviePage()) {
                            return;
                        }
                        related.setCards(scored);
                        bind();
                    }
                });
            }
        });
    }

    DoubanArt.WatchSource[] watchSources() {
        return watchSources;
    }

    boolean watchDone() {
        return watchDone;
    }

    int chosenWatch() {
        return chosenWatch;
    }

    void chooseWatch(int index) {
        if (index < 0 || index >= watchSources.length) {
            chosenWatch = -1;
            return;
        }
        chosenWatch = index;
    }

    DoubanArt.WatchSource chosenWatchSource() {
        if (chosenWatch < 0 || chosenWatch >= watchSources.length) {
            return null;
        }
        return watchSources[chosenWatch];
    }

    /**
     * 用记下的「去哪儿看」按当前选集跳转对应电视 App。
     * 分集 ID 需拉平台列表，故在后台打开；立刻返回 true 表示已接手（避免主线程卡顿）。
     */
    boolean openChosenWatch() {
        if (chosenWatch < 0 && watchSources.length > 0) {
            chosenWatch = 0;
        }
        final DoubanArt.WatchSource source = chosenWatchSource();
        if (source == null) {
            return false;
        }
        final Context context = getContext();
        final int episode = strip.episode;
        final String title = source.title == null || source.title.length() == 0 ? "该平台" : source.title;
        Tasks.io("watch-open", new Runnable() {
            @Override
            public void run() {
                final boolean ok = DoubanWatchOpen.open(context, source, episode);
                if (ok) {
                    return;
                }
                Tasks.main(new Runnable() {
                    @Override
                    public void run() {
                        String message = Text.of(context, R.string.watch_open_failed, title);
                        setMessage(message);
                        Notice.brief(context, message);
                    }
                });
            }
        });
        return true;
    }

    boolean hasWatchSources() {
        return watchSources.length > 0;
    }

    boolean watchScanDone() {
        return watchDone;
    }

    boolean playLinesDone() {
        return done;
    }

    boolean hasNetworkSources() {
        return list.hasNetworkSources();
    }

    boolean preferNetworkSource() {
        return list.preferNetwork();
    }

    PlayHistory.Source preferredNetworkLine() {
        return list.preferredNetworkLine();
    }

    private static String orElse(String current, String fallback) {
        return current.length() > 0 || fallback == null ? current : fallback.trim();
    }

    private static TextView actionButton(Context context, String label, int size, Typeface face) {
        TextView view = PickerStyle.text(context, label, size, face, Color.WHITE);
        view.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        view.setPadding(8, 24, 8, 0);
        view.setCompoundDrawablePadding(16);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setLayerType(LAYER_TYPE_HARDWARE, null);
        return view;
    }

    boolean isDone() {
        return done;
    }

    int zone() {
        return zone;
    }

    void enterZone(int next) {
        zone = next;
    }

    /**
     * 返回键先回到播放按钮：推荐列表、收藏/追更、来源都先退到这里。
     * 已经在播放按钮上则返回 false，交给外层关掉详情页。
     */
    boolean retreatToPlay() {
        if (list.panelOpen) {
            return false;
        }
        if (zone == ZONE_RELATED || (zone == ZONE_ACTION && actionFocus != 0)) {
            zone = ZONE_ACTION;
            actionFocus = 0;
            bindFocus();
            return true;
        }
        return false;
    }

    int selected() {
        return selected;
    }

    void select(int index) {
        selected = index;
    }

    boolean moved() {
        return moved;
    }

    void markMoved() {
        moved = true;
    }

    void openForChoice() {
        list.openForChoice();
        showChrome();
        bind();
    }

    void reset(String title) {
        lines = new SourceCatalog.PlayLine[0];
        selected = 0;
        zone = ZONE_EPISODE;
        done = false;
        moved = false;
        playingId = "";
        filmTitle = title == null ? "" : title;
        started = false;
        followed = false;
        filmCard = null;
        filmYear = "";
        filmArea = "";
        filmDirector = "";
        filmActor = "";
        doubanCount = 0;
        filmKind = -1;
        seriesHint = false;
        watchSources = new DoubanArt.WatchSource[0];
        watchDone = false;
        afterWatchScan = null;
        chosenWatch = -1;
        actionFocus = 0;
        backdrop.setImageDrawable(null);
        backdropHost.setVisibility(GONE);
        titleView.setText(filmTitle);
        strip.reset();
        related.reset();
        list.reset();
        setFullscreen(true);
        setMessage("");
        hideChrome();
        transport.hideTransport();
    }

    void setLines(SourceCatalog.PlayLine[] next, boolean finished) {
        String kept = current() == null ? "" : current().name;
        String keptUrl = current() == null || current().episodes.length == 0 ? "" : current().episodes[0].url;
        int keptGroup = current() == null ? list.committedGroup() : current().group;
        int keptEpisode = strip.episode;
        // 扫源增量刷新时保留焦点，新源只在尾部追加，不把光标打回第一行。
        int keptCursor = list.cursor;
        int keptScroll = list.scroll;
        boolean keepFocus = list.panelOpen || moved || list.showingWatches();
        lines = next == null ? new SourceCatalog.PlayLine[0] : next;
        done = finished;
        if (finished && !moved && list.buildRows(list.tab).length == 0) {
            int[] order = {PickerStyle.TAB_DIRECT, PickerStyle.TAB_QUARK, PickerStyle.TAB_BAIDU, PickerStyle.TAB_XUNLEI};
            for (int i = 0; i < order.length; i++) {
                if (list.buildRows(order[i]).length > 0) {
                    list.tab = order[i];
                    break;
                }
            }
        }
        int tab = list.tab;
        list.rows = list.buildRows(tab);
        SourceList.Row[] rows = list.rows;
        selected = 0;
        strip.episode = keptEpisode;
        for (int i = 0; i < rows.length; i++) {
            SourceList.Row row = rows[i];
            if (row.line < 0 || row.line >= lines.length) {
                continue;
            }
            SourceCatalog.PlayLine line = lines[row.line];
            if (!SourceList.sameLine(line, keptGroup, kept, "", keptUrl)) {
                continue;
            }
            if (PickerStyle.fileTab(tab) && row.episode != keptEpisode) {
                continue;
            }
            selected = i;
            strip.episode = PickerStyle.fileTab(tab) ? row.episode
                    : doubanEpisodes() > 0 ? keptEpisode : EpisodeStrip.lineEpisode(line, keptEpisode);
            break;
        }
        if (selected >= rows.length) {
            selected = Math.max(0, rows.length - 1);
        }
        int maxIndex = list.showingWatches()
                ? Math.max(0, list.dockRowCount() - 1)
                : Math.max(0, rows.length - 1);
        if (keepFocus) {
            list.cursor = Math.min(Math.max(0, keptCursor), maxIndex);
            list.scroll = keptScroll;
        } else {
            list.cursor = Math.min(selected, maxIndex);
            list.chip = list.tab + 1;
        }
        list.keepAddressVisible();
        strip.keepEpisodeVisible();
        bind();
    }

    void focusLine(SourceCatalog.PlayLine line) {
        if (line == null) {
            return;
        }
        list.tab = PickerStyle.tabForGroup(line.group);
        int tab = list.tab;
        moved = true;
        list.rows = list.buildRows(tab);
        SourceList.Row[] rows = list.rows;
        String url = line.episodes.length == 0 ? "" : line.episodes[0].url;
        selected = 0;
        strip.episode = 0;
        for (int i = 0; i < rows.length; i++) {
            SourceList.Row row = rows[i];
            if (row.line < 0 || row.line >= lines.length) {
                continue;
            }
            if (!SourceList.sameLine(lines[row.line], line.group, line.name, line.flag, url)) {
                continue;
            }
            if (PickerStyle.fileTab(tab) && row.episode != 0) {
                continue;
            }
            selected = i;
            break;
        }
        list.cursor = selected;
        strip.episodeScroll = 0;
        list.scroll = 0;
        zone = ZONE_EPISODE;
        list.keepAddressVisible();
        bind();
    }

    int episodeIndex() {
        return strip.episode;
    }

    int playingEpisodeIndex() {
        Located located = locatePlaying();
        return located == null ? -1 : located.index;
    }

    String playingEpisodeName() {
        Located located = locatePlaying();
        if (located == null || located.episode.name == null) {
            return "";
        }
        return located.episode.name;
    }

    private Located locatePlaying() {
        if (playingId.length() == 0) {
            return null;
        }
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (line == null) {
                continue;
            }
            for (int e = 0; e < line.episodes.length; e++) {
                SourceCatalog.Episode item = line.episodes[e];
                if (item != null && playingId.equals(idOf(item))) {
                    return new Located(e, item);
                }
            }
        }
        return null;
    }

    private static final class Located {
        final int index;
        final SourceCatalog.Episode episode;

        Located(int index, SourceCatalog.Episode episode) {
            this.index = index;
            this.episode = episode;
        }
    }

    void focusEpisode(int index) {
        int count = strip.episodeCount();
        strip.episode = count <= 0 ? Math.max(0, index) : Math.max(0, Math.min(count - 1, index));
        if (PickerStyle.fileTab(list.tab)) {
            SourceCatalog.PlayLine line = selection();
            SourceList.Row[] rows = list.rows;
            for (int i = 0; i < rows.length; i++) {
                SourceList.Row row = rows[i];
                if (row.line >= 0 && row.line < lines.length && lines[row.line] == line && row.episode == strip.episode) {
                    selected = i;
                    list.cursor = i;
                    break;
                }
            }
        }
        zone = ZONE_EPISODE;
        strip.keepEpisodeVisible();
        bind();
    }

    void setMessage(String message) {
        if (message == null || message.length() == 0 || "播放窗口".equals(message)) {
            windowLabel.setVisibility(GONE);
            loadPanel.hide();
            return;
        }
        if (message.startsWith("正在")) {
            windowLabel.setVisibility(GONE);
            loadPanel.show(message);
            loadPanel.bringToFront();
            return;
        }
        loadPanel.hide();
        windowLabel.setText(message);
        windowLabel.setVisibility(VISIBLE);
        windowLabel.bringToFront();
    }

    void notePlaying(SourceCatalog.Episode item) {
        playingId = item == null ? "" : idOf(item);
        if (SourceCatalog.externalPlayer(getContext())) {
            bind();
            return;
        }
        started = true;
        backdropHost.setVisibility(GONE);
        bind();
        if (chromeOn) {
            removeCallbacks(hideChromeLater);
            postDelayed(hideChromeLater, CHROME_MS);
        } else {
            transport.showForNewEpisode();
        }
    }

    void clearPlaying() {
        playingId = "";
        windowLabel.setVisibility(GONE);
        loadPanel.hide();
    }

    boolean isPlaying(SourceCatalog.Episode item) {
        return item != null && playingId.length() > 0 && playingId.equals(idOf(item));
    }

    boolean playingEpisode(SourceCatalog.PlayLine line, int original) {
        if (line == null || playingId.length() == 0 || original < 0 || original >= line.episodes.length) {
            return false;
        }
        return playingId.equals(idOf(line.episodes[original]));
    }

    boolean fullscreen() {
        return fullscreen;
    }

    /** The video window always fills the design canvas; the flag only records what the caller asked for. */
    void setFullscreen(boolean on) {
        fullscreen = on;
        LayoutParams lp = (LayoutParams) window.getLayoutParams();
        lp.leftMargin = 0;
        lp.topMargin = 0;
        lp.width = DesignScaleLayout.DESIGN_WIDTH;
        lp.height = DesignScaleLayout.DESIGN_HEIGHT;
        window.setLayoutParams(lp);
        chromeHost.bringToFront();
        raiseStatus();
    }

    /** 源还在检索。CCHub：豆瓣未完或 VVPlay 未完都算在扫；播放器侧只看 VVPlay lines。 */
    boolean loading() {
        return categoryOnly
                ? (!watchDone || (SourceCatalog.externalPlayer(getContext()) && !done))
                : !done;
    }

    boolean chromeVisible() {
        return chromeOn;
    }

    void showChrome() {
        transport.hideTransport();
        chromeOn = true;
        chromeHost.setVisibility(VISIBLE);
        removeCallbacks(hideChromeLater);
        if (started && !SourceCatalog.externalPlayer(getContext())) {
            postDelayed(hideChromeLater, CHROME_MS);
        }
        bind();
    }

    void hideChrome() {
        chromeOn = false;
        chromeHost.setVisibility(GONE);
        removeCallbacks(hideChromeLater);
        list.applyListVisibility();
    }

    /** While the list is open: no transport, no chrome, and the video window goes behind the list. */
    void lowerChrome() {
        transport.hideTransport();
        chromeHost.setVisibility(GONE);
        window.bringToFront();
        raiseStatus();
    }

    /** 出画前的说明要压在画面和菜单上面，避免黑屏时被盖住。 */
    private void raiseStatus() {
        if (windowLabel.getVisibility() == VISIBLE) {
            windowLabel.bringToFront();
        }
        if (loadPanel.getVisibility() == VISIBLE) {
            loadPanel.bringToFront();
        }
    }

    void seekBy(int direction, int repeat) {
        transport.seekBy(direction, repeat);
    }

    void togglePlayback() {
        transport.togglePlayback();
    }

    void hidePlaybackBar() {
        transport.hideTransport();
    }

    SourceCatalog.PlayLine selection() {
        SourceList.Row[] rows = list.rows;
        if (selected < 0 || selected >= rows.length) {
            return null;
        }
        int index = rows[selected].line;
        if (index < 0 || index >= lines.length) {
            return null;
        }
        return lines[index];
    }

    SourceCatalog.Episode playEpisode() {
        SourceCatalog.PlayLine line = selection();
        int episode = strip.episode;
        if (line == null || episode < 0 || episode >= line.episodes.length) {
            return null;
        }
        return line.episodes[episode];
    }

    /**
     * 确认键。返回 false 表示「播放当前选中的线路和这一集」：播放按钮、选集都走这里。
     * 「播放源选择」面板里确认只记下线路；追更、倒序、分段各管各的。
     */
    boolean confirm() {
        playPulse = false;
        showChrome();
        if (list.panelOpen) {
            list.panelConfirm();
            bind();
            return true;
        }
        if (zone == ZONE_RELATED) {
            LauncherContent.Card card = related.focused();
            if (card != null && relatedPick != null) {
                relatedPick.onPick(card);
            }
            return true;
        }
        if (zone == ZONE_ACTION) {
            if (actionFocus == 1) {
                addFollow();
                return true;
            }
            if (actionFocus == 2) {
                // 扫源中也可以打开面板看已出源；无源且未在扫时才忽略。
                if (list.hasSources() || sourceScanning()) {
                    list.openPanel();
                    bind();
                }
                return true;
            }
            playPulse = true;
            return false;
        }
        if (zone == ZONE_RANGE) {
            strip.snapToPage(strip.rangeFocus);
            zone = ZONE_EPISODE;
            bind();
            return true;
        }
        if (zone == ZONE_EPISODE && strip.orderFocus) {
            strip.toggleOrder();
            bind();
            return true;
        }
        if (zone == ZONE_EPISODE) {
            playPulse = true;
            return false;
        }
        return true;
    }

    boolean closePanel() {
        if (!list.closePanel()) {
            return false;
        }
        bind();
        return true;
    }

    boolean sourceChosen() {
        return list.chosen;
    }

    /** 面板里选定的分类（LineGroup），没选过是 -1。 */
    int sourceGroup() {
        return list.chosenGroup();
    }

    boolean takeStar() {
        if (!starPulse) {
            return false;
        }
        starPulse = false;
        return true;
    }

    boolean sourcesOpen() {
        return list.listing;
    }

    boolean takeListOpened() {
        return list.takeListOpened();
    }

    boolean takePlayRequest() {
        boolean wanted = playPulse;
        playPulse = false;
        return wanted;
    }

    boolean takeSourceSwitch() {
        return list.takeSourceSwitch();
    }

    void noteSourceConnected() {
        list.noteSourceConnected();
    }

    int listedGroup() {
        return list.listedGroup();
    }

    /** 网盘线路在当前网络下拉不到数据时，把列表切回直连分组，让用户有路可走。返回是否真的切了。 */
    boolean showDirectGroup() {
        return list.showDirectGroup();
    }

    boolean needsQuark() {
        return list.needsQuark();
    }

    String title() {
        return filmTitle;
    }

    void reloadSaved() {
        list.reloadSaved();
    }

    void noteSourceFailed(boolean playbackStopped) {
        list.noteSourceFailed(playbackStopped);
    }

    boolean closeSources() {
        return list.closeSources();
    }

    void setGroupWatch(GroupWatch watch) {
        list.setGroupWatch(watch);
    }

    void setFollowWatch(Runnable watch) {
        followWatch = watch;
    }

    void setRelatedPick(RelatedPick pick) {
        relatedPick = pick;
    }

    /** 推荐海报上移时，影片介绍和播放按钮一起上移，避免被海报盖住。 */
    void applyRelatedLift(float liftPx) {
        if (relatedLiftY == liftPx) {
            return;
        }
        relatedLiftY = liftPx;
        float y = -liftPx;
        titleView.setTranslationY(y);
        countView.setTranslationY(y);
        metaView.setTranslationY(y);
        actorView.setTranslationY(y);
        playButton.setTranslationY(y);
        followButton.setTranslationY(y);
        sourceButton.setTranslationY(y);
        sourceSpin.setTranslationY(y);
    }

    /** 电影详情页：没有选集，底部改成豆瓣推荐。 */
    boolean moviePage() {
        if (filmKind == FilmCatalog.MOVIE) {
            return true;
        }
        if (filmKind == FilmCatalog.SERIES || filmKind == FilmCatalog.VARIETY) {
            return false;
        }
        return !seriesHint;
    }

    /** 电影页没有选集，焦点不能停在已经藏起来的集数行上。 */
    private void clampMovieZone() {
        if (moviePage() && (zone == ZONE_EPISODE || zone == ZONE_RANGE)) {
            zone = ZONE_ACTION;
            actionFocus = 0;
        } else if (!moviePage() && zone == ZONE_RELATED) {
            zone = ZONE_EPISODE;
        }
    }

    void move(int keyCode) {
        if (!chromeOn) {
            showChrome();
        }
        list.move(keyCode);
    }

    /** Re-render every block from the shared state. Cheap enough to run on each key press. */
    void bind() {
        clampMovieZone();
        strip.clampRangeFocus();
        bindDetail();
        list.bind();
        strip.bind();
        related.bind();
        list.applyListVisibility();
        if (chromeOn) {
            chromeHost.bringToFront();
            list.lift();
            raiseStatus();
        }
    }

    /** 换集或换焦点时只改按钮和选集，标题和片源列表保持不动。 */
    void bindFocus() {
        clampMovieZone();
        strip.clampRangeFocus();
        bindPlayLabel();
        bindFollowLabel();
        styleAction(playButton, ActionIcon.PLAY, true, zone == ZONE_ACTION && actionFocus == 0);
        styleAction(followButton, followed ? ActionIcon.DONE : ActionIcon.ADD, followed,
                zone == ZONE_ACTION && actionFocus == 1);
        if (sourceButton.getVisibility() == VISIBLE) {
            boolean sourceFocused = zone == ZONE_ACTION && actionFocus == 2;
            styleSourceAction(sourceFocused);
            if (categoryOnly && preferNetworkSource()) {
                sourceButton.setTextColor(vvplayInk(sourceButton.getCurrentTextColor() == PickerStyle.FOCUS_TEXT));
            }
        }
        strip.bind();
        related.syncFocus();
        if (list.panelOpen) {
            list.bind();
            list.applyListVisibility();
        }
    }

    private void bindFollowLabel() {
        if (moviePage()) {
            followButton.setText(followed ? R.string.detail_favorited : R.string.detail_favorite);
        } else {
            followButton.setText(followed ? R.string.detail_followed : R.string.detail_follow);
        }
    }

    private void bindPlayLabel() {
        int number = strip.episodeCount() == 0 ? 1 : strip.episode + 1;
        String play = !moviePage() && strip.episodeCount() > 0
                ? Text.of(getContext(), R.string.detail_play_episode, Integer.valueOf(number))
                : Text.of(getContext(), R.string.detail_play);
        if (!play.contentEquals(playButton.getText())) {
            playButton.setText(play);
        }
    }

    private void bindDetail() {
        playShade.setVisibility(started ? VISIBLE : GONE);
        if (!filmTitle.contentEquals(titleView.getText())) {
            titleView.setText(filmTitle);
        }
        int total = moviePage() ? 0 : episodeTotal();
        orderTitle.setVisibility(moviePage() ? GONE : VISIBLE);
        if (total > 0) {
            String countText = total + " 集";
            if (!countText.contentEquals(countView.getText())) {
                countView.setText(countText);
            }
            countView.setVisibility(VISIBLE);
            titleView.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(72, View.MeasureSpec.EXACTLY));
            FrameLayout.LayoutParams title = (FrameLayout.LayoutParams) titleView.getLayoutParams();
            int titleWidth = Math.max(48, Math.min(860, titleView.getMeasuredWidth()));
            if (title.width != titleWidth) {
                title.width = titleWidth;
                titleView.setLayoutParams(title);
            }
            FrameLayout.LayoutParams count = (FrameLayout.LayoutParams) countView.getLayoutParams();
            int countLeft = 70 + title.width + 18;
            if (count.leftMargin != countLeft) {
                count.leftMargin = countLeft;
                countView.setLayoutParams(count);
            }
        } else {
            countView.setVisibility(GONE);
            FrameLayout.LayoutParams title = (FrameLayout.LayoutParams) titleView.getLayoutParams();
            if (title.width != 980) {
                title.width = 980;
                titleView.setLayoutParams(title);
            }
        }
        String meta = metaLine();
        if (!meta.contentEquals(metaView.getText())) {
            metaView.setText(meta);
        }
        String actors = filmActor.length() == 0 ? "" : Text.of(getContext(), R.string.detail_actors, filmActor);
        if (!actors.contentEquals(actorView.getText())) {
            actorView.setText(actors);
        }
        bindPlayLabel();
        bindFollowLabel();
        DoubanArt.WatchSource picked = chosenWatchSource();
        if (categoryOnly && preferNetworkSource()) {
            sourceButton.setText(R.string.source_vvplay);
        } else if (categoryOnly && picked != null && picked.title.length() > 0) {
            sourceButton.setText(picked.title);
        } else {
            sourceButton.setText(R.string.detail_source_pick);
        }
        boolean sources = list.hasSources();
        boolean scanning = sourceScanning();
        if (!sources && !scanning && actionFocus == 2) {
            actionFocus = 1;
        }
        // 扫源中也露出按钮；扫源进度用 VVPLAY 文字颜色表示，图标不再转圈。
        boolean showSource = categoryOnly || sources || scanning;
        boolean sourceFocused = zone == ZONE_ACTION && actionFocus == 2;
        sourceButton.setVisibility(showSource ? VISIBLE : GONE);
        if (showSource) {
            styleSourceAction(sourceFocused);
            if (categoryOnly && preferNetworkSource()) {
                sourceButton.setTextColor(vvplayInk(sourceFocused && sourceButton.getCurrentTextColor() == PickerStyle.FOCUS_TEXT));
            }
        } else {
            stopSourceSpin();
        }
        styleAction(playButton, ActionIcon.PLAY, true, zone == ZONE_ACTION && actionFocus == 0);
        styleAction(followButton, followed ? ActionIcon.DONE : ActionIcon.ADD, followed,
                zone == ZONE_ACTION && actionFocus == 1);
    }

    private int vvplayInk(boolean onWhite) {
        boolean found = hasNetworkSources();
        if (playLinesDone() && found) {
            return onWhite ? 0xFF1B7A45 : 0xFF3DDC97;
        }
        if (found) {
            return onWhite ? 0xFF1565C0 : 0xFF5BA3FF;
        }
        return onWhite ? PickerStyle.FOCUS_TEXT : Color.WHITE;
    }

    boolean sourcePanelOpen() {
        return list.panelOpen();
    }

    private void styleSourceAction(boolean focused) {
        stopSourceSpin();
        PickerStyle.paint(sourceButton, false, focused);
        Drawable icon = categoryOnly ? currentSourceIcon() : null;
        if (icon != null) {
            sourceButton.setCompoundDrawables(null, icon, null, null);
        } else {
            styleAction(sourceButton, ActionIcon.SOURCE, false, focused);
        }
    }

    /** 当前选定播放源的应用图标；对不上应用时返回 null，按钮继续用原来的源图标。 */
    private Drawable currentSourceIcon() {
        Runnable ready = new Runnable() {
            @Override
            public void run() {
                bind();
            }
        };
        if (preferNetworkSource()) {
            return WatchSourceIcons.button(getContext(), WatchSourceOrder.VVPLAY, null, ready);
        }
        DoubanArt.WatchSource picked = chosenWatchSource();
        if (picked == null) {
            return null;
        }
        return WatchSourceIcons.button(getContext(), WatchSourceOrder.keyOf(picked), picked, ready);
    }

    private void stopSourceSpin() {
        sourceSpin.spin(false);
        sourceSpin.setVisibility(GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSourceSpin();
        super.onDetachedFromWindow();
    }

    /** 豆瓣未完，或已装 VVPlay 且网络源未扫完。 */
    private boolean sourceScanning() {
        return categoryOnly
                ? (!watchDone || vvplayScanning())
                : !done;
    }

    /** VVPlay 仍在扫网络源（CCHub 远程 / FilmPlay 本地）。 */
    private boolean vvplayScanning() {
        if (categoryOnly) {
            return SourceCatalog.externalPlayer(getContext()) && !done;
        }
        return !done;
    }

    private static void styleAction(TextView view, int icon, boolean selected, boolean focused) {
        PickerStyle.paint(view, selected, focused);
        view.setCompoundDrawablesWithIntrinsicBounds(null,
                new ActionIcon(icon, view.getCurrentTextColor(), PickerStyle.fill(selected, focused)), null, null);
    }

    /** 按钮图标随状态换色：图形用文字色，镂空处用底色。 */
    private static final class ActionIcon extends android.graphics.drawable.Drawable {
        static final int PLAY = 0;
        static final int ADD = 1;
        static final int DONE = 2;
        static final int SOURCE = 3;
        static final int SIZE = 30;
        private final int kind;
        private final int ink;
        private final int cut;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        ActionIcon(int kind, int ink, int cut) {
            this.kind = kind;
            this.ink = ink;
            this.cut = cut;
        }

        @Override
        public int getIntrinsicWidth() {
            return SIZE;
        }

        @Override
        public int getIntrinsicHeight() {
            return SIZE;
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float s = b.width();
            float x = b.left;
            float y = b.top;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(ink);
            if (kind == PLAY) {
                triangle(canvas, x + s * 0.26f, y + s * 0.14f, s * 0.62f);
                return;
            }
            if (kind == SOURCE) {
                canvas.drawRoundRect(new android.graphics.RectF(x, y + s * 0.16f, x + s, y + s * 0.84f),
                        s * 0.18f, s * 0.18f, paint);
                paint.setColor(cut);
                triangle(canvas, x + s * 0.4f, y + s * 0.32f, s * 0.36f);
                return;
            }
            canvas.drawCircle(x + s / 2f, y + s / 2f, s / 2f, paint);
            paint.setColor(cut);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(s * 0.1f);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            if (kind == DONE) {
                path.reset();
                path.moveTo(x + s * 0.28f, y + s * 0.52f);
                path.lineTo(x + s * 0.44f, y + s * 0.67f);
                path.lineTo(x + s * 0.72f, y + s * 0.36f);
                canvas.drawPath(path, paint);
                return;
            }
            canvas.drawLine(x + s * 0.3f, y + s / 2f, x + s * 0.7f, y + s / 2f, paint);
            canvas.drawLine(x + s / 2f, y + s * 0.3f, x + s / 2f, y + s * 0.7f, paint);
        }

        private void triangle(android.graphics.Canvas canvas, float left, float top, float height) {
            path.reset();
            path.moveTo(left, top);
            path.lineTo(left + height * 0.87f, top + height / 2f);
            path.lineTo(left, top + height);
            path.close();
            canvas.drawPath(path, paint);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private String metaLine() {
        StringBuilder line = new StringBuilder();
        appendMeta(line, R.string.detail_year, filmYear);
        appendMeta(line, R.string.detail_area, filmArea);
        appendMeta(line, R.string.detail_director, filmDirector);
        return line.toString();
    }

    private void appendMeta(StringBuilder line, int id, String value) {
        if (value == null || value.length() == 0) {
            return;
        }
        if (line.length() > 0) {
            line.append("    ");
        }
        line.append(Text.of(getContext(), id, value));
    }

    private int episodeTotal() {
        return strip.episodeCount();
    }

    /** 豆瓣给的集数，没有就是 0。 */
    int doubanEpisodes() {
        return doubanCount;
    }

    /** 「34 集」里的 34。 */
    private static int leadingNumber(String text) {
        int value = 0;
        boolean seen = false;
        for (int i = 0; text != null && i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                seen = true;
                value = Math.min(9999, value * 10 + (c - '0'));
            } else if (seen) {
                break;
            }
        }
        return seen ? value : 0;
    }

    private void addFollow() {
        followed = true;
        if (filmCard != null) {
            PlayFollow.remember(getContext(), filmCard, filmCard.picture, strip.episode, "", 0L, 0L, followWatch);
        }
        bind();
    }

    private SourceCatalog.PlayLine current() {
        return selection();
    }

    private static String idOf(SourceCatalog.Episode item) {
        return item.sourceKey + "\u0001" + item.flag + "\u0001" + item.url;
    }
}
