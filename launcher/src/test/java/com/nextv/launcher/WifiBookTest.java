package com.nextv.launcher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class WifiBookTest {
    @Test
    public void maskFromPrefix_matchesCommonLanMasks() {
        assertEquals("255.255.255.0", WifiBook.maskFromPrefix(24));
        assertEquals("255.255.0.0", WifiBook.maskFromPrefix(16));
        assertEquals("255.255.255.255", WifiBook.maskFromPrefix(32));
        assertNull(WifiBook.maskFromPrefix(0));
        assertNull(WifiBook.maskFromPrefix(33));
    }

    @Test
    public void quoteAndSecurity_matchWifiConfigurationRules() {
        assertEquals("\"Example_WiFi\"", WifiBook.quote("Example_WiFi"));
        assertEquals("\"Example_WiFi\"", WifiBook.quote("\"Example_WiFi\""));
        assertEquals(true, WifiBook.secured("[WPA2-PSK-CCMP][ESS]"));
        assertEquals(false, WifiBook.secured("[ESS]"));
        assertEquals(false, WifiBook.secured(null));
    }
}
