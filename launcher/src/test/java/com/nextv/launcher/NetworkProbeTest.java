package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class NetworkProbeTest {
    @Test
    public void qualityMatchesPlaybackTiers() {
        assertEquals(NetworkProbe.QUALITY_HIGH, NetworkProbe.qualityOf(832));
        assertEquals(NetworkProbe.QUALITY_MID, NetworkProbe.qualityOf(300));
        assertEquals(NetworkProbe.QUALITY_LOW, NetworkProbe.qualityOf(80));
    }

    @Test
    public void wifiSignalLabel_coversEthernetAndRssi() {
        assertEquals("有线网络", NetworkProbe.wifiSignalLabel(-40, true, false));
        assertEquals("未连接", NetworkProbe.wifiSignalLabel(-40, false, false));
        assertEquals("信号强", NetworkProbe.wifiSignalLabel(-40, false, true));
        assertEquals("信号弱", NetworkProbe.wifiSignalLabel(-90, false, true));
    }
}
