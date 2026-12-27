package com.nextv.launcher;

/**
 * 打开一部影片：没有播通过的源时先停在选源列表；有记录时直接重播那一条，同时刷新源列表。
 * 历史源解析或开播失败，就回到选源列表，不再改试别的线路。
 * 状态全在 {@link PlaySession} 里，经 {@link PlaybackController} 拿 activity / screen / handler / session。
 */
final class ProbeFlow {
    private static final java.util.regex.Pattern EPISODE_NAME = java.util.regex.Pattern.compile(
            "第\\s*(\\d+)\\s*[集话話]|(\\d+)|(?i:ep|e)\\s*(\\d+)");
    private final PlaybackController controller;

    ProbeFlow(PlaybackController controller) {
        this.controller = controller;
    }

    // ---- 开始一部影片 ----

    /**
     * 打开播放页并加载源。
     *
     * @param showPage 保留给调用方；播放页总会打开。第一次停在选源列表，有历史源则直接开播
     * @param resume   从历史记录里读上次播到的集数和进度。重播历史源时也会读
     */
    void begin(final LauncherContent.Card card, boolean showPage, boolean resume) {
        if (controller.session() != null) {
            controller.session().close();
        }
        if ("com.nextv.player".equals(controller.activity().getPackageName())) {
            PlayHistory.holdRemote();
        }
        final PlaySession s = new PlaySession(card);
        controller.session(s);
        PlayHistory.Source saved = PlayHistory.source(controller.activity(), card.title, card.year);
        String site = hitKey(card);
        boolean ownSite = saved != null && site.length() > 0 && site.equals(saved.sourceKey);
        if (locked(card) && !ownSite) {
            saved = null;
        }
        boolean replay = saved != null;
        if ((resume || replay) && (!locked(card) || ownSite)) {
            s.resumeEpisode = PlayHistory.episode(controller.activity(), card.id);
            s.resumeAt = PlayHistory.position(controller.activity(), card.id);
            s.resumeName = PlayHistory.episodeName(controller.activity(), card.id);
            int named = episodeFromName(s.resumeName);
            if (named > 0) {
                s.resumeEpisode = named - 1;
            }
            Notice.info(Notice.PLAY, "resume id=" + card.id + " episode=" + s.resumeEpisode
                    + " name=" + s.resumeName + " at=" + s.resumeAt + " replay=" + replay);
        }
        s.open = true;
        controller.screen().showPlay(card.title);
        controller.screen().showFilm(card);
        controller.screen().focusPlayEpisode(s.resumeEpisode);
        s.rememberSaved(saved);
        s.wanted = controller.takeWantedLine();
        s.wantedEpisode = controller.wantedEpisode();
        s.wantedGroup = controller.takeWantedGroup();
        if (s.wantedGroup >= 0 && s.savedGroup != s.wantedGroup) {
            s.preferSaved = false;
        }
        boolean auto = controller.takeWantedAuto();
        if (auto && s.wantedEpisode >= 0) {
            if (s.wantedEpisode != s.resumeEpisode) {
                s.resumeName = "";
                s.resumeAt = 0L;
            }
            s.resumeEpisode = s.wantedEpisode;
            controller.screen().focusPlayEpisode(s.resumeEpisode);
        }
        // CCHub 按了播放：选了线路就等搜到那一条再播；没选就先试历史源，再按直连逐条试。
        // auto 时显示连接中并继续异步扫源（已带 wanted 则等该线路出现即播）。
        // 其余情况停在详情页，按下播放才出画面。
        if (auto) {
            s.probing = true;
            controller.showConnecting();
        } else {
            s.choosing = true;
            controller.screen().openSourceList();
        }
        final int request = ++s.probeGeneration;
        final String title = card.title;
        final String year = card.year == null ? "" : card.year;
        // CCHub：先等豆瓣「去哪儿看」；有 VVPlay 时再紧跟着扫网络源并追加到右侧列表。没装 VVPlay 则不发起扫源。
        // FilmPlay（VVPlay 进程）自带 TvBoxKernel，externalPlayer() 为 false，仍须走本地 SourceCatalog.lines。
        controller.screen().runAfterWatchScan(new Runnable() {
            @Override
            public void run() {
                if (controller.session() != s || request != s.probeGeneration) {
                    return;
                }
                boolean onPlayer = PlayerApp.PACKAGE.equals(controller.activity().getPackageName());
                if (!onPlayer && !SourceCatalog.externalPlayer(controller.activity())) {
                    s.probeLines = new SourceCatalog.PlayLine[0];
                    s.probeSearchDone = true;
                    if (s.open) {
                        controller.screen().showPlayLines(s.probeLines, true);
                    }
                    if (s.wanted != null) {
                        s.wanted = null;
                        controller.screen().setPlayMessage(
                                Text.of(controller.activity(), R.string.handoff_failed));
                    }
                    if (s.probing) {
                        returnToChoice(s, Text.of(controller.activity(), R.string.handoff_failed));
                    }
                    return;
                }
                SourceCatalog.lines(controller.activity(), title, year, "", new SourceCatalog.LineListener() {
                    @Override
                    public void onLines(SourceCatalog.PlayLine[] lines, boolean done) {
                        if (controller.session() != s || request != s.probeGeneration) {
                            return;
                        }
                        s.probeLines = lines == null ? new SourceCatalog.PlayLine[0] : lines;
                        s.probeSearchDone = done;
                        if (s.open) {
                            controller.screen().showPlayLines(s.probeLines, done);
                        }
                        if (s.wanted != null) {
                            playWanted(s);
                            return;
                        }
                        if (!s.probing) {
                            return;
                        }
                        if (s.chooseOnFail) {
                            startReplay(s);
                            return;
                        }
                        enqueueDirect(s, s.probeLines);
                        pumpProbe(s, request);
                    }

                    @Override
                    public void onError(String message) {
                        if (controller.session() != s || !s.probeLive(request)) {
                            return;
                        }
                        s.probeSearchDone = true;
                        if (s.chooseOnFail && !s.probeBusy && s.probeQueue.isEmpty()) {
                            returnToChoice(s, message);
                            return;
                        }
                        abandonSavedSource(s);
                        if (!s.probeBusy && s.probeQueue.isEmpty()) {
                            failProbe(message == null || message.length() == 0 ? noLineText(s) : message);
                        } else if (!s.probeBusy) {
                            pumpProbe(s, request);
                        }
                    }
                });
            }
        });
    }

    private void playWanted(PlaySession s) {
        s.rememberSaved(s.wanted);
        SourceCatalog.PlayLine line = s.matchSaved(s.probeLines);
        if (line == null) {
            if (s.probeSearchDone) {
                s.wanted = null;
                controller.screen().setPlayMessage(Text.of(controller.activity(), R.string.handoff_line_missing));
            }
            return;
        }
        s.wanted = null;
        s.probing = false;
        controller.screen().focusPlayLine(line);
        if (s.wantedEpisode >= 0) {
            controller.screen().focusPlayEpisode(s.wantedEpisode);
        }
        // 指定线路已开播：停掉自动换线队列，扫源回调仍可刷新列表但不抢播。
        controller.playSelected(s);
    }

    /** 历史源没能播出来：停掉这次自动播放，打开选源列表，源列表继续刷新。 */
    void returnToChoice(PlaySession s) {
        returnToChoice(s, "");
    }

    /** 回到选源列表，并把这次播不了的原因留在画面上。 */
    void returnToChoice(PlaySession s, String message) {
        if (controller.session() != s || s.choosing) {
            if (controller.session() == s && message != null && message.length() > 0) {
                controller.screen().setPlayMessage(message);
            }
            return;
        }
        s.choosing = true;
        s.chooseOnFail = false;
        controller.cancelPictureWatch();
        s.probing = false;
        s.probeBusy = false;
        s.preferSaved = false;
        SourceCatalog.stop(controller.screen().probeWindow());
        SourceCatalog.stop(controller.screen().playWindow());
        controller.screen().setPlayChecking(false);
        controller.screen().clearPlaying();
        controller.screen().openSourceList();
        controller.screen().setPlayMessage(message == null ? "" : message);
    }

    /** 历史源一出现就直接开播。海报指定的站点对不上历史时，就播这一条，不再改试别的站。 */
    private void startReplay(final PlaySession s) {
        if (s.probeBusy || s.choosing) {
            return;
        }
        SourceCatalog.PlayLine preferred = s.matchSaved(s.probeLines);
        if (preferred == null && locked(s.card)) {
            preferred = firstLine(s.probeLines);
        }
        if (preferred == null) {
            if (s.probeSearchDone) {
                returnToChoice(s);
                if (locked(s.card)) {
                    controller.screen().setPlayMessage(
                            Text.of(controller.activity(), R.string.play_source_empty));
                }
            }
            return;
        }
        final SourceCatalog.PlayLine line = preferred;
        final SourceCatalog.Episode episode = episodeAt(s, line);
        if (episode == null || episode.url == null || episode.url.length() == 0) {
            if (s.probeSearchDone) {
                returnToChoice(s);
            }
            return;
        }
        s.probeBusy = true;
        s.probing = false;
        controller.screen().focusPlayLine(line);
        final int playingIndex = matchEpisode(line, s.resumeEpisode, s.resumeName);
        s.resumeEpisode = playingIndex;
        controller.screen().focusPlayEpisode(s.resumeEpisode);
        final long start = s.resumeAt;
        s.resumeAt = 0L;
        final int token = s.nextPlayToken();
        controller.showConnecting();
        final boolean diskLine = SourceCatalog.diskLine(preferred, episode);
        SourceCatalog.PlayListener listener = controller.resolved(s, token, diskLine, new Runnable() {
            @Override
            public void run() {
                controller.screen().notePlaying(episode);
                controller.rememberPlaying(s, episode);
                controller.handler().removeCallbacks(controller.progressTick());
                controller.handler().postDelayed(controller.progressTick(), 15000L);
            }
        }, start, null);
        if (diskLine) {
            controller.disk.openQuark(s, line, episode, playingIndex, listener);
        } else {
            SourceCatalog.resolve(controller.activity(), episode.sourceKey, episode.flag, episode.url, listener);
        }
    }

    private static boolean locked(LauncherContent.Card card) {
        return card != null && card.hits != null && card.hits.length() > 0;
    }

    private static String hitKey(LauncherContent.Card card) {
        if (!locked(card)) {
            return "";
        }
        try {
            org.json.JSONArray hits = new org.json.JSONArray(card.hits);
            org.json.JSONObject hit = hits.optJSONObject(0);
            return hit == null ? "" : hit.optString("key");
        } catch (Throwable error) {
            return "";
        }
    }

    private static SourceCatalog.PlayLine firstLine(SourceCatalog.PlayLine[] lines) {
        if (lines == null) {
            return null;
        }
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (line != null && line.episodes.length > 0) {
                return line;
            }
        }
        return null;
    }

    private void enqueueDirect(PlaySession s, SourceCatalog.PlayLine[] lines) {
        if (s.preferSaved) {
            SourceCatalog.PlayLine preferred = s.matchSaved(lines);
            if (preferred != null) {
                SourceCatalog.Episode episode = episodeAt(s, preferred);
                if (episode != null && episode.url != null && episode.url.length() > 0) {
                    s.offerProbe(preferred, episode);
                    return;
                }
                if (s.chooseOnFail) {
                    returnToChoice(s);
                    return;
                }
                s.preferSaved = false;
            } else if (!s.probeSearchDone) {
                return;
            } else if (s.chooseOnFail) {
                returnToChoice(s);
                return;
            } else {
                s.preferSaved = false;
            }
        }
        if (s.chooseOnFail) {
            return;
        }
        int group = s.wantedGroup >= 0 ? s.wantedGroup : LineGroup.DIRECT;
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (line == null || line.group != group || line.episodes.length == 0) {
                continue;
            }
            SourceCatalog.Episode episode = episodeAt(s, line);
            if (episode == null || episode.url == null || episode.url.length() == 0) {
                continue;
            }
            s.offerProbe(line, episode);
        }
    }

    private String noLineText(PlaySession s) {
        int group = s.wantedGroup >= 0 ? s.wantedGroup : LineGroup.DIRECT;
        return Text.of(controller.activity(), R.string.probe_no_direct,
                PickerStyle.tabName(controller.activity(), PickerStyle.tabForGroup(group)));
    }

    private void abandonSavedSource(PlaySession s) {
        if (!s.preferSaved) {
            return;
        }
        if (s.chooseOnFail) {
            returnToChoice(s);
            return;
        }
        s.preferSaved = false;
        enqueueDirect(s, s.probeLines);
    }

    private void pumpProbe(final PlaySession s, final int request) {
        if (controller.session() != s || !s.probeLive(request) || s.probeBusy) {
            return;
        }
        if (s.probeQueue.isEmpty()) {
            String reasons = s.probeFailureText();
            if (s.probeSearchDone && s.chooseOnFail) {
                returnToChoice(s, reasons);
            } else if (s.probeSearchDone) {
                failProbe(reasons.length() == 0
                        ? noLineText(s) : reasons);
            }
            return;
        }
        s.probeBusy = true;
        controller.showConnecting();
        final int attempt = ++s.probeAttempt;
        final SourceCatalog.PlayLine line = s.probeQueue.remove(0);
        final SourceCatalog.Episode episode = episodeAt(s, line);
        if (episode == null || episode.url == null || episode.url.length() == 0) {
            s.probeBusy = false;
            pumpProbe(s, request);
            return;
        }
        // 先拿到地址（直连走 resolve，网盘走 openQuark），再用隐藏的探测窗口试连 8 秒。
        SourceCatalog.PlayListener resolved = new SourceCatalog.PlayListener() {
            @Override
            public void onPlay(final String url, final String headers) {
                if (controller.session() != s || !s.probeLive(request, attempt)) {
                    return;
                }
                SourceCatalog.play(controller.screen().probeWindow(), url, headers, new SourceCatalog.PlayListener() {
                    @Override
                    public void onPlay(String connectedUrl, String connectedHeaders) {
                        if (controller.session() != s || !s.probeLive(request, attempt)) {
                            SourceCatalog.stop(controller.screen().probeWindow());
                            return;
                        }
                        openVerified(s, line, episode, connectedUrl, connectedHeaders);
                    }

                    @Override
                    public void onError(String message) {
                        if (controller.session() != s || !s.probeLive(request, attempt)) {
                            return;
                        }
                        s.noteProbeFailure(line.name, message);
                        s.probeBusy = false;
                        SourceCatalog.stop(controller.screen().probeWindow());
                        if (s.chooseOnFail) {
                            returnToChoice(s, s.probeFailureText());
                            return;
                        }
                        abandonSavedSource(s);
                        pumpProbe(s, request);
                    }
                }, 8000);
            }

            @Override
            public void onError(String message) {
                if (controller.session() != s || !s.probeLive(request, attempt)) {
                    return;
                }
                s.noteProbeFailure(line.name, message);
                s.probeBusy = false;
                if (s.chooseOnFail) {
                    returnToChoice(s, s.probeFailureText());
                    return;
                }
                abandonSavedSource(s);
                pumpProbe(s, request);
            }
        };
        if (SourceCatalog.diskLine(line, episode)) {
            controller.disk.openQuark(s, line, episode, s.resumeEpisode, resolved);
        } else {
            SourceCatalog.resolve(controller.activity(), episode.sourceKey, episode.flag, episode.url, resolved);
        }
    }

    private void openVerified(PlaySession s, SourceCatalog.PlayLine line, SourceCatalog.Episode episode,
                              String url, String headers) {
        s.probing = false;
        s.probeBusy = false;
        s.open = true;
        controller.screen().setPlayChecking(false);
        SourceCatalog.stop(controller.screen().probeWindow());
        if (!controller.screen().playVisible()) {
            controller.screen().showPlay(s.card.title);
        }
        controller.screen().showPlayLines(s.probeLines, s.probeSearchDone);
        controller.screen().focusPlayLine(line);
        int playingIndex = matchEpisode(line, s.resumeEpisode, s.resumeName);
        s.resumeEpisode = playingIndex;
        controller.screen().focusPlayEpisode(s.resumeEpisode);
        controller.screen().notePlaying(episode);
        s.preferSaved = false;
        PlayHistory.rememberSource(controller.activity(), s.card, line);
        controller.rememberPlaying(s, episode);
        final long start = s.resumeAt;
        Notice.info(Notice.PLAY, "resume play episode=" + s.resumeEpisode + " at=" + start);
        s.resumeAt = 0L;
        controller.handler().removeCallbacks(controller.progressTick());
        controller.handler().postDelayed(controller.progressTick(), 15000L);
        final int token = s.nextPlayToken();
        controller.showConnecting();
        String stamped = s.applyContainer(PlaySession.lineKey(line), headers);
        SourceCatalog.play(controller.screen().playWindow(), url, stamped, controller.connected(s, token, false, null), 15000, start);
    }

    private SourceCatalog.Episode episodeAt(PlaySession s, SourceCatalog.PlayLine line) {
        if (line == null || line.episodes.length == 0) {
            return null;
        }
        int index = matchEpisode(line, s.resumeEpisode, s.resumeName);
        SourceCatalog.Episode episode = line.episodes[index];
        if ((episode == null || episode.url == null || episode.url.length() == 0) && index != 0) {
            episode = line.episodes[0];
        }
        return episode;
    }

    /**
     * 「第02集」「02」「EP2」里的集号，认不出返回 0。
     * 详情页按豆瓣集号排；线路里的下标可能从第 2 集开始，续播按名字里的集号定位才不会错一集。
     */
    static int episodeFromName(String name) {
        if (name == null) {
            return 0;
        }
        java.util.regex.Matcher matcher = EPISODE_NAME.matcher(name.trim());
        if (!matcher.matches()) {
            return 0;
        }
        String digits = matcher.group(1) != null ? matcher.group(1)
                : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
        try {
            return Math.min(9999, Integer.parseInt(digits));
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static int matchEpisode(SourceCatalog.PlayLine line, int savedIndex, String savedName) {
        if (savedName != null && savedName.length() > 0) {
            for (int i = 0; i < line.episodes.length; i++) {
                SourceCatalog.Episode item = line.episodes[i];
                if (item != null && savedName.equals(item.name)) {
                    return i;
                }
            }
        }
        if (savedIndex >= 0 && savedIndex < line.episodes.length) {
            return savedIndex;
        }
        return 0;
    }

    private void failProbe(String message) {
        if (!controller.isProbing()) {
            return;
        }
        controller.session().cancelProbe();
        SourceCatalog.cancelLines();
        SourceCatalog.stop(controller.screen().probeWindow());
        controller.screen().setPlayChecking(false);
        if (controller.screen().playVisible()) {
            controller.screen().setPlayMessage(message);
        }
        Notice.alert(controller.activity(), message);
    }

    void cancel() {
        if (!controller.isProbing()) {
            return;
        }
        controller.session().cancelProbe();
        SourceCatalog.diskAuthDismiss();
        SourceCatalog.cancelLines();
        SourceCatalog.stop(controller.screen().probeWindow());
        controller.screen().setPlayChecking(false);
    }
}
