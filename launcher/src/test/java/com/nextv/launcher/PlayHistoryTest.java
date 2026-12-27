package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.json.JSONArray;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 纯 JVM 下跑 PlayHistory：依赖 build.gradle 里的 {@code unitTests.returnDefaultValues = true}，
 * 让 ContextWrapper(null)、Log、Handler(Looper.getMainLooper()) 这些 android.jar 的桩方法变成空操作。
 * remember 是异步的，这里通过反射拿到 PlayHistory 的单线程 EXECUTOR，提交一个空任务并等它完成来“排空”队列
 * （MAIN.post(done) 在 JVM 上是空操作，不能靠 done 回调）。
 */
public class PlayHistoryTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() throws Exception {
        context = new FakeContext(folder.newFolder("files"));
        // PlayHistory 的内存快照是进程级静态变量；每个用例都从干净状态开始。
        setStatic("cache", null);
        setStatic("sourcesCache", null);
    }

    private static void setStatic(String name, Object value) throws Exception {
        Field field = PlayHistory.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    /** 等 PlayHistory 的后台队列把之前提交的任务都跑完。 */
    private static void drain() throws Exception {
        Field field = PlayHistory.class.getDeclaredField("EXECUTOR");
        field.setAccessible(true);
        ExecutorService executor = (ExecutorService) field.get(null);
        executor.submit(new Runnable() {
            @Override
            public void run() {
            }
        }).get(10, TimeUnit.SECONDS);
    }

    private static LauncherContent.Card card(String id, String title) {
        return new LauncherContent.Card(title, null, false, null, false, 0, null,
                id, "2024", null, null, null, null, null, null);
    }

    private JSONArray index() {
        JsonFile file = new JsonFile(new File(new File(context.getFilesDir(), "play-history"), "index.json"));
        JSONArray items = file.readArray();
        assertNotNull(items);
        return items;
    }

    @Test
    public void remember_sameIdKeepsOneEntryAtFront() throws Exception {
        PlayHistory.remember(context, card("a", "甲"), "", 0, 0L, null);
        PlayHistory.remember(context, card("b", "乙"), "", 0, 0L, null);
        PlayHistory.remember(context, card("a", "甲"), "", 1, 0L, null);
        drain();
        JSONArray items = index();
        assertEquals(2, items.length());
        assertEquals("a", items.getJSONObject(0).getString("id"));
        assertEquals("b", items.getJSONObject(1).getString("id"));
        LauncherContent.Card[] cards = PlayHistory.load(context);
        assertEquals(2, cards.length);
        assertEquals("甲", cards[0].title);
        assertEquals("a", cards[0].id);
        assertEquals("第 2 集", cards[0].source);
        assertEquals("观看至 第 2 集", cards[0].progress);
    }

    @Test
    public void remember_trimsToLimit() throws Exception {
        for (int i = 0; i < 45; i++) {
            PlayHistory.remember(context, card("id" + i, "片" + i), "", 0, 0L, null);
        }
        drain();
        JSONArray items = index();
        assertEquals(40, items.length());
        assertEquals("id44", items.getJSONObject(0).getString("id"));
        assertEquals("id5", items.getJSONObject(39).getString("id"));
        assertEquals(0, PlayHistory.episode(context, "id0"));
        assertEquals(0L, PlayHistory.position(context, "id4"));
        assertEquals(40, PlayHistory.load(context).length);
    }

    @Test
    public void remember_readsBackEpisodePositionAndName() throws Exception {
        PlayHistory.remember(context, card("a", "甲"), "", 3, "第四集 大结局", 90000L, null);
        drain();
        assertEquals(3, PlayHistory.episode(context, "a"));
        assertEquals(90000L, PlayHistory.position(context, "a"));
        assertEquals("第四集 大结局", PlayHistory.episodeName(context, "a"));
        assertEquals("第四集 大结局", PlayHistory.load(context)[0].source);
        assertEquals("观看至 第四集 大结局", PlayHistory.load(context)[0].progress);
        // 未知 id 返回默认值
        assertEquals(0, PlayHistory.episode(context, "zzz"));
        assertEquals(0L, PlayHistory.position(context, "zzz"));
        assertEquals("", PlayHistory.episodeName(context, "zzz"));
    }

    @Test
    public void remember_negativePositionKeepsOldProgress() throws Exception {
        PlayHistory.remember(context, card("a", "甲"), "", 2, 60000L, null);
        drain();
        PlayHistory.remember(context, card("a", "甲"), "", -1, -1L, null);
        drain();
        assertEquals(60000L, PlayHistory.position(context, "a"));
        assertEquals(2, PlayHistory.episode(context, "a"));
        assertEquals(1, index().length());
    }

    @Test
    public void load_emptyHistoryShowsPlaceholder() {
        LauncherContent.Card[] cards = PlayHistory.load(context);
        assertEquals(1, cards.length);
        assertEquals("还没有播放记录", cards[0].title);
    }

    @Test
    public void remember_ignoresCardWithoutId() throws Exception {
        PlayHistory.remember(context, new LauncherContent.Card("无 id", null, false), "", 0, 0L, null);
        PlayHistory.remember(context, null, "", 0, 0L, null);
        drain();
        assertTrue(PlayHistory.load(context)[0].title.equals("还没有播放记录"));
    }

    @Test
    public void load_watchTextUsesEpisodeAndPercent() throws Exception {
        PlayHistory.remember(context, card("a", "甲"), "", 118, "第119集", 5000L, 10000L, null);
        drain();
        assertEquals("观看至 第119集 50%", PlayHistory.load(context)[0].progress);
    }

    @Test
    public void load_hidesWatchTextWhenExternalHasNoEpisodeOrDuration() throws Exception {
        LauncherContent.Card external = new LauncherContent.Card(
                "乙", null, false, null, true, 0, null,
                "ktcp:1", "", null, null, null, null, null, null,
                "com.ktcp.video", "intent://open");
        PlayHistory.remember(context, external, "", 0, "", 0L, null);
        drain();
        assertEquals("", PlayHistory.load(context)[0].progress);
    }

    @Test
    public void rememberSource_roundTrips() throws Exception {
        SourceCatalog.PlayLine line = new SourceCatalog.PlayLine("线路一", 1, "key1", "qq", "", null);
        PlayHistory.rememberSource(context, card("a", "甲"), line);
        drain();
        PlayHistory.Source saved = PlayHistory.source(context, "甲", "2024");
        assertNotNull(saved);
        assertEquals(1, saved.group);
        assertEquals("线路一", saved.name);
        assertEquals("qq", saved.flag);
        assertEquals("key1", saved.sourceKey);
        // 没给年份也能按片名找到
        assertNotNull(PlayHistory.source(context, "甲", ""));
        // 年份不同时退回无年份记录
        assertNotNull(PlayHistory.source(context, "甲", "1999"));
    }
}
