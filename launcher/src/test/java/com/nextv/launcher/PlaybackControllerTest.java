package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import xyz.doikki.videoplayer.exo.PlayStatus;

/**
 * 播放状态机：探测 → 开播 → 换源 → 网盘，用 {@link FakeKernel} 按脚本回调、{@link StubPlayScreen} 记录 UI 动作。
 * <p>
 * 纯 JVM：{@code Handler}、{@code Toast}、{@code View} 都是 returnDefaultValues 的桩；
 * 流程里所有线程切换走 {@link Tasks}，这里换成同步执行器，所以每个 {@code controller.xxx()} 调用返回时
 * 该发生的回调都已经发生，断言不需要等待。
 */
public class PlaybackControllerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeKernel kernel;
    private StubPlayScreen screen;
    private FakeActivity activity;
    private PlaybackController controller;

    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    @Before
    public void setUp() throws Exception {
        // PlayHistory 的内存快照是进程级静态变量，上一个用例记下的“上次用的源”会让探测优先试它；
        // 先等它的后台队列排空，再清掉快照，每个用例都从没有历史开始。
        drainHistory();
        resetHistory();
        FakeContext context = new FakeContext(folder.newFolder("files"));
        activity = new FakeActivity(context);
        kernel = new FakeKernel();
        SourceCatalog.install(kernel);
        Tasks.install(DIRECT, DIRECT);
        screen = new StubPlayScreen();
        controller = new PlaybackController(activity, screen, new Handler(), null);
    }

    @After
    public void tearDown() throws Exception {
        drainHistory();
        SourceCatalog.install(null);
        Tasks.install(null, null);
    }

    private static void resetHistory() throws Exception {
        for (String name : new String[]{"cache", "sourcesCache"}) {
            Field field = PlayHistory.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, null);
        }
    }

    private static void drainHistory() throws Exception {
        Field field = PlayHistory.class.getDeclaredField("EXECUTOR");
        field.setAccessible(true);
        ExecutorService executor = (ExecutorService) field.get(null);
        executor.submit(new Runnable() {
            @Override
            public void run() {
            }
        }).get(10, TimeUnit.SECONDS);
    }

    // ---- 构造数据 ----

    private static LauncherContent.Card card(String id, String title) {
        return new LauncherContent.Card(title, null, false, null, false, 0, null,
                id, "2024", null, null, null, null, null, null);
    }

    private static SourceCatalog.Episode episode(String url, String key) {
        return new SourceCatalog.Episode("第1集", url, key, "flag-" + key);
    }

    private static SourceCatalog.PlayLine direct(String name, String key, String... urls) {
        SourceCatalog.Episode[] eps = new SourceCatalog.Episode[urls.length];
        for (int i = 0; i < urls.length; i++) {
            eps[i] = new SourceCatalog.Episode("第" + (i + 1) + "集", urls[i], key, "flag-" + key);
        }
        return new SourceCatalog.PlayLine(name, LineGroup.DIRECT, key, "flag-" + key, "", eps);
    }

    private static SourceCatalog.PlayLine quark(String name, String key, String url) {
        return new SourceCatalog.PlayLine(name, LineGroup.QUARK, key, "flag-" + key, "",
                new SourceCatalog.Episode[]{episode(url, key)});
    }

    private int count(String prefix) {
        int n = 0;
        for (String c : kernel.calls) {
            if (c.startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    // ---- 探测 ----

    @Test
    public void firstOpenWaitsInSourceList() {
        SourceCatalog.PlayLine a = direct("A", "a", "ep-a");
        SourceCatalog.PlayLine b = direct("B", "b", "ep-b");
        kernel.lines = new SourceCatalog.PlayLine[]{a, b};
        kernel.script("ep-a", FakeKernel.Script.connects("http://a/x"));
        kernel.script("ep-b", FakeKernel.Script.connects("http://b/x"));

        controller.begin(card("id1", "片"), true, false);

        assertTrue(controller.isOpen());
        assertFalse(controller.isProbing());
        assertTrue(screen.sawEvent("openSourceList"));
        assertTrue(screen.linesDone);
        assertEquals(2, screen.lines.length);
        assertEquals(0, count("resolve:ep-a"));
        assertEquals(0, count("resolve:ep-b"));
        assertNull(screen.playing);
    }

    // ---- 用户手选与探测的竞争 ----

    @Test
    public void userChoiceCancelsProbeAndLateProbeCallbackIsIgnored() {
        SourceCatalog.PlayLine a = direct("A", "a", "ep-a");
        SourceCatalog.PlayLine b = direct("B", "b", "ep-b");
        kernel.lines = new SourceCatalog.PlayLine[]{a, b};
        kernel.script("ep-a", FakeKernel.Script.connects("http://a/x"));
        kernel.script("ep-b", FakeKernel.Script.connects("http://b/x"));

        controller.begin(card("id1", "片"), true, false);
        assertFalse(controller.isProbing());
        assertTrue(screen.sawEvent("openSourceList"));

        screen.selection = b;
        screen.episode = b.episodes[0];
        controller.choosePlay();

        assertEquals("ep-b", screen.playing.url);
        assertEquals("http://b/x", kernel.lastPlayUrl);
        assertEquals(0, count("play:http://a/x"));
    }

    @Test
    public void choosePlay_noEpisodeOnlyToasts() {
        beginConnected();
        screen.selection = direct("X", "x");
        screen.episode = null;
        int plays = count("play:");

        controller.choosePlay();

        assertEquals(plays, count("play:"));
    }

    @Test
    public void choosePlay_alreadyPlayingJustHidesChrome() {
        SourceCatalog.PlayLine b = beginConnected();
        screen.selection = b;
        screen.episode = screen.playing;
        int plays = count("play:");

        controller.choosePlay();

        assertEquals(plays, count("play:"));
        assertTrue(screen.sawEvent("hidePlayChrome"));
    }

    // ---- 换源 ----

    @Test
    public void switchSource_resumesFromCurrentPosition() {
        beginConnected();
        SourceCatalog.PlayLine c = direct("C", "c", "ep-c");
        kernel.script("ep-c", FakeKernel.Script.connects("http://c/x"));
        screen.selection = c;
        screen.episode = c.episodes[0];
        screen.position = 61000L;

        controller.switchSource();

        assertEquals("http://c/x", kernel.lastPlayUrl);
        assertEquals(61000L, kernel.lastPlayStart);
        assertEquals("ep-c", screen.playing.url);
        assertTrue(screen.sourceConnected > 0);
    }

    @Test
    public void switchSource_resolveFailureShowsMessageKeepsPlaying() {
        beginConnected();
        String before = kernel.lastPlayUrl;
        SourceCatalog.PlayLine c = direct("C", "c", "ep-c");
        kernel.script("ep-c", FakeKernel.Script.resolveFails("解析失败"));
        screen.selection = c;
        screen.episode = c.episodes[0];

        controller.switchSource();

        assertEquals(before, kernel.lastPlayUrl);
        assertEquals("解析失败", screen.message);
        assertTrue(screen.sourceFailed > 0);
    }

    @Test
    public void switchSource_withoutUrlFailsFast() {
        beginConnected();
        SourceCatalog.PlayLine c = new SourceCatalog.PlayLine("C", LineGroup.DIRECT, "c", "f", "",
                new SourceCatalog.Episode[]{new SourceCatalog.Episode("x", "", "c", "f")});
        screen.selection = c;
        screen.episode = c.episodes[0];
        int plays = count("play:");

        controller.switchSource();

        assertEquals(plays, count("play:"));
        assertTrue(screen.sourceFailed > 0);
    }

    // ---- 网盘 ----

    @Test
    public void disk_notLoggedInAsksForAuthAndCancelIsQuiet() {
        beginConnected();
        SourceCatalog.PlayLine q = quark("Q", "q", "share-q");
        kernel.diskLoggedIn = false;
        screen.selection = q;
        screen.episode = q.episodes[0];

        controller.choosePlay();

        assertEquals(1, count("diskAuth:soft"));
        // 用户取消扫码：按“已取消夸克授权”静默处理，不弹错误。
        assertEquals("", screen.message);
        assertEquals(0, count("diskLocate"));
    }

    @Test
    public void switchSource_diskContinuesSameEpisodeAndPosition() {
        beginConnected();
        SourceCatalog.Episode[] episodes = new SourceCatalog.Episode[]{
                new SourceCatalog.Episode("第1集", "q1", "q", "flag-q"),
                new SourceCatalog.Episode("第2集", "q2", "q", "flag-q"),
                new SourceCatalog.Episode("第3集", "q3", "q", "flag-q")
        };
        SourceCatalog.PlayLine q = new SourceCatalog.PlayLine("Q", LineGroup.QUARK, "q", "flag-q", "", episodes);
        QuarkAccount.save(activity, "cookie=1");
        kernel.diskLoggedIn = true;
        kernel.script("q2", FakeKernel.Script.connects("http://127.0.0.1/q2.mp4"));
        screen.selection = q;
        screen.episode = episodes[0];
        screen.episodeIndex = 0;
        screen.playing = new SourceCatalog.Episode("第2集", "ep-b", "b", "flag-b");
        screen.playingIndex = 1;
        screen.position = 61000L;

        controller.switchSource();

        assertEquals(1, count("diskLocate:q2"));
        assertEquals("http://127.0.0.1/q2.mp4", kernel.lastPlayUrl);
        assertEquals(61000L, kernel.lastPlayStart);
        assertEquals("q2", screen.playing.url);
        assertEquals(1, screen.focusedEpisode);
    }

    @Test
    public void disk_loggedInLocatesAndPlaysWithLongTimeout() {
        beginConnected();
        SourceCatalog.PlayLine q = quark("Q", "q", "share-q");
        QuarkAccount.save(activity, "cookie=1");
        kernel.diskLoggedIn = true;
        kernel.script("share-q", FakeKernel.Script.connects("http://127.0.0.1/q.mp4"));
        screen.selection = q;
        screen.episode = q.episodes[0];

        controller.choosePlay();

        assertEquals(1, count("diskPublish:q"));
        assertEquals(1, count("diskLocate:share-q"));
        assertEquals("http://127.0.0.1/q.mp4", kernel.lastPlayUrl);
        assertEquals(DiskFlow.DISK_TIMEOUT, kernel.lastPlayTimeout);
        assertEquals("share-q", screen.playing.url);
    }

    @Test
    public void disk_playerFailureFallsBackToDirectGroup() {
        beginConnected();
        SourceCatalog.PlayLine q = quark("Q", "q", "share-q");
        QuarkAccount.save(activity, "cookie=1");
        kernel.diskLoggedIn = true;
        kernel.script("share-q", FakeKernel.Script.playFails("http://127.0.0.1/q.mp4", "timeout"));
        screen.selection = q;
        screen.episode = q.episodes[0];

        controller.choosePlay();

        assertTrue("网盘播放失败要切回直连分组", screen.directGroupShown);
        assertEquals(activity.getResources().getString(R.string.disk_unreachable), screen.message);
        assertNull(screen.playing);
    }

    @Test
    public void disk_locateFailureShowsKernelMessage() {
        beginConnected();
        SourceCatalog.PlayLine q = quark("Q", "q", "share-q");
        QuarkAccount.save(activity, "cookie=1");
        kernel.diskLoggedIn = true;
        kernel.script("share-q", FakeKernel.Script.resolveFails("未识别出可转存的文件"));
        screen.selection = q;
        screen.episode = q.episodes[0];

        controller.choosePlay();

        assertEquals("未识别出可转存的文件", screen.message);
        assertTrue(screen.sourceFailed > 0);
    }

    // ---- 关闭与生命周期 ----

    @Test
    public void close_ignoresLateCallbacks() {
        SourceCatalog.PlayLine a = direct("A", "a", "ep-a");
        kernel.lines = new SourceCatalog.PlayLine[]{a};
        kernel.script("ep-a", FakeKernel.Script.connects("http://a/x"));
        kernel.hold = true;
        controller.begin(card("id1", "片"), true, false);
        kernel.release(); // lines

        screen.hidePlayReturns = true;
        assertTrue(controller.close());
        assertFalse(controller.isOpen());
        assertFalse(controller.isProbing());
        assertEquals(1, count("cancelLines"));
        assertEquals(1, count("diskAuthDismiss"));

        int events = screen.events.size();
        kernel.release(); // resolve 迟到
        kernel.release();
        assertEquals("关闭后的回调不能再碰界面", events, screen.events.size());
        assertNull(screen.playing);
    }

    @Test
    public void beginTwice_secondSessionWins() {
        SourceCatalog.PlayLine a = direct("A", "a", "ep-a");
        SourceCatalog.PlayLine b = direct("B", "b", "ep-b");
        kernel.script("ep-a", FakeKernel.Script.connects("http://a/x"));
        kernel.script("ep-b", FakeKernel.Script.connects("http://b/x"));

        kernel.lines = new SourceCatalog.PlayLine[]{a};
        kernel.hold = true;
        controller.begin(card("id1", "甲"), true, false);

        kernel.lines = new SourceCatalog.PlayLine[]{b};
        kernel.hold = false;
        controller.begin(card("id2", "乙"), true, false);
        assertEquals("乙", screen.title);
        assertNull(screen.playing);

        kernel.release(); // 甲的线路结果迟到，不能把播放抢回去
        assertEquals("乙", screen.title);
        assertNull(screen.playing);
        assertEquals(0, count("play:http://a/x"));
    }

    @Test
    public void bufferingTogglesMessage() {
        beginConnected();
        screen.hasPicture = true;
        kernel.lastPlayListener.onBuffer(true);
        assertEquals(activity.getResources().getString(R.string.play_buffering), screen.message);
        kernel.lastPlayListener.onBuffer(false);
        assertEquals("", screen.message);
    }

    @Test
    public void connectedWithoutPictureKeepsThePreparingMessage() {
        beginConnected();
        controller.checkPictureNow();
        assertEquals(activity.getResources().getString(R.string.play_preparing_picture), screen.message);
        screen.hasPicture = true;
        controller.checkPictureNow();
        assertEquals("", screen.message);
        assertFalse(screen.events.contains("openSourceList"));
    }

    @Test
    public void statusNamesTheStepUntilPicture() {
        beginConnected();
        kernel.lastPlayListener.onStatus(PlayStatus.AUDIO);
        assertEquals(activity.getResources().getString(R.string.play_steer_audio), screen.message);
        screen.message = "";
        controller.checkPictureNow();
        assertEquals(activity.getResources().getString(R.string.play_steer_audio), screen.message);
        kernel.lastPlayListener.onStatus(PlayStatus.BASE);
        assertEquals(activity.getResources().getString(R.string.play_picture_base), screen.message);
        kernel.lastPlayListener.onBuffer(true);
        assertEquals(activity.getResources().getString(R.string.play_buffering), screen.message);
        kernel.lastPlayListener.onBuffer(false);
        assertEquals(activity.getResources().getString(R.string.play_picture_base), screen.message);
        screen.hasPicture = true;
        controller.checkPictureNow();
        assertEquals("", screen.message);
        kernel.lastPlayListener.onStatus(PlayStatus.VIDEO);
        assertEquals("", screen.message);
    }

    @Test
    public void noPictureReturnsToSourceList() {
        beginConnected();
        for (int i = 0; i < 29; i++) {
            controller.checkPictureNow();
        }
        assertFalse(screen.events.contains("openSourceList"));
        controller.checkPictureNow();
        assertTrue(screen.events.contains("openSourceList"));
        assertEquals(activity.getResources().getString(R.string.play_no_picture), screen.message);
    }

    @Test
    public void onPauseStopsProgressTickOnlyWhenOpen() {
        controller.onPause();
        controller.onResume();
        assertFalse(controller.isOpen());
    }

    // ---- 辅助 ----

    /** 第一次打开后由用户选中直连线路，处于已开播状态。 */
    private SourceCatalog.PlayLine beginConnected() {
        SourceCatalog.PlayLine b = direct("B", "b", "ep-b");
        kernel.lines = new SourceCatalog.PlayLine[]{b};
        kernel.script("ep-b", FakeKernel.Script.connects("http://b/x"));
        controller.begin(card("id1", "片"), true, false);
        screen.selection = b;
        screen.episode = b.episodes[0];
        screen.episodeIndex = 0;
        controller.choosePlay();
        assertTrue(controller.isOpen());
        assertEquals("ep-b", screen.playing.url);
        screen.playingIndex = 0;
        screen.events.clear();
        screen.message = "";
        return b;
    }
}
