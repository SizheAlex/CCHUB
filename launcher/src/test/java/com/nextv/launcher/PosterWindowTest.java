package com.nextv.launcher;

import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class PosterWindowTest {
    private static class Host extends View {
        final ArrayList<Runnable> retries = new ArrayList<>();

        Host() {
            super(null);
        }

        @Override public boolean postDelayed(Runnable action, long delayMillis) {
            assertTrue(delayMillis > 0);
            return retries.add(action);
        }

        @Override public boolean removeCallbacks(Runnable action) {
            return retries.remove(action);
        }
    }

    private final Host host = new Host();
    private final Map<String, PosterLoader.Ready> latest = new HashMap<>();
    private int requests;
    private final PosterWindow window = new PosterWindow(host, 7, (url, ready) -> {
        latest.put(url, ready);
        requests++;
    }, () -> {});

    private static LauncherContent.Card[] cards(int count) {
        LauncherContent.Card[] cards = new LauncherContent.Card[count];
        for (int i = 0; i < count; i++) {
            cards[i] = new LauncherContent.Card("Film", "", false, null, false, 0, "p" + i);
        }
        return cards;
    }

    @Test public void deepScrollAndReversalKeepBoundedRequests() {
        LauncherContent.Card[] cards = cards(703);
        window.show(cards, 0);
        assertEquals(21, requests);
        for (int row = 0; row < 101; row++) {
            window.show(cards, row);
            int active = 0;
            for (PosterLoader.Ready slot : latest.values()) {
                if (slot.active()) active++;
            }
            assertTrue(active <= 7 * 6);
            assertTrue(latest.get("p" + row * 7).active());
        }
        assertEquals(cards.length, requests);
        window.show(cards, 99);
        assertEquals(cards.length, requests);
        window.show(cards, 0);
        assertFalse(latest.get("p702").active());
        assertEquals(cards.length + 21, requests);
        window.clear();
        for (PosterLoader.Ready slot : latest.values()) assertFalse(slot.active());
    }

    @Test public void staleCallbacksCannotRetryAfterReopen() {
        LauncherContent.Card[] cards = cards(2);
        cards[1] = cards[0];
        window.show(cards, 0);
        assertEquals(1, requests);
        PosterLoader.Ready old = latest.get("p0");
        window.clear();
        window.show(cards, 0);
        old.onReady(null);
        assertTrue(host.retries.isEmpty());
        PosterLoader.Ready fresh = latest.get("p0");
        fresh.onReady(null);
        assertEquals(1, host.retries.size());
        host.retries.remove(0).run();
        fresh.onReady(null);
        assertEquals(3, requests);
        assertTrue(host.retries.isEmpty());
    }

    @Test public void leavingWindowCancelsBackoff() {
        LauncherContent.Card[] cards = cards(100);
        window.show(cards, 0);
        latest.get("p0").onReady(null);
        assertEquals(1, host.retries.size());
        window.show(cards, 10);
        assertTrue(host.retries.isEmpty());
        window.show(cards, 0);
        assertTrue(latest.get("p0").active());
    }

    @Test public void shelfFocusIsAlwaysInsideWindowIncludingEdges() {
        for (int count : new int[]{1, 7, 13, 14, 32, 1000}) {
            for (int focus = 0; focus < count; focus++) {
                int start = CardRail.shelfWindowStart(focus, count);
                assertTrue(start >= 0 && start <= focus && focus < start + 13);
                assertTrue(start + Math.min(13, count) <= count);
                if (start > 0) assertTrue(focus - start >= 6);
            }
        }
    }
}
