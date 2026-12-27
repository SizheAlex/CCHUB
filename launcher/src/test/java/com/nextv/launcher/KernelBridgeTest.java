package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Kernel 桥接层：DiskLocation 三种结果互斥、NullKernel 的降级值、SourceCatalog.install() 注入。
 * 纯 JVM；Android 类在 returnDefaultValues 下为空实现。
 */
public class KernelBridgeTest {

    @After
    public void tearDown() {
        SourceCatalog.install(null);
    }

    // ---- DiskLocation ----

    @Test
    public void toKeepHasShareOnly() {
        DiskLocation d = DiskLocation.toKeep("https://pan.quark.cn/s/abc", "raw");
        assertTrue(d.hasShare());
        assertFalse(d.hasPlayUrl());
        assertEquals("", d.message);
        assertEquals("raw", d.spiderMessage);
    }

    @Test
    public void toPlayHasPlayUrlOnly() {
        DiskLocation d = DiskLocation.toPlay("http://127.0.0.1/x.mp4", "{\"Cookie\":\"a\"}", "");
        assertFalse(d.hasShare());
        assertTrue(d.hasPlayUrl());
        assertEquals("{\"Cookie\":\"a\"}", d.playHeaders);
    }

    @Test
    public void failedHasMessageOnly() {
        DiskLocation d = DiskLocation.failed("未识别出可转存的文件", "cookie invalid");
        assertFalse(d.hasShare());
        assertFalse(d.hasPlayUrl());
        assertEquals("未识别出可转存的文件", d.message);
        assertEquals("cookie invalid", d.spiderMessage);
    }

    @Test
    public void nullsAreNormalisedToEmpty() {
        DiskLocation d = DiskLocation.toKeep(null, null);
        assertEquals("", d.share);
        assertEquals("", d.spiderMessage);
        assertFalse(d.hasShare());
        d = DiskLocation.toPlay(null, null, null);
        assertEquals("", d.playUrl);
        assertEquals("", d.playHeaders);
        assertFalse(d.hasPlayUrl());
    }

    // ---- NullKernel 降级值 ----

    @Test
    public void nullKernelQueriesReturnNothing() {
        NullKernel k = new NullKernel();
        assertEquals(0L, k.position(null));
        assertEquals(0L, k.duration(null));
        assertFalse(k.playing(null));
        assertFalse(k.paused(null));
        assertFalse(k.diskAuthVisible());
        assertFalse(k.diskLine(null, null));
        assertNull(k.diskShare("https://pan.quark.cn/s/abc", ""));
    }

    @Test
    public void nullKernelDiskLocateReportsMissing() {
        DiskLocation d = new NullKernel().diskLocate(null, null, 0);
        assertNotNull(d);
        assertFalse(d.hasShare());
        assertFalse(d.hasPlayUrl());
        assertEquals(SourceCatalog.MISSING, d.message);
    }

    @Test
    public void nullKernelToleratesNullActivityAndListener() {
        NullKernel k = new NullKernel();
        // 旧版反射降级在 activity 或 listener 为 null 时静默返回；这里不能 NPE。
        k.load(null, "u", null);
        k.videos(null, "c", null);
        k.detail(null, "id", null);
        k.backdrops(null, "id", null);
        k.lines(null, "t", "y", null);
        k.resolve(null, "k", "f", "u", null);
        k.diskAuth(null, null, false, null);
        k.diskKeep(null, "s", 0, "f", null);
        k.diskTransfer(null, "s", 0, "f", null);
        k.diskPlaySaved(null, "fid", null);
        k.play(null, "u", "", null, 1000, 0L);
        k.stop(null);
        k.pause(null);
        k.resume(null);
        k.seekTo(null, 0L);
        k.cancelSearch();
        k.cancelLines();
        k.diskAuthCancel();
        k.diskAuthConceal();
        k.diskAuthDismiss();
        k.setDiskLoggedIn(null);
        k.diskPublish(null, "k");
    }

    // ---- SourceCatalog.install ----

    @Test
    public void installedKernelIsUsedByFacade() {
        final List<String> calls = new ArrayList<String>();
        Kernel fake = new NullKernel() {
            @Override
            public long position(android.view.ViewGroup window) {
                calls.add("position");
                return 4242L;
            }

            @Override
            public boolean diskLine(SourceCatalog.PlayLine line, SourceCatalog.Episode episode) {
                calls.add("diskLine");
                return true;
            }
        };
        SourceCatalog.install(fake);
        assertSame(fake, SourceCatalog.kernel());
        assertEquals(4242L, SourceCatalog.position(null));
        assertTrue(SourceCatalog.diskLine(null, null));
        assertEquals(2, calls.size());
    }

    @Test
    public void installNullRestoresDefaultLoading() {
        NullKernel injected = new NullKernel();
        SourceCatalog.install(injected);
        assertSame(injected, SourceCatalog.kernel());
        SourceCatalog.install(null);
        // 恢复默认加载后不能再拿到注入的那个实例，且加载过程不抛异常。
        // 测试在 tvbox 工程里跑时 classpath 上有 TvBoxKernel，纯 launcher 工程里没有；两种都合法。
        Kernel loaded = SourceCatalog.kernel();
        assertNotNull(loaded);
        assertTrue(loaded != injected);
        assertEquals(!(loaded instanceof NullKernel), SourceCatalog.available());
    }
}
