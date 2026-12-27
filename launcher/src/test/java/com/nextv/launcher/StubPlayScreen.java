package com.nextv.launcher;

import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link PlayScreen} 的记录型桩：不画任何东西，只记住控制器让它做了什么，测试据此断言。
 * 两个播放窗口用不同的对象区分（探测窗口 / 正式窗口），{@code new ViewGroup(null)} 在
 * returnDefaultValues 下不会抛。
 */
final class StubPlayScreen implements PlayScreen {
    final List<String> events = new ArrayList<String>();

    boolean visible;
    String title = "";
    String message = "";
    boolean checking;
    SourceCatalog.PlayLine[] lines = new SourceCatalog.PlayLine[0];
    boolean linesDone;
    SourceCatalog.PlayLine focusedLine;
    int focusedEpisode = -1;
    SourceCatalog.Episode playing;
    int playingIndex = -1;
    long position;
    boolean directGroupShown;
    int sourceFailed;
    int sourceConnected;
    String cover = "";
    boolean hidePlayReturns;

    /** 用户“当前选中”的线路/集，由测试直接设。 */
    SourceCatalog.PlayLine selection;
    SourceCatalog.Episode episode;
    int episodeIndex;

    final ViewGroup play = new FrameLayout(null);
    final ViewGroup probe = new FrameLayout(null);
    final FrameLayout host = new FrameLayout(null);

    @Override
    public void showFilm(LauncherContent.Card card) {
        events.add("showFilm");
    }

    public void showPlay(String title) {
        visible = true;
        this.title = title;
        events.add("showPlay:" + title);
    }

    @Override
    public void openSourceList() {
        events.add("openSourceList");
    }

    @Override
    public boolean hidePlay() {
        visible = false;
        events.add("hidePlay");
        return hidePlayReturns;
    }

    @Override
    public boolean playVisible() {
        return visible;
    }

    @Override
    public String playTitle() {
        return title;
    }

    @Override
    public void showPlayLines(SourceCatalog.PlayLine[] lines, boolean done) {
        this.lines = lines;
        this.linesDone = done;
        events.add("showPlayLines:" + lines.length + (done ? ":done" : ""));
    }

    @Override
    public void reloadSaved() {
        events.add("reloadSaved");
    }

    @Override
    public void setPlayMessage(String message) {
        this.message = message == null ? "" : message;
        events.add("message:" + this.message);
    }

    @Override
    public void setPlayChecking(boolean checking) {
        this.checking = checking;
    }

    @Override
    public void hidePlayChrome() {
        events.add("hidePlayChrome");
    }

    @Override
    public void focusPlayLine(SourceCatalog.PlayLine line) {
        focusedLine = line;
        events.add("focusLine:" + (line == null ? "null" : line.name));
    }

    @Override
    public void focusPlayEpisode(int index) {
        focusedEpisode = index;
        episodeIndex = index;
        if (selection != null && index >= 0 && index < selection.episodes.length) {
            episode = selection.episodes[index];
        }
    }

    @Override
    public SourceCatalog.PlayLine playSelection() {
        return selection;
    }

    @Override
    public SourceCatalog.Episode playEpisode() {
        return episode;
    }

    @Override
    public int playEpisodeIndex() {
        return episodeIndex;
    }

    @Override
    public boolean confirmPlay() {
        return false;
    }

    @Override
    public boolean takeListOpened() {
        return false;
    }

    @Override
    public boolean takeSourceSwitch() {
        return false;
    }

    @Override
    public boolean takeStar() {
        return false;
    }

    @Override
    public boolean takePlayRequest() {
        return false;
    }

    @Override
    public boolean closePlayPanel() {
        return false;
    }

    @Override
    public int playSourceGroup() {
        return -1;
    }

    @Override
    public boolean playChosenWatch() {
        return false;
    }

    @Override
    public boolean hasWatchSources() {
        return false;
    }

    @Override
    public boolean hasChosenWatch() {
        return false;
    }

    @Override
    public String chosenWatchTitle() {
        return "";
    }

    @Override
    public boolean watchScanDone() {
        return true;
    }

    @Override
    public boolean playLinesDone() {
        return true;
    }

    @Override
    public boolean hasNetworkSources() {
        return false;
    }

    @Override
    public boolean preferNetworkSource() {
        return false;
    }

    @Override
    public PlayHistory.Source preferredNetworkLine() {
        return null;
    }

    @Override
    public void runAfterWatchScan(Runnable next) {
        if (next != null) {
            next.run();
        }
        events.add("runAfterWatchScan");
    }

    @Override
    public void notePlaying(SourceCatalog.Episode item) {
        playing = item;
        events.add("notePlaying:" + (item == null ? "null" : item.url));
    }

    @Override
    public void clearPlaying() {
        playing = null;
        events.add("clearPlaying");
    }

    @Override
    public boolean isPlaying(SourceCatalog.Episode item) {
        return playing != null && playing == item;
    }

    @Override
    public int playingEpisodeIndex() {
        return playingIndex;
    }

    @Override
    public String playingEpisodeName() {
        return playing == null ? "" : playing.name;
    }

    boolean hasPicture;

    @Override
    public boolean playHasPicture() {
        return hasPicture;
    }

    @Override
    public long playPosition() {
        return position;
    }

    @Override
    public void noteSourceConnected() {
        sourceConnected++;
        events.add("sourceConnected");
    }

    @Override
    public void noteSourceFailed(boolean playbackStopped) {
        sourceFailed++;
        events.add("sourceFailed:" + playbackStopped);
    }

    @Override
    public boolean showDirectGroup() {
        directGroupShown = true;
        events.add("showDirectGroup");
        return true;
    }

    @Override
    public ViewGroup playWindow() {
        return play;
    }

    @Override
    public ViewGroup probeWindow() {
        return probe;
    }

    @Override
    public FrameLayout authHost() {
        return host;
    }

    @Override
    public String landscapeCover(String id) {
        return cover;
    }

    /** 最近一条 message 事件之后发生的所有事件里，有没有某个前缀。 */
    boolean sawEvent(String prefix) {
        for (String e : events) {
            if (e.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
