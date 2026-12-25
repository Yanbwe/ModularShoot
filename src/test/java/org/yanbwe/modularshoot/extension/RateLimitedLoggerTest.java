package org.yanbwe.modularshoot.extension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link RateLimitedLogger}: first failure per key per window
 * logs, repeats are counted, the next window reports how many were suppressed.
 */
class RateLimitedLoggerTest {

    @BeforeEach
    void reset() {
        RateLimitedLogger.resetForTests();
    }

    @Test
    void firstFailureInWindowLogsWithoutSuppressionCount() {
        RateLimitedLogger.Decision decision = RateLimitedLogger.record("k1", 100L);
        assertTrue(decision.log());
        assertEquals(0, decision.suppressed());
    }

    @Test
    void repeatsInSameWindowAreSuppressed() {
        RateLimitedLogger.record("k1", 100L);
        for (int i = 0; i < 10; i++) {
            RateLimitedLogger.Decision again = RateLimitedLogger.record("k1", 59_999L);
            assertFalse(again.log());
            assertEquals(0, again.suppressed());
        }
    }

    @Test
    void windowBoundaryUsesFloorDivOfWindowMillis() {
        assertTrue(RateLimitedLogger.record("k-boundary", 59_999L).log());
        assertFalse(RateLimitedLogger.record("k-boundary", 59_999L).log());
        RateLimitedLogger.Decision next = RateLimitedLogger.record("k-boundary", 60_000L);
        assertTrue(next.log(), "60000ms starts a new window");
        assertEquals(1, next.suppressed());
    }

    @Test
    void nextWindowReportsNumberOfSuppressedFailures() {
        RateLimitedLogger.record("k2", 0L);
        RateLimitedLogger.record("k2", 1L);
        RateLimitedLogger.record("k2", 2L);
        RateLimitedLogger.record("k2", 3L);
        RateLimitedLogger.Decision next = RateLimitedLogger.record("k2", RateLimitedLogger.WINDOW_MILLIS);
        assertTrue(next.log());
        assertEquals(3, next.suppressed(), "three failures were hidden in the previous window");
        RateLimitedLogger.Decision after = RateLimitedLogger.record("k2", RateLimitedLogger.WINDOW_MILLIS + 5L);
        assertFalse(after.log());
    }

    @Test
    void keysHaveIndependentWindows() {
        assertTrue(RateLimitedLogger.record("a", 100L).log());
        assertTrue(RateLimitedLogger.record("b", 100L).log());
        assertFalse(RateLimitedLogger.record("a", 100L).log());
        assertFalse(RateLimitedLogger.record("b", 100L).log());
        assertTrue(RateLimitedLogger.record("c", 100L).log());
    }

    @Test
    void resetForTestsClearsAllState() {
        RateLimitedLogger.record("k3", 100L);
        assertFalse(RateLimitedLogger.record("k3", 100L).log());
        RateLimitedLogger.resetForTests();
        RateLimitedLogger.Decision fresh = RateLimitedLogger.record("k3", 100L);
        assertTrue(fresh.log());
        assertEquals(0, fresh.suppressed());
    }

    @Test
    void warnAcceptsNullAndNonNullThrowablesWithoutThrowing() {
        assertDoesNotThrow(() -> RateLimitedLogger.warn("k4", "plain warning"));
        assertDoesNotThrow(() -> RateLimitedLogger.warn("k5", "warning with cause", new IllegalStateException("x")));
        assertFalse(RateLimitedLogger.record("k4", System.currentTimeMillis()).log());
        assertFalse(RateLimitedLogger.record("k5", System.currentTimeMillis()).log());
    }

    @Test
    void staleWindowsArePrunedWhenTheMapGrows() {
        // Fill more than 4096 keys in window 0, then advance to window 1.
        for (int i = 0; i < 4097; i++) {
            assertTrue(RateLimitedLogger.record("bulk-" + i, 0L).log());
        }
        RateLimitedLogger.Decision afterPrune = RateLimitedLogger.record("bulk-0", RateLimitedLogger.WINDOW_MILLIS);
        assertTrue(afterPrune.log(), "the stale window entry was pruned, so it logs as new");
        assertEquals(0, afterPrune.suppressed(), "a pruned key has no suppressed count to report");
    }
}
