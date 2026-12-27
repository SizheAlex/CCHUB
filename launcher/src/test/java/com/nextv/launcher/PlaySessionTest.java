package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

public class PlaySessionTest {
    private PlaySession session;

    private static SourceCatalog.PlayLine line(String name, int group, String key, String flag) {
        return new SourceCatalog.PlayLine(name, group, key, flag, "", null);
    }

    private static SourceCatalog.Episode episode(String url) {
        return new SourceCatalog.Episode(url, "k", "f");
    }

    @Before
    public void setUp() {
        session = new PlaySession(new LauncherContent.Card("片名", null, false));
    }

    // ---- live ----

    @Test
    public void live_requiresOpenAndCurrentToken() {
        int token = session.nextPlayToken();
        assertFalse(session.live(token));
        session.open = true;
        assertTrue(session.live(token));
        assertFalse(session.live(token - 1));
        int next = session.nextPlayToken();
        assertFalse(session.live(token));
        assertTrue(session.live(next));
        assertEquals(token + 1, next);
    }

    // ---- probeLive ----

    @Test
    public void probeLive_singleArgument() {
        int request = session.probeGeneration;
        assertFalse(session.probeLive(request));
        session.probing = true;
        assertTrue(session.probeLive(request));
        assertFalse(session.probeLive(request + 1));
    }

    @Test
    public void probeLive_withAttempt() {
        session.probing = true;
        int request = session.probeGeneration;
        session.probeAttempt = 3;
        assertTrue(session.probeLive(request, 3));
        assertFalse(session.probeLive(request, 2));
        assertFalse(session.probeLive(request + 1, 3));
        session.probing = false;
        assertFalse(session.probeLive(request, 3));
    }

    // ---- cancelProbe ----

    @Test
    public void cancelProbe_invalidatesOldRequest() {
        session.probing = true;
        session.probeBusy = true;
        session.diskArmed = true;
        int request = session.probeGeneration;
        session.cancelProbe();
        assertFalse(session.probing);
        assertFalse(session.probeBusy);
        assertFalse(session.diskArmed);
        assertEquals(request + 1, session.probeGeneration);
        assertFalse(session.probeLive(request));
        session.probing = true;
        assertFalse(session.probeLive(request));
        assertTrue(session.probeLive(request + 1));
    }

    // ---- close ----

    @Test
    public void close_resetsAndInvalidates() {
        session.open = true;
        session.sourcePosition = 12345L;
        session.probing = true;
        int token = session.nextPlayToken();
        int request = session.probeGeneration;
        assertTrue(session.live(token));
        session.close();
        assertFalse(session.open);
        assertEquals(0L, session.sourcePosition);
        assertFalse(session.live(token));
        assertFalse(session.probing);
        assertEquals(request + 1, session.probeGeneration);
        // 即使重新打开，旧 token 也不再有效。
        session.open = true;
        assertFalse(session.live(token));
    }

    // ---- offerProbe ----

    @Test
    public void offerProbe_dedupesBySourceFlagUrl() {
        SourceCatalog.PlayLine a = line("A", 0, "k1", "f1");
        SourceCatalog.PlayLine aAgain = line("A2", 0, "k1", "f1");
        SourceCatalog.PlayLine b = line("B", 0, "k2", "f1");
        session.offerProbe(a, episode("https://x/1.m3u8"));
        session.offerProbe(aAgain, episode("https://x/1.m3u8"));
        assertEquals(1, session.probeQueue.size());
        assertSame(a, session.probeQueue.get(0));
        session.offerProbe(a, episode("https://x/2.m3u8"));
        assertEquals(2, session.probeQueue.size());
        session.offerProbe(b, episode("https://x/1.m3u8"));
        assertEquals(3, session.probeQueue.size());
        session.offerProbe(line("A", 0, "k1", "f2"), episode("https://x/1.m3u8"));
        assertEquals(4, session.probeQueue.size());
        assertEquals(4, session.probeSeen.size());
    }

    // ---- matchSaved ----

    @Test
    public void matchSaved_bySourceKeyAndFlag() {
        session.rememberSaved(new PlayHistory.Source(0, "", "qq", "key1"));
        SourceCatalog.PlayLine hit = line("其它名字", 0, "key1", "qq");
        SourceCatalog.PlayLine[] lines = {line("X", 0, "key0", "qq"), line("Y", 0, "key1", "qiyi"), hit};
        assertSame(hit, session.matchSaved(lines));
        assertTrue(session.preferSaved);
    }

    @Test
    public void matchSaved_byNameAndFlag() {
        session.rememberSaved(new PlayHistory.Source(0, "线路一", "qq", ""));
        SourceCatalog.PlayLine hit = line("线路一", 0, "anykey", "qq");
        SourceCatalog.PlayLine[] lines = {line("线路一", 0, "anykey", "qiyi"), hit};
        assertSame(hit, session.matchSaved(lines));
    }

    @Test
    public void matchSaved_episodeSuffixStillMatches() {
        session.rememberSaved(new PlayHistory.Source(2, "花卷 · 4K 夸克原画 01", "4K 夸克原画 01", "quark1"));
        SourceCatalog.PlayLine hit = line("花卷 · 4K 夸克原画", 2, "quark1", "4K 夸克原画");
        SourceCatalog.PlayLine[] lines = {line("别的站 · 4K 夸克原画", 2, "other", "4K 夸克原画"), hit};
        assertSame(hit, session.matchSaved(lines));
        session.rememberSaved(new PlayHistory.Source(2, "花卷 · 4K 夸克原画 01", "4K 夸克原画 01", ""));
        assertSame(hit, session.matchSaved(lines));
    }

    @Test
    public void matchSaved_differentGroupMisses() {
        session.rememberSaved(new PlayHistory.Source(1, "线路一", "qq", "key1"));
        SourceCatalog.PlayLine[] lines = {line("线路一", 0, "key1", "qq")};
        assertNull(session.matchSaved(lines));
        assertNull(session.matchSaved(null));
        assertNull(session.matchSaved(new SourceCatalog.PlayLine[] {null}));
    }

    @Test
    public void rememberSaved_nullClears() {
        session.rememberSaved(new PlayHistory.Source(1, "n", "f", "k"));
        session.rememberSaved(null);
        assertFalse(session.preferSaved);
        assertEquals(-1, session.savedGroup);
        assertEquals("", session.savedName);
        assertEquals("", session.savedFlag);
        assertEquals("", session.savedKey);
        // 空的 savedKey / savedName 不能匹配任何线路
        assertNull(session.matchSaved(new SourceCatalog.PlayLine[] {line("", -1, "", "")}));
    }

    @Test
    public void container_sameLineIsReusedAndOtherLineIsNot() {
        SourceCatalog.PlayLine quark = line("夸克", 1, "site", "quark");
        String key = PlaySession.lineKey(quark);
        session.rememberContainer(key, PlayHeaders.merge("", "hls"));
        String stamped = session.applyContainer(key, "");
        assertEquals("hls", PlayHeaders.formatOf(stamped));
        assertEquals("", PlayHeaders.formatOf(session.applyContainer(PlaySession.lineKey(line("直连", 0, "site", "direct")), "")));
        session.clearContainer();
        assertEquals("", PlayHeaders.formatOf(session.applyContainer(key, "")));
    }

    @Test
    public void close_forgetsContainer() {
        session.rememberContainer("1\nk\nf", "{\"TVBox-Format\":\"dash\"}");
        session.close();
        assertEquals("", session.container);
        assertEquals("", session.containerLine);
    }
}
