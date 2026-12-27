package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class ShareFinderTest {

    // ---- parseShare ----

    @Test
    public void parseShare_plainLink() {
        ShareFinder.Share share = ShareFinder.parseShare("https://pan.quark.cn/s/abc123def");
        assertNotNull(share);
        assertEquals("abc123def", share.pwdId);
        assertEquals("", share.passcode);
        assertEquals("", share.hint);
    }

    @Test
    public void parseShare_pwdQuery() {
        ShareFinder.Share share = ShareFinder.parseShare("https://pan.quark.cn/s/abc123def?pwd=xy12");
        assertNotNull(share);
        assertEquals("abc123def", share.pwdId);
        assertEquals("xy12", share.passcode);
    }

    @Test
    public void parseShare_barPasscode() {
        ShareFinder.Share share = ShareFinder.parseShare("https://pan.quark.cn/s/abc123def|1234");
        assertNotNull(share);
        assertEquals("abc123def", share.pwdId);
        assertEquals("1234", share.passcode);
        assertEquals("", share.hint);
    }

    @Test
    public void parseShare_hashHint() {
        ShareFinder.Share share = ShareFinder.parseShare("https://pan.quark.cn/s/abc123def#第一集");
        assertNotNull(share);
        assertEquals("abc123def", share.pwdId);
        assertEquals("第一集", share.hint);
        assertEquals("", share.passcode);
    }

    @Test
    public void parseShare_barHintWhenNotPasscodeShaped() {
        ShareFinder.Share share = ShareFinder.parseShare("https://pan.quark.cn/s/abc123def|流浪地球 4K");
        assertNotNull(share);
        assertEquals("流浪地球 4K", share.hint);
        assertEquals("", share.passcode);
    }

    @Test
    public void parseShare_urlEncoded() {
        ShareFinder.Share share = ShareFinder.parseShare("https%3A%2F%2Fpan.quark.cn%2Fs%2Fabc123def%3Fpwd%3Dq1w2");
        assertNotNull(share);
        assertEquals("abc123def", share.pwdId);
        assertEquals("q1w2", share.passcode);
    }

    @Test
    public void parseShare_nonQuarkReturnsNull() {
        assertNull(ShareFinder.parseShare("https://pan.baidu.com/s/1abcDEF"));
        assertNull(ShareFinder.parseShare("https://example.com/video.m3u8"));
        assertNull(ShareFinder.parseShare(""));
        assertNull(ShareFinder.parseShare(null));
    }

    // ---- shareTarget / isQuark ----

    @Test
    public void shareTarget_prefersUrl() {
        String url = "https://pan.quark.cn/s/abc123def";
        assertEquals(url, ShareFinder.shareTarget(url, "https://pan.quark.cn/s/other999"));
    }

    @Test
    public void shareTarget_fallsBackToFlag() {
        String flag = "https://pan.quark.cn/s/abc123def";
        assertEquals(flag, ShareFinder.shareTarget("https://example.com/a.mp4", flag));
    }

    @Test
    public void shareTarget_noneReturnsNull() {
        assertNull(ShareFinder.shareTarget("https://example.com/a.mp4", "qq"));
        assertNull(ShareFinder.shareTarget(null, null));
    }

    @Test
    public void isQuark_byGroupOrShareLink() {
        SourceCatalog.Episode plain = new SourceCatalog.Episode("https://example.com/a.mp4", "k", "qq");
        SourceCatalog.PlayLine disk = new SourceCatalog.PlayLine("网盘", 1, "k", "qq", "", null);
        SourceCatalog.PlayLine web = new SourceCatalog.PlayLine("在线", 0, "k", "qq", "", null);
        SourceCatalog.Episode share = new SourceCatalog.Episode("https://pan.quark.cn/s/abc123def", "k", "qq");
        assertTrue(ShareFinder.isQuark(disk, plain));
        assertFalse(ShareFinder.isQuark(web, plain));
        assertTrue(ShareFinder.isQuark(web, share));
        assertTrue(ShareFinder.isQuark(null, share));
        assertFalse(ShareFinder.isQuark(null, null));
    }

    // ---- pickShare ----

    @Test
    public void pickShare_digsPwdIdOutOfJson() {
        String blob = "{\"code\":0,\"data\":{\"pwd_id\":\"abc123\",\"file_name\":\"片名\"}}";
        String picked = ShareFinder.pickShare(blob, null, 0);
        assertNotNull(picked);
        assertTrue(picked, picked.startsWith("https://pan.quark.cn/s/abc123"));
        ShareFinder.Share share = ShareFinder.parseShare(picked);
        assertNotNull(share);
        assertEquals("abc123", share.pwdId);
        assertEquals("片名", share.hint);
    }

    @Test
    public void pickShare_digsPwdIdOutOfLooseText() {
        String blob = "whatever \"pwd_id\":\"abc123\" trailing";
        String picked = ShareFinder.pickShare(blob, null, 0);
        assertNotNull(picked);
        assertEquals("abc123", ShareFinder.parseShare(picked).pwdId);
    }

    @Test
    public void pickShare_findsPlainLinkAndPasscode() {
        String blob = "{\"pwd_id\":\"abc123\",\"passcode\":\"9z9z\"}";
        String picked = ShareFinder.pickShare(blob, null, 0);
        assertNotNull(picked);
        ShareFinder.Share share = ShareFinder.parseShare(picked);
        assertEquals("abc123", share.pwdId);
        assertEquals("9z9z", share.passcode);
    }

    private static final String TWO_SHARES = "[{\"file_name\":\"第1集\",\"url\":\"https://pan.quark.cn/s/aaaaaa1\"},"
            + "{\"file_name\":\"第2集\",\"url\":\"https://pan.quark.cn/s/bbbbbb2\"}]";

    @Test
    public void pickShare_matchesPreferredName() {
        String picked = ShareFinder.pickShare(TWO_SHARES, "第2集", 0);
        assertNotNull(picked);
        assertEquals("bbbbbb2", ShareFinder.parseShare(picked).pwdId);
        assertEquals("第2集", ShareFinder.parseShare(picked).hint);
    }

    @Test
    public void pickShare_fallsBackToIndexWhenNameMisses() {
        String picked = ShareFinder.pickShare(TWO_SHARES, "第9集", 1);
        assertNotNull(picked);
        assertEquals("bbbbbb2", ShareFinder.parseShare(picked).pwdId);
    }

    @Test
    public void pickShare_usesIndexWithoutName() {
        assertEquals("bbbbbb2", ShareFinder.parseShare(ShareFinder.pickShare(TWO_SHARES, null, 1)).pwdId);
        assertEquals("aaaaaa1", ShareFinder.parseShare(ShareFinder.pickShare(TWO_SHARES, "", 0)).pwdId);
        // 越界 index 退回第一个
        assertEquals("aaaaaa1", ShareFinder.parseShare(ShareFinder.pickShare(TWO_SHARES, null, 7)).pwdId);
    }

    @Test
    public void pickShare_pairArrayNameThenUrl() {
        String blob = "[\"第1集\",\"https://pan.quark.cn/s/aaaaaa1\",\"第2集\",\"https://pan.quark.cn/s/bbbbbb2\"]";
        String picked = ShareFinder.pickShare(blob, "第2集", 0);
        assertEquals("bbbbbb2", ShareFinder.parseShare(picked).pwdId);
    }

    @Test
    public void pickShare_unfoldsBase64Blob() {
        String json = "{\"url\":\"https://pan.quark.cn/s/abc123\"}";
        String blob = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        String picked = ShareFinder.pickShare(blob, null, 0);
        assertNotNull(picked);
        assertEquals("abc123", ShareFinder.parseShare(picked).pwdId);
    }

    @Test
    public void pickShare_emptyReturnsNull() {
        assertNull(ShareFinder.pickShare("", null, 0));
        assertNull(ShareFinder.pickShare(null, null, 0));
        assertNull(ShareFinder.pickShare("{\"url\":\"https://example.com/a.m3u8\"}", null, 0));
    }

    @Test(timeout = 2000)
    public void pickShare_survivesUnclosedBraces() {
        StringBuilder garbage = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            garbage.append("{\"k\":\"v\" [");
        }
        garbage.append(" \"pwd_id\":\"abc123\" ");
        String picked = ShareFinder.pickShare(garbage.toString(), null, 0);
        assertNotNull(picked);
        assertEquals("abc123", ShareFinder.parseShare(picked).pwdId);
    }

    // ---- stream / directPlay ----

    private static final String QUARK_DIRECT = "{\"url\":\"https://dl-pc-zb.drive.quark.cn/xxx\",\"header\":{\"Cookie\":\"a=b\"}}";

    @Test
    public void directPlay_recognisesQuarkDownloadHost() throws Exception {
        assertTrue(ShareFinder.directPlay(QUARK_DIRECT));
        assertFalse(ShareFinder.directPlay("{\"url\":\"https://example.com/live/index.m3u8\"}"));
        assertFalse(ShareFinder.directPlay("not json"));
        assertFalse(ShareFinder.directPlay(null));
    }

    @Test
    public void directPlay_looksThroughProxyUrlParam() {
        String proxied = "{\"url\":\"http://127.0.0.1:9978/proxy?do=play&url="
                + "https%3A%2F%2Fdl-pc-zb.drive.quark.cn%2Fabc\"}";
        assertTrue(ShareFinder.directPlay(proxied));
    }

    @Test
    public void stream_returnsUrlAndHeaders() throws Exception {
        String[] ready = ShareFinder.stream(QUARK_DIRECT);
        assertNotNull(ready);
        assertEquals(2, ready.length);
        assertEquals("https://dl-pc-zb.drive.quark.cn/xxx", ready[0]);
        assertEquals("a=b", new JSONObject(ready[1]).optString("Cookie"));
    }

    @Test
    public void stream_plainM3u8IsPlayableButNotQuark() {
        String[] ready = ShareFinder.stream("{\"url\":\"https://example.com/live/index.m3u8\"}");
        assertNotNull(ready);
        assertEquals("https://example.com/live/index.m3u8", ready[0]);
        assertEquals("", ready[1]);
        assertFalse(ShareFinder.directPlay("{\"url\":\"https://example.com/live/index.m3u8\"}"));
    }

    @Test
    public void stream_noticeBlocksNonQuarkUrl() {
        String json = "{\"url\":\"https://example.com/login\",\"msg\":\"请先登录\"}";
        assertNull(ShareFinder.stream(json));
        assertNull(ShareFinder.playback(json));
        // 夸克代理地址即使带提示也放行
        String[] ready = ShareFinder.stream("{\"url\":\"https://dl-pc-zb.drive.quark.cn/xxx\",\"msg\":\"提示\"}");
        assertNotNull(ready);
        // playback 一律不接受带提示的返回
        assertNull(ShareFinder.playback("{\"url\":\"https://dl-pc-zb.drive.quark.cn/xxx\",\"msg\":\"提示\"}"));
    }

    @Test
    public void stream_rejectsNonHttpAndNonJson() {
        assertNull(ShareFinder.stream("{\"url\":\"abc123token\"}"));
        assertNull(ShareFinder.stream("[1,2]"));
        assertNull(ShareFinder.stream(null));
    }

    @Test
    public void stream_urlArrayPicksFirstHttpAndPrefix() throws Exception {
        String[] ready = ShareFinder.stream("{\"url\":[\"线路1\",\"https://example.com/a.mp4\"],\"headers\":\"{\\\"Referer\\\":\\\"r\\\"}\"}");
        assertNotNull(ready);
        assertEquals("https://example.com/a.mp4", ready[0]);
        assertEquals("r", new JSONObject(ready[1]).optString("Referer"));
        String[] prefixed = ShareFinder.stream("{\"playUrl\":\"https://p.example.com/?u=\",\"url\":\"abc\"}");
        assertNotNull(prefixed);
        assertEquals("https://p.example.com/?u=abc", prefixed[0]);
    }

    // ---- hasBaiduShare / failureMessage / describe / shape ----

    @Test
    public void hasBaiduShare_detectsBaiduLink() {
        assertTrue(ShareFinder.hasBaiduShare("看这里 https://pan.baidu.com/s/1AbC_dE-f 提取码 1234"));
        assertTrue(ShareFinder.hasBaiduShare("https%3A%2F%2Fpan.baidu.com%2Fs%2F1AbCdEf"));
        assertFalse(ShareFinder.hasBaiduShare("https://pan.quark.cn/s/abc123def"));
        assertFalse(ShareFinder.hasBaiduShare(null));
    }

    @Test
    public void failureMessage_readsMsg() {
        assertEquals("cookie 失效", ShareFinder.failureMessage("{\"msg\":\"cookie 失效\"}"));
        assertEquals("", ShareFinder.failureMessage("{\"url\":\"x\"}"));
        assertEquals("", ShareFinder.failureMessage("plain text"));
        assertEquals("", ShareFinder.failureMessage(null));
    }

    @Test
    public void describe_summarisesShape() {
        String text = ShareFinder.describe("{\"url\":\"https://x.com/a?b=1&c=2\",\"list\":[1,2],\"msg\":\"ok\"}");
        assertTrue(text, text.startsWith("url=String"));
        assertTrue(text, text.contains("host=x.com"));
        assertTrue(text, text.contains("q=b,c"));
        assertTrue(text, text.contains("list=array2"));
        assertTrue(text, text.contains("msg=ok"));
        assertEquals("array 2", ShareFinder.describe("[1,2]"));
        assertEquals("text 5", ShareFinder.describe("hello"));
        assertEquals("empty", ShareFinder.describe(""));
    }

    @Test
    public void shape_describesPlainUrlAndBase64Json() {
        assertEquals("empty", ShareFinder.shape(null));
        String plain = ShareFinder.shape("https://example.com/a.mp4");
        assertTrue(plain, plain.contains("set=false"));
        assertTrue(plain, plain.contains("dec=no"));
        String json = "{\"url\":\"https://pan.quark.cn/s/abc123\",\"n\":1}";
        String encoded = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        String shaped = ShareFinder.shape(encoded);
        assertTrue(shaped, shaped.contains("set=true"));
        assertTrue(shaped, shaped.contains("dec=json"));
        assertTrue(shaped, shaped.contains("url:quark-share"));
        assertTrue(shaped, shaped.contains("n:Integer"));
        assertTrue(shaped.length() <= 240);
    }
}
