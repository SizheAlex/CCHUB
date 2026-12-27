package com.nextv.launcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class KernelSourceTest {
    @Test
    public void requestUrlAddsSchemeAndDropsKey() {
        assertEquals("http://9280.kstore.vip/newwex.json", KernelSource.requestUrl("9280.kstore.vip/newwex.json"));
        assertEquals("http://a/c.json", KernelSource.requestUrl("http://a/c.json;pk;secret"));
        assertEquals("", KernelSource.requestUrl("clan://localhost/cfg"));
    }

    @Test
    public void spiderAddressSplitsDigestAndRelativePath() {
        String page = "http://9280.kstore.vip/newwex.json";
        assertEquals("http://cdn/a.jpg", KernelSource.spiderAddress("http://cdn/a.jpg;md5;abc", page));
        assertEquals("abc", KernelSource.spiderDigest("http://cdn/a.jpg;md5;abc"));
        assertEquals("http://cdn/a.jar", KernelSource.spiderAddress("img+http://cdn/a.jar;md5;ab", page));
        assertEquals("http://9280.kstore.vip/jar/a.jar", KernelSource.spiderAddress("./jar/a.jar", page));
        assertEquals("", KernelSource.spiderAddress("csp_Local", page));
    }
}
