package com.nextv.launcher;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * “当前这一次播放”的全部状态。{@link LauncherActivity} 开始一部影片时新建一个，关掉播放页时整体丢弃，
 * 不再有散落在 Activity 里、需要逐个记得清零的字段。
 * <p>
 * 两组令牌：
 * <ul>
 *   <li>{@link #playToken} —— 每次向播放器提交新地址时 +1，旧回调拿着过期的 token 回来就被忽略；</li>
 *   <li>{@link #probeGeneration} / {@link #probeAttempt} —— 后台逐条试连直连线路（探测）的代际，
 *       取消探测时 +1，探测流程里所有回调都要核对。</li>
 * </ul>
 */
final class PlaySession {
    /** 正在播的影片卡片，历史记录按它的 id 写。 */
    final LauncherContent.Card card;

    // ---- 续播 ----
    int resumeEpisode;
    long resumeAt;
    String resumeName = "";

    // ---- 播放器 ----
    boolean open;
    int playToken;
    /** 换源时从这个位置接着播；只在同一次会话内有效。 */
    long sourcePosition;

    // ---- 探测（逐条试直连线路） ----
    boolean probing;
    boolean probeBusy;
    int probeGeneration;
    int probeAttempt;
    boolean probeSearchDone;
    boolean probeFocused;
    SourceCatalog.PlayLine[] probeLines = new SourceCatalog.PlayLine[0];
    final ArrayList<SourceCatalog.PlayLine> probeQueue = new ArrayList<SourceCatalog.PlayLine>();
    private final ArrayList<String> probeFailureNames = new ArrayList<String>();
    private final ArrayList<String> probeFailureReasons = new ArrayList<String>();
    final HashSet<String> probeSeen = new HashSet<String>();

    // ---- 上次播通的源。有记录时只重播这一条；播失败就回到选源列表，不再改试别的线路 ----
    boolean preferSaved;
    /** 这次是在重播历史源；解析或开播失败时打开选源列表。 */
    boolean chooseOnFail;
    /** CCHub 交过来的线路和集数。搜到这条就开播一次，之后清空。 */
    PlayHistory.Source wanted;
    int wantedEpisode = -1;
    /** CCHub 选定的分类（LineGroup）。自动寻源只试这一组；-1 时先历史源再直连。 */
    int wantedGroup = -1;
    /** 已经停在选源列表，等用户自己选。 */
    boolean choosing;
    int savedGroup = -1;
    String savedName = "";
    String savedFlag = "";
    String savedKey = "";

    /** 正在等网盘授权（扫码）。为 true 时登录成功的回调不要自动开播，由等待方自己接管。 */
    boolean diskArmed;

    /** 这一条线路已经认准的封装。换线路或换片时清掉。 */
    String container = "";
    String containerLine = "";

    PlaySession(LauncherContent.Card card) {
        this.card = card;
    }

    /** 这个 token 还是最新的，且播放页仍然开着。 */
    boolean live(int token) {
        return open && token == playToken;
    }

    /** 探测请求仍是最新的且探测还在进行。 */
    boolean probeLive(int request) {
        return probing && request == probeGeneration;
    }

    /** 探测请求与单次尝试都仍有效。 */
    boolean probeLive(int request, int attempt) {
        return probeLive(request) && attempt == probeAttempt;
    }

    int nextPlayToken() {
        return ++playToken;
    }

    void rememberSaved(PlayHistory.Source saved) {
        preferSaved = saved != null;
        savedGroup = saved == null ? -1 : saved.group;
        savedName = saved == null ? "" : saved.name;
        savedFlag = saved == null ? "" : saved.flag;
        savedKey = saved == null ? "" : saved.sourceKey;
    }

    SourceCatalog.PlayLine matchSaved(SourceCatalog.PlayLine[] lines) {
        if (lines == null) {
            return null;
        }
        for (int i = 0; i < lines.length; i++) {
            SourceCatalog.PlayLine line = lines[i];
            if (line == null || line.group != savedGroup) {
                continue;
            }
            String wanted = FilmMatcher.sourceFlag(savedFlag);
            String found = FilmMatcher.sourceFlag(line.flag);
            boolean sameKey = savedKey.length() > 0 && savedKey.equals(line.sourceKey) && wanted.equals(found);
            boolean sameName = savedName.length() > 0 && wanted.equals(found)
                    && sourceLabel(savedName, savedFlag).equals(sourceLabel(line.name, line.flag));
            if (sameKey || sameName) {
                return line;
            }
        }
        return null;
    }

    /** 名字末尾带着线路名时剥掉，方便「原画 01」和合并后的「原画」对上。 */
    private static String sourceLabel(String name, String flag) {
        if (name == null) {
            return "";
        }
        String mark = " · " + (flag == null ? "" : flag);
        if (flag != null && flag.length() > 0 && name.endsWith(mark)) {
            return name.substring(0, name.length() - mark.length());
        }
        return name;
    }

    static String lineKey(SourceCatalog.PlayLine line) {
        if (line == null) {
            return "";
        }
        return line.group + "\n" + (line.sourceKey == null ? "" : line.sourceKey)
                + "\n" + (line.flag == null ? "" : line.flag);
    }

    /** 同一条线路再播时带上认准的封装；线路变了就原样返回。 */
    String applyContainer(String lineKey, String headers) {
        if (container.length() == 0 || lineKey == null || !lineKey.equals(containerLine)) {
            return headers;
        }
        return PlayHeaders.merge(headers, container);
    }

    void rememberContainer(String lineKey, String headers) {
        String format = PlayHeaders.formatOf(headers);
        if (format.length() == 0 || lineKey == null || lineKey.length() == 0) {
            return;
        }
        container = format;
        containerLine = lineKey;
    }

    void clearContainer() {
        container = "";
        containerLine = "";
    }

    /** 记下一条没播成的原因。相同原因并到同一行，避免把同一句刷满屏幕。 */
    void noteProbeFailure(String source, String message) {
        String reason = message == null ? "" : message.trim();
        if (reason.length() == 0) {
            reason = "没有给出原因";
        }
        String name = source == null ? "" : source.trim();
        if (name.length() == 0) {
            name = "这个源";
        }
        for (int i = 0; i < probeFailureReasons.size(); i++) {
            if (reason.equals(probeFailureReasons.get(i))) {
                String names = probeFailureNames.get(i);
                if (names.length() < 48 && names.indexOf(name) < 0) {
                    probeFailureNames.set(i, names + "、" + name);
                }
                return;
            }
        }
        probeFailureNames.add(name);
        probeFailureReasons.add(reason);
    }

    /** 探测结束后给画面看的原因。没有记录时返回空。 */
    String probeFailureText() {
        if (probeFailureReasons.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        int count = Math.min(probeFailureReasons.size(), 5);
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(probeFailureNames.get(i)).append("：").append(probeFailureReasons.get(i));
        }
        if (probeFailureReasons.size() > count) {
            text.append("\n还有 ").append(probeFailureReasons.size() - count).append(" 种原因");
        }
        return text.toString();
    }

    /** 把一条线路排进探测队列；同一地址只排一次。 */
    void offerProbe(SourceCatalog.PlayLine line, SourceCatalog.Episode episode) {
        String id = line.sourceKey + "\n" + line.flag + "\n" + episode.url;
        if (probeSeen.add(id)) {
            probeQueue.add(line);
        }
    }

    /** 停止探测并让所有在途的探测回调失效。 */
    void cancelProbe() {
        probing = false;
        probeBusy = false;
        probeGeneration += 1;
        diskArmed = false;
    }

    /** 关闭播放页：让所有在途回调失效。 */
    void close() {
        open = false;
        playToken += 1;
        cancelProbe();
        sourcePosition = 0L;
        clearContainer();
    }
}
