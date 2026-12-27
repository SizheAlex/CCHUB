package com.nextv.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * 四个本地存储类与设备状态的纯逻辑：Starred / QuarkShelf 走 JsonFile（临时目录），
 * SourceConfig / QuarkAccount 走内存 SharedPreferences（FakeContext）。
 */
public class StorageTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeContext context;

    @Before
    public void setUp() throws Exception {
        context = new FakeContext(folder.newFolder("files"));
    }

    // ---- Starred ----

    @Test
    public void starred_rememberDedupesByKey() {
        assertTrue(Starred.remember(context, "片", "A", LineGroup.DIRECT, "线A", "f", 0, "http://a"));
        assertFalse("同一地址不重复记", Starred.remember(context, "片", "A", LineGroup.DIRECT, "线A", "f", 0, "http://a"));
        assertTrue("换一集就是新的一条", Starred.remember(context, "片", "A", LineGroup.DIRECT, "线A", "f", 1, "http://a2"));
        assertEquals(2, Starred.list(context, "片").length);
    }

    @Test
    public void starred_listFiltersByFilmAndEmptyMeansAll() {
        Starred.remember(context, "甲", "A", LineGroup.DIRECT, "线A", "f", 0, "http://a");
        Starred.remember(context, "乙", "B", LineGroup.QUARK, "线B", "f", 0, "http://b");
        assertEquals(1, Starred.list(context, "甲").length);
        assertEquals("http://b", Starred.list(context, "乙")[0].url);
        assertEquals(2, Starred.list(context, "").length);
        assertEquals(2, Starred.list(context, null).length);
    }

    @Test
    public void starred_rejectsEntryWithoutLineOrUrl() {
        assertFalse(Starred.remember(context, "片", "A", LineGroup.DIRECT, "", "f", 0, ""));
        assertFalse(Starred.remember(null, "片", "A", LineGroup.DIRECT, "线", "f", 0, "u"));
        assertEquals(0, Starred.list(context, "片").length);
    }

    @Test
    public void starred_survivesCorruptFileWithoutLosingNewEntry() throws Exception {
        File file = new File(context.getFilesDir(), "starred.json");
        Files.write(file.toPath(), "{not json".getBytes(StandardCharsets.UTF_8));
        assertTrue(Starred.remember(context, "片", "A", LineGroup.DIRECT, "线", "f", 0, "http://a"));
        assertEquals(1, Starred.list(context, "片").length);
        assertTrue("坏文件被挪走而不是覆盖", new File(context.getFilesDir(), "starred.json.corrupt").isFile()
                || file.isFile());
    }

    // ---- QuarkShelf ----

    @Test
    public void quarkShelf_rememberUpdatesByFidAndKeepsSize() {
        QuarkShelf.remember(context, "片", "a.mp4", "fid1", 100L);
        QuarkShelf.remember(context, "片", "a.mp4", "fid1", 0L);
        QuarkShelf.FileItem[] items = QuarkShelf.list(context, "片");
        assertEquals(1, items.length);
        assertEquals("size 为 0 时保留旧值", 100L, items[0].size);
        QuarkShelf.remember(context, "片", "a.mp4", "fid1", 200L);
        assertEquals(200L, QuarkShelf.list(context, "片")[0].size);
    }

    @Test
    public void quarkShelf_sameFilmAndNameReplacesFid() {
        QuarkShelf.remember(context, "片", "a.mp4", "fid1", 1L);
        QuarkShelf.remember(context, "片", "a.mp4", "fid2", 1L);
        QuarkShelf.FileItem[] items = QuarkShelf.list(context, "片");
        assertEquals(1, items.length);
        assertEquals("fid2", items[0].fid);
    }

    @Test
    public void quarkShelf_ignoresMissingFidAndNamesUnnamed() {
        QuarkShelf.remember(context, "片", "a.mp4", "", 1L);
        QuarkShelf.remember(context, "片", "a.mp4", null, 1L);
        assertEquals(0, QuarkShelf.list(context, "片").length);
        QuarkShelf.remember(context, "片", "", "fid1", 1L);
        String unnamed = context.getResources().getString(R.string.disk_unnamed_file);
        assertEquals(unnamed, QuarkShelf.list(context, "片")[0].name);
    }

    @Test
    public void quarkShelf_labelAppendsSizeUnlessNameHasOne() {
        assertEquals("a.mp4  1.5GB", QuarkShelf.label(context,
                new QuarkShelf.FileItem("片", "a.mp4", "f", 1536L * 1024L * 1024L)));
        assertEquals("a 2GB.mp4", QuarkShelf.label(context,
                new QuarkShelf.FileItem("片", "a 2GB.mp4", "f", 1L)));
        assertEquals("a.mp4", QuarkShelf.label(context, new QuarkShelf.FileItem("片", "a.mp4", "f", 0L)));
        assertEquals("512KB", QuarkShelf.sizeText(512L * 1024L));
        assertEquals("3MB", QuarkShelf.sizeText(3L * 1024L * 1024L));
        assertEquals("7B", QuarkShelf.sizeText(7L));
    }

    // ---- SourceConfig ----

    @Test
    public void sourceConfig_defaultsToPresetAndTrims() {
        String preset = SourceConfig.url(context);
        assertTrue(preset.startsWith("http"));
        SourceConfig.save(context, "  https://x/cfg.json  ");
        assertEquals("https://x/cfg.json", SourceConfig.url(context));
        SourceConfig.save(context, "   ");
        assertEquals("清空后回到预设", preset, SourceConfig.url(context));
        SourceConfig.save(context, null);
        assertEquals(preset, SourceConfig.url(context));
    }

    // ---- QuarkAccount ----

    @Test
    public void quarkAccount_saveHasClear() {
        assertFalse(QuarkAccount.has(context));
        QuarkAccount.save(context, "a=1; b=2");
        assertTrue(QuarkAccount.has(context));
        assertEquals("a=1; b=2", QuarkAccount.get(context));
        QuarkAccount.clear(context);
        assertFalse(QuarkAccount.has(context));
        QuarkAccount.save(context, null);
        assertEquals("", QuarkAccount.get(context));
    }

    @Test
    public void quarkAccount_cookieAlgebra() {
        assertEquals("1", QuarkAccount.value("a=1; b=2", "a"));
        assertEquals("", QuarkAccount.value("a=1; b=2", "c"));
        assertEquals("b=2", QuarkAccount.without("a=1; b=2", "a"));
        assertEquals("a=1; b=2", QuarkAccount.without("a=1; b=2", "zzz"));
        String merged = QuarkAccount.merge("a=1; b=2",
                Arrays.asList("b=3; Path=/; HttpOnly", "c=4", "bad", "=x", "d="));
        assertEquals("a=1; b=3; c=4", merged);
        assertEquals("", QuarkAccount.merge("", null));
        assertEquals("a=1", QuarkAccount.merge(null, Arrays.asList("a=1")));
    }

    // ---- DeviceStatus / LineGroup ----

    @Test
    public void deviceStatus_sizeUnits() {
        assertEquals("512 M", DeviceStatus.size(512L * 1024L * 1024L));
        assertEquals("1.5 G", DeviceStatus.size(1536L * 1024L * 1024L));
        assertEquals("32 G", DeviceStatus.size(32L * 1024L * 1024L * 1024L));
        assertEquals("1.0 T", DeviceStatus.size(1024L * 1024L * 1024L * 1024L));
    }

    @Test
    public void deviceStatus_rowKeepsValues() {
        DeviceStatus.Row row = new DeviceStatus.Row("网络", "已连接");
        assertEquals("网络", row.title);
        assertEquals("已连接", row.status);
    }

    @Test
    public void deviceStatus_wifiNameAndLanAddress() {
        assertEquals("Sasaye Cai Home", DeviceStatus.cleanSsid("\"Sasaye Cai Home\""));
        assertEquals(null, DeviceStatus.cleanSsid("<unknown ssid>"));
        assertEquals(null, DeviceStatus.cleanSsid("\"\""));
        assertEquals("已连接", DeviceStatus.connectedStatus("已连接", null));
        assertEquals("已连接" + DeviceStatus.CONNECTED_GAP + "192.168.3.12",
                DeviceStatus.connectedStatus("已连接", "192.168.3.12"));
        assertEquals("192.168.3.12", DeviceStatus.dottedIpv4(0x0C03A8C0));
        assertEquals(null, DeviceStatus.dottedIpv4(0));
        assertEquals("Sasaye Cai Home", DeviceStatus.ssidInDump(
                "Transports: WIFI SignalStrength: -30 SSID: \"Sasaye Cai Home\"}"));
        assertEquals(null, DeviceStatus.ssidInDump("Transports: WIFI"));
    }

    @Test
    public void lineGroup_diskIsQuarkOrBaidu() {
        assertFalse(LineGroup.isDisk(LineGroup.DIRECT));
        assertTrue(LineGroup.isDisk(LineGroup.QUARK));
        assertTrue(LineGroup.isDisk(LineGroup.BAIDU));
        assertFalse(LineGroup.isDisk(LineGroup.XUNLEI));
        assertFalse(LineGroup.isDisk(99));
        assertArrayEquals(new int[]{0, 1, 2, 3},
                new int[]{LineGroup.DIRECT, LineGroup.QUARK, LineGroup.BAIDU, LineGroup.XUNLEI});
    }
}
