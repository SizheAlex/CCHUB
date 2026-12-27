package com.nextv.launcher;

import android.app.Activity;
import android.os.Handler;

/**
 * 播放流程：选源/换源、进度记忆、生命周期；探测直连线路在 {@link ProbeFlow}，网盘（夸克）转存与授权在 {@link DiskFlow}。
 * 所有状态在 {@link PlaySession} 里；session == null 表示没有在播/在探测。
 * {@link LauncherActivity} 只负责生命周期、按键分发和首页导航，播放相关的操作都经这里。
 */
final class PlaybackController {
    private final Activity activity;
    private PlayHistory.Source wantedLine;
    private int wantedEpisode = -1;
    private boolean wantedAuto;
    private int wantedGroup = -1;
    private final PlayScreen screen;
    private final Handler handler;
    private final Runnable refreshHistory;
    private PlaySession session;
    private boolean pausedByLifecycle;

    final ProbeFlow probe;
    final DiskFlow disk;

    PlaybackController(Activity activity, PlayScreen screen, Handler handler, Runnable refreshHistory) {
        this.activity = activity;
        this.screen = screen;
        this.handler = handler;
        this.refreshHistory = refreshHistory;
        this.probe = new ProbeFlow(this);
        this.disk = new DiskFlow(this);
    }

    // ---- 给两个 Flow 用的包私有访问器 ----

    Activity activity() {
        return activity;
    }

    PlayScreen screen() {
        return screen;
    }

    Handler handler() {
        return handler;
    }

    Runnable refreshHistory() {
        return refreshHistory;
    }

    PlaySession session() {
        return session;
    }

    void session(PlaySession s) {
        session = s;
    }

    Runnable progressTick() {
        return progressTick;
    }

    // ---- 给 Activity 用的状态查询 ----

    /** 播放页开着。 */
    boolean isOpen() {
        return session != null && session.open;
    }

    /** 正在后台逐条试连直连线路。 */
    boolean isProbing() {
        return session != null && session.probing;
    }

    /** 正在等网盘授权（扫码）。 */
    boolean isDiskArmed() {
        return session != null && session.diskArmed;
    }

    // ---- 生命周期 ----

    void onResume() {
        if (isOpen() && pausedByLifecycle) {
            pausedByLifecycle = false;
            SourceCatalog.resume(screen.playWindow());
            handler.removeCallbacks(progressTick);
            handler.postDelayed(progressTick, 15000L);
        }
    }

    void onPause() {
        if (isOpen()) {
            saveProgress();
            // 被别的应用抢到前台时不能让视频在后台继续出声；回来再续。
            if (SourceCatalog.playing(screen.playWindow())) {
                pausedByLifecycle = true;
                SourceCatalog.pause(screen.playWindow());
            }
        }
        handler.removeCallbacks(progressTick);
    }

    void onDestroy() {
        cancelPictureWatch();
        cancelProbe();
        SourceCatalog.diskAuthDismiss();
        SourceCatalog.stop(screen.playWindow());
        SourceCatalog.stop(screen.probeWindow());
    }

    // ---- 开始一部影片（转发到 ProbeFlow） ----

    /** 见 {@link ProbeFlow#begin(LauncherContent.Card, boolean, boolean)}。 */
    void begin(final LauncherContent.Card card, boolean showPage, boolean resume) {
        toldHome = false;
        probe.begin(card, showPage, resume);
    }

    void cancelProbe() {
        probe.cancel();
    }

    /**
     * 关闭播放页。
     *
     * @return 播放页是从搜索结果进来的，关掉后回到搜索（见 {@link LauncherScreen#hidePlay()}）
     */
    boolean close() {
        saveProgress();
        handler.removeCallbacks(progressTick);
        cancelPictureWatch();
        if (session != null) {
            session.close();
        }
        SourceCatalog.diskAuthDismiss();
        SourceCatalog.cancelLines();
        SourceCatalog.stop(screen.playWindow());
        SourceCatalog.stop(screen.probeWindow());
        screen.setPlayChecking(false);
        return screen.hidePlay();
    }

    // ---- 用户在播放页里的操作 ----

    void choosePlay() {
        final PlaySession s = session;
        if (s == null || !s.open) {
            return;
        }
        // Dock：先不要 cancelProbe，扫源未完成时仍可对已出源交接；卡住提示时扫源继续跑。
        if (!PlayerApp.PACKAGE.equals(activity.getPackageName())) {
            chooseForDock(s);
            return;
        }
        // 用户手动选了线路，就不再让后台探测的结果覆盖这次选择。
        cancelProbe();
        if (screen.confirmPlay()) {
            if (screen.takeStar()) {
                return;
            }
            if (screen.takeListOpened()) {
                long position = screen.playPosition();
                if (position > 0L) {
                    s.sourcePosition = position;
                }
            } else if (screen.takeSourceSwitch()) {
                switchSource();
            }
            return;
        }
        playSelected(s);
    }

    /**
     * VVPlay 收到 CCHub 的播放请求：下一次 begin 按这一集开播。带了线路就等搜到那一条；
     * 没带线路就自己寻源。
     */
    void wantLine(PlayHistory.Source line, int episode, boolean auto) {
        wantedLine = line;
        wantedEpisode = episode;
        wantedAuto = auto;
    }

    PlayHistory.Source takeWantedLine() {
        PlayHistory.Source line = wantedLine;
        wantedLine = null;
        return line;
    }

    int wantedEpisode() {
        return wantedEpisode;
    }

    /** CCHub 选了分类（LineGroup）：下一次自动寻源只在这一组里试。-1 表示不限。 */
    void wantGroup(int group) {
        wantedGroup = group;
    }

    int takeWantedGroup() {
        int group = wantedGroup;
        wantedGroup = -1;
        return group;
    }

    boolean takeWantedAuto() {
        boolean auto = wantedAuto;
        wantedAuto = false;
        return auto;
    }

    /**
     * Dock 按播放：
     * 1）豆瓣还在扫 → 提示稍候（方案 A，不自动开播）；
     * 2）侧栏明确选了网络源 → 等 VVPlay 源就绪后交接；
     * 3）有豆瓣平台 → 用默认/已选平台导流（不依赖 VVPlay）；
     * 4）没有豆瓣平台 → 等 VVPlay 扫完并出源后再交接。
     */
    private void chooseForDock(PlaySession s) {
        boolean consumed = screen.confirmPlay();
        boolean play = screen.takePlayRequest();
        screen.takeStar();
        screen.takeListOpened();
        screen.takeSourceSwitch();
        if (consumed && !play) {
            return;
        }
        // 已选中 VVPlay 网络源：不必等豆瓣扫完，立刻交接；其余路径仍等豆瓣。
        if (!screen.preferNetworkSource() && !screen.watchScanDone()) {
            briefPlay(Text.of(activity, R.string.detail_watch_scanning));
            return;
        }
        if (screen.preferNetworkSource()) {
            handoffToPlayer(s);
            return;
        }
        if (screen.hasWatchSources()) {
            if (!screen.hasChosenWatch()) {
                briefPlay(Text.of(activity, R.string.detail_need_watch_source));
                return;
            }
            if (screen.playChosenWatch()) {
                return;
            }
            String name = screen.chosenWatchTitle();
            if (name.length() == 0) {
                name = "该平台";
            }
            briefPlay(Text.of(activity, R.string.watch_open_failed, name));
            return;
        }
        handoffToPlayer(s);
    }

    private void handoffToPlayer(PlaySession s) {
        if (!SourceCatalog.externalPlayer(activity)) {
            briefPlay(Text.of(activity, R.string.detail_no_player_no_watch));
            return;
        }
        PlayHistory.Source preferred = screen.preferredNetworkLine();
        // VVPLAY 不展示具体扫描条目：已扫到任意源就可交接，扫源继续在后台跑。
        if (preferred == null && !screen.hasNetworkSources()) {
            if (!screen.playLinesDone()) {
                briefPlay(Text.of(activity, R.string.detail_network_scanning));
            } else {
                briefPlay(Text.of(activity, R.string.detail_no_network_source));
            }
            return;
        }
        int group = preferred != null ? preferred.group : screen.playSourceGroup();
        if (!PlayerApp.play(activity, s.card, group, screen.playEpisodeIndex(), preferred)) {
            briefPlay(Text.of(activity, R.string.handoff_failed));
            return;
        }
        cancelProbe();
    }

    private void briefPlay(String message) {
        screen.setPlayMessage(message);
        Notice.brief(activity, message);
    }

    /** 播放当前选中的线路和集数，和在列表里按确认走同一条路，网盘登录、转存都在里面。 */
    void playSelected(final PlaySession s) {
        final SourceCatalog.PlayLine line = screen.playSelection();
        final SourceCatalog.Episode item = screen.playEpisode();
        if (!PlaySession.lineKey(line).equals(s.containerLine)) {
            s.clearContainer();
        }
        if (isDisk(line)) {
            long live = screen.playPosition();
            if (live > 0L) {
                s.sourcePosition = live;
            }
            int episodeIndex = sameEpisode(line, screen.playingEpisodeIndex(), screen.playingEpisodeName(),
                    screen.playEpisodeIndex());
            screen.focusPlayEpisode(episodeIndex);
            disk.startDisk(s, line, screen.playEpisode(), episodeIndex);
            return;
        }
        if (item == null) {
            String message = Text.of(activity, R.string.play_no_address_in_group);
            screen.setPlayMessage(message);
            Notice.brief(activity, message);
            return;
        }
        if (screen.isPlaying(item)) {
            screen.hidePlayChrome();
            return;
        }
        final int token = s.nextPlayToken();
        showConnecting();
        final boolean diskLine = SourceCatalog.diskLine(line, item);
        SourceCatalog.PlayListener listener = resolved(s, token, diskLine, new Runnable() {
            @Override
            public void run() {
                screen.notePlaying(item);
                PlayHistory.remember(activity, s.card, "",
                        screen.playingEpisodeIndex() >= 0 ? screen.playingEpisodeIndex() : screen.playEpisodeIndex(),
                        screen.playingEpisodeName(), -1L, refreshHistory);
            }
        }, 0L, null);
        if (diskLine) {
            disk.openQuark(s, line, item, screen.playEpisodeIndex(), listener);
        } else {
            SourceCatalog.resolve(activity, item.sourceKey, item.flag, item.url, listener);
        }
    }

    void switchSource() {
        cancelProbe();
        final PlaySession s = session;
        if (s == null || !s.open) {
            return;
        }
        long live = screen.playPosition();
        if (live > 0L) {
            s.sourcePosition = live;
        }
        s.clearContainer();
        final SourceCatalog.PlayLine line = screen.playSelection();
        if (isDisk(line)) {
            int episodeIndex = sameEpisode(line, screen.playingEpisodeIndex(), screen.playingEpisodeName(),
                    screen.playEpisodeIndex());
            screen.focusPlayEpisode(episodeIndex);
            disk.startDisk(s, line, screen.playEpisode(), episodeIndex);
            return;
        }
        final SourceCatalog.Episode item = screen.playEpisode();
        if (item == null || item.url == null || item.url.length() == 0) {
            screen.noteSourceFailed(false);
            String message = Text.of(activity, R.string.play_no_address_in_source);
            screen.setPlayMessage(message);
            Notice.brief(activity, message);
            return;
        }
        final int token = s.nextPlayToken();
        showConnecting();
        final boolean diskLine = SourceCatalog.diskLine(line, item);
        SourceCatalog.PlayListener listener = resolved(s, token, diskLine, new Runnable() {
            @Override
            public void run() {
                screen.notePlaying(item);
                screen.noteSourceFailed(true);
                screen.reloadSaved();
            }
        }, -1L, new Runnable() {
            @Override
            public void run() {
                screen.noteSourceConnected();
                PlayHistory.rememberSource(activity, s.card, screen.playSelection());
            }
        });
        if (diskLine) {
            disk.openQuark(s, line, item, screen.playEpisodeIndex(), listener);
        } else {
            SourceCatalog.resolve(activity, item.sourceKey, item.flag, item.url, listener);
        }
    }

    private boolean isDisk(SourceCatalog.PlayLine line) {
        return line != null && LineGroup.isDisk(line.group);
    }

    /**
     * 换到另一条线路时，优先沿用正在播的那一集：先对集名，对不上再用集数，最后才用当前光标。
     */
    private static int sameEpisode(SourceCatalog.PlayLine line, int playingIndex, String playingName, int selectedIndex) {
        if (line == null || line.episodes.length == 0) {
            return 0;
        }
        if (playingName != null && playingName.length() > 0) {
            for (int i = 0; i < line.episodes.length; i++) {
                SourceCatalog.Episode item = line.episodes[i];
                if (item != null && playingName.equals(item.name)) {
                    return i;
                }
            }
        }
        if (playingIndex >= 0 && playingIndex < line.episodes.length) {
            return playingIndex;
        }
        if (selectedIndex >= 0 && selectedIndex < line.episodes.length) {
            return selectedIndex;
        }
        return 0;
    }

    // ---- 监听器工厂：这几种回调在上面的流程里重复出现，统一在这里处理 token 校验和失败展示 ----

    /**
     * 播放器真正连上/失败后的处理。
     *
     * @param disk   网盘线路：失败时按“当前网络取不到网盘数据”处理并切回直连分组
     * @param afterPlay 连上后额外要做的事（可为 null）
     */
    SourceCatalog.PlayListener connected(final PlaySession s, final int token, final boolean disk,
                                         final Runnable afterPlay) {
        return rateListener(s, token, new SourceCatalog.PlayListener() {
            @Override
            public void onPlay(String url, String headers) {
                if (session != s || !s.live(token)) {
                    return;
                }
                s.chooseOnFail = false;
                s.choosing = false;
                s.rememberContainer(PlaySession.lineKey(screen.playSelection()), headers);
                if (screen.playSelection() != null) {
                    PlayHistory.rememberSource(activity, s.card, screen.playSelection());
                }
                armPictureWatch(s, token);
                if (afterPlay != null) {
                    afterPlay.run();
                }
            }

            @Override
            public void onError(String message) {
                if (session != s || !s.live(token)) {
                    return;
                }
                if (s.chooseOnFail) {
                    probe.returnToChoice(s, message);
                    return;
                }
                if (disk) {
                    PlaybackController.this.disk.diskUnreachable(message);
                    return;
                }
                screen.noteSourceFailed(true);
                screen.clearPlaying();
                screen.setPlayMessage(message);
                Notice.alert(activity, message);
            }
        });
    }

    /**
     * 地址解析完成后的处理：拿到地址就提交给播放器，解析失败就提示。
     *
     * @param beforePlay  提交播放前要做的事（可为 null）
     * @param startAt     从哪里开始播；-1 表示用 session.sourcePosition（换源续播）
     * @param afterPlay   播放器连上后额外要做的事（可为 null）
     */
    SourceCatalog.PlayListener resolved(final PlaySession s, final int token, final boolean disk,
                                        final Runnable beforePlay, final long startAt, final Runnable afterPlay) {
        return new SourceCatalog.PlayListener() {
            @Override
            public void onPlay(String url, String headers) {
                if (session != s || !s.live(token)) {
                    return;
                }
                long start = startAt;
                if (start < 0L) {
                    long live = screen.playPosition();
                    if (live > 0L) {
                        s.sourcePosition = live;
                    }
                    start = s.sourcePosition;
                }
                if (beforePlay != null) {
                    beforePlay.run();
                }
                showConnecting();
                String stamped = s.applyContainer(PlaySession.lineKey(screen.playSelection()), headers);
                SourceCatalog.play(screen.playWindow(), url, stamped, connected(s, token, disk, afterPlay),
                        disk ? DiskFlow.DISK_TIMEOUT : 15000, start);
            }

            @Override
            public void onError(String message) {
                if (session != s || !s.live(token)) {
                    return;
                }
                if (s.chooseOnFail) {
                    PlaybackController.this.disk.shelvedQuark(message);
                    probe.returnToChoice(s, message);
                    return;
                }
                if (PlaybackController.this.disk.shelvedQuark(message)) {
                    return;
                }
                screen.noteSourceFailed(false);
                screen.setPlayMessage(message);
                Notice.alert(activity, message);
            }
        };
    }

    /** 播放过程中一旦重新缓存，就再次显示连接速率。缓存结束只收起这张卡片。 */
    private SourceCatalog.PlayListener rateListener(final PlaySession s, final int token,
                                                    final SourceCatalog.PlayListener next) {
        return new SourceCatalog.PlayListener() {
            private boolean stalled;

            @Override
            public void onPlay(String url, String headers) {
                stalled = false;
                next.onPlay(url, headers);
            }

            @Override
            public void onError(String message) {
                stalled = false;
                next.onError(message);
            }

            @Override
            public void onBuffer(boolean loading) {
                if (session != s || !s.live(token)) {
                    return;
                }
                if (loading) {
                    stalled = true;
                    screen.setPlayMessage(Text.of(activity, R.string.play_buffering));
                    return;
                }
                if (!stalled) {
                    return;
                }
                stalled = false;
                if (!screen.playHasPicture()) {
                    showHeldStep();
                    return;
                }
                pictureHold = "";
                screen.setPlayMessage("");
            }

            @Override
            public void onStatus(String step) {
                if (session != s || !s.live(token) || screen.playHasPicture()) {
                    return;
                }
                String message = statusText(step);
                if (message.length() == 0) {
                    return;
                }
                pictureHold = message;
                screen.setPlayMessage(message);
            }
        };
    }

    void showConnecting() {
        if (!isOpen()) {
            return;
        }
        pictureHold = Text.of(activity, R.string.play_connecting);
        screen.setPlayMessage(pictureHold);
    }

    private String statusText(String step) {
        if (SourceCatalog.STEP_OPENING.equals(step)) {
            return Text.of(activity, R.string.play_opening);
        }
        if (SourceCatalog.STEP_SNIFF.equals(step)) {
            return Text.of(activity, R.string.play_sniff);
        }
        if (SourceCatalog.STEP_AUDIO.equals(step)) {
            return Text.of(activity, R.string.play_steer_audio);
        }
        if (SourceCatalog.STEP_VIDEO.equals(step)) {
            return Text.of(activity, R.string.play_steer_video);
        }
        if (SourceCatalog.STEP_SURFACE.equals(step)) {
            return Text.of(activity, R.string.play_wait_surface);
        }
        if (SourceCatalog.STEP_BASE.equals(step)) {
            return Text.of(activity, R.string.play_picture_base);
        }
        return "";
    }

    private void showHeldStep() {
        if (pictureHold.length() == 0) {
            pictureHold = Text.of(activity, R.string.play_preparing_picture);
        }
        screen.setPlayMessage(pictureHold);
    }

    // ---- 进度记忆 ----

    private static final int PICTURE_WAIT_MS = 30_000;
    private int pictureToken;
    private boolean toldHome;
    private int pictureWaited;
    private String pictureHold = "";
    private final Runnable pictureWatch = new Runnable() {
        @Override
        public void run() {
            PlaySession s = session;
            if (s == null || pictureToken == 0 || !s.live(pictureToken) || s.choosing) {
                return;
            }
            pictureWaited += 1000;
            if (screen.playHasPicture()) {
                pictureToken = 0;
                pictureHold = "";
                screen.setPlayMessage("");
                publishToDock(s);
                return;
            }
            if (pictureWaited >= PICTURE_WAIT_MS) {
                pictureToken = 0;
                pictureHold = "";
                probe.returnToChoice(s);
                if (session == s) {
                    screen.setPlayMessage(Text.of(activity, R.string.play_no_picture));
                }
                return;
            }
            showHeldStep();
            handler.postDelayed(this, 1000L);
        }
    };

    private void armPictureWatch(PlaySession s, int token) {
        if (SourceCatalog.externalPlayer(activity)) {
            pictureToken = 0;
            pictureHold = "";
            screen.setPlayMessage("");
            return;
        }
        pictureToken = token;
        pictureWaited = 0;
        handler.removeCallbacks(pictureWatch);
        String connecting = Text.of(activity, R.string.play_connecting);
        String opening = Text.of(activity, R.string.play_opening);
        String sniff = Text.of(activity, R.string.play_sniff);
        if (pictureHold.length() == 0 || connecting.equals(pictureHold)
                || opening.equals(pictureHold) || sniff.equals(pictureHold)) {
            pictureHold = Text.of(activity, R.string.play_preparing_picture);
        }
        screen.setPlayMessage(pictureHold);
        handler.postDelayed(pictureWatch, 300L);
    }

    void cancelPictureWatch() {
        pictureToken = 0;
        pictureHold = "";
        handler.removeCallbacks(pictureWatch);
    }

    /** 单测直接推进「等画面」的检查。真机上由 Handler 每秒调用一次。 */
    void checkPictureNow() {
        pictureWatch.run();
    }

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (!isOpen()) {
                return;
            }
            saveProgress();
            handler.postDelayed(this, 15000L);
        }
    };

    void rememberPlaying(final PlaySession s, SourceCatalog.Episode playing) {
        final LauncherContent.Card card = s.card;
        if (card == null || card.id == null || card.id.length() == 0) {
            return;
        }
        final int episode = screen.playingEpisodeIndex() >= 0 ? screen.playingEpisodeIndex() : s.resumeEpisode;
        final String name = playing != null && playing.name != null && playing.name.length() > 0
                ? playing.name : screen.playingEpisodeName();
        final boolean reportHome = PlayReport.isPlayerProcess(activity);
        String shown = screen.landscapeCover(card.id);
        if (shown.length() > 0) {
            PlayHistory.remember(activity, card, shown, episode, name, -1L, refreshHistory);
            if (reportHome) {
                PlayReport.send(activity, card, screen.playSelection(), screen, shown);
            }
            return;
        }
        SourceCatalog.BackdropListener cover = new SourceCatalog.BackdropListener() {
            @Override
            public void onBackdrops(String[] urls) {
                String landscape = urls == null || urls.length == 0 ? "" : urls[0];
                PlayHistory.remember(activity, card, landscape, episode, name, -1L, refreshHistory);
                if (reportHome) {
                    PlayReport.send(activity, card, screen.playSelection(), screen, landscape);
                }
            }
        };
        if (card.id.startsWith("msearch:")) {
            SourceCatalog.backdrops(activity, card.id, cover);
        } else {
            SourceCatalog.landscape(activity, card.title, card.year, cover);
        }
    }

    void saveProgress() {
        PlaySession s = session;
        if (s == null || s.card == null || s.card.id == null || s.card.id.length() == 0) {
            return;
        }
        long position = screen.playPosition();
        if (position < 3000L) {
            return;
        }
        long duration = SourceCatalog.duration(screen.playWindow());
        PlayHistory.remember(activity, s.card, "", screen.playingEpisodeIndex(), screen.playingEpisodeName(),
                position, duration, refreshHistory);
        if (toldHome) {
            PlayReport.send(activity, s.card, screen.playSelection(), screen);
        }
    }

    /** 出画后用行业约定广播把历史交给 Dock（{@code com.tv.history.add}）。 */
    private void publishToDock(PlaySession s) {
        if (toldHome || s == null || !PlayReport.isPlayerProcess(activity)) {
            return;
        }
        toldHome = true;
        PlayHistory.releaseRemote();
        SourceCatalog.PlayLine line = screen.playSelection();
        if (line != null) {
            PlayHistory.rememberSource(activity, s.card, line);
        }
        PlayReport.send(activity, s.card, line, screen);
        rememberPlaying(s, screen.playEpisode());
    }
}
