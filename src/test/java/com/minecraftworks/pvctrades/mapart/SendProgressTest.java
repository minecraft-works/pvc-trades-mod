package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class SendProgressTest {
    private static final long GAP = RequestPacer.GAP_MS;
    private static final long NOW = 1_000_000;

    private final SendProgress progress = new SendProgress();

    @Test
    void aBatchGrowsWhenMoreArrivesInTheMiddle() {
        progress.update(3);
        assertEquals(
                new SendProgress.View(SendProgress.Kind.SENDING, 0, 3, 8_000, 0), progress.view(3, NOW, false, NOW));

        progress.answered();
        progress.answered();
        // One left, and five more found
        progress.update(6);
        SendProgress.View view = progress.view(6, NOW + 3 * GAP, false, NOW + 2 * GAP);

        assertEquals(2, view.done());
        assertEquals(8, view.total());
        assertEquals(0.25f, view.fraction());
        assertEquals("Sending 2 / 8 · ~15 s", view.text());
        // A job that needed no request drops out of the total
        assertEquals(7, progress.view(5, NOW, false, NOW + 2 * GAP).total());
    }

    @Test
    void aRateLimitShowsItsWaitAndAPauseItsOwnWord() {
        progress.update(4);
        progress.answered();
        long until = NOW + RequestPacer.TOO_MANY_WAIT_MS;

        SendProgress.View waiting = progress.view(3, until, false, NOW + 18_400);

        assertEquals(SendProgress.Kind.WAITING, waiting.kind());
        assertEquals(42_000, waiting.waitMs());
        assertEquals(50_000, waiting.etaMs());
        assertEquals("Sending 1 / 4 · waiting (rate limit) 0:42", waiting.text());
        assertEquals(
                "Sending 1 / 4 · paused",
                progress.view(3, Long.MIN_VALUE, true, NOW).text());
    }

    @Test
    void anEmptyQueueIsAllSentAndTheNextBatchCountsAfresh() {
        progress.update(2);
        progress.answered();
        progress.answered();
        progress.update(0);

        SendProgress.View idle = progress.view(0, Long.MIN_VALUE, false, NOW);
        assertSame(SendProgress.View.IDLE, idle);
        assertFalse(idle.active());
        assertEquals("All sent", idle.text());

        progress.update(1);
        assertEquals(
                "Sending 0 / 1 · ~5 s",
                progress.view(1, Long.MIN_VALUE, false, NOW).text());
    }

    @Test
    void saysTheTimeLeftRoughly() {
        assertEquals("~5 s", SendProgress.eta(2_500));
        assertEquals("~15 s", SendProgress.eta(12_500));
        assertEquals("~1 min", SendProgress.eta(60_000));
        assertEquals("~2 min", SendProgress.eta(100_000));
        // A thousand maps at one request every 2.5 seconds
        assertEquals("~42 min", SendProgress.eta(1_000 * GAP));
        assertEquals("~1 h", SendProgress.eta(3_600_000));
        assertEquals("~1 h 5 min", SendProgress.eta(3_900_000));
        assertEquals("1:00", SendProgress.clock(60_000));
        assertEquals("0:07", SendProgress.clock(6_200));
    }
}
