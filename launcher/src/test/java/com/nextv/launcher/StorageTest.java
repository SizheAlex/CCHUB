package com.nextv.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Arrays;

/**
 * SourceConfig / QuarkAccount 走内存 SharedPreferences（FakeContext），
 * 以及 DeviceStatus / LineGroup 的纯逻辑。
 */
public class StorageTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private FakeContext context;

    @Before
    public void setUp() throws Exception {
        context = new FakeContext(folder.newFolder("files"));
    }

    // ---- SourceConfig ----

    @Test
    public void sourceConfig_defaultsToEmptyAndTrims() {
        assertEquals("", SourceConfig.url(context));
        SourceConfig.save(context, "  https://x/cfg.json  ");
        assertEquals("https://x/cfg.json", SourceConfig.url(context));
        SourceConfig.save(context, "   ");
        assertEquals("", SourceConfig.url(context));
        SourceConfig.save(context, null);
        assertEquals("", SourceConfig.url(context));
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
        assertEquals("已连接" + DeviceStatus.CONNECTED_GAP + "192.0.2.12",
                DeviceStatus.connectedStatus("已连接", "192.0.2.12"));
        assertEquals("192.0.2.12", DeviceStatus.dottedIpv4(0x0C0200C0));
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
