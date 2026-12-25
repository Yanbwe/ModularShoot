package org.yanbwe.modularshoot.damage;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the {@link DamageHandlerRegistry} cleanups
 * (阶段 7 / 任务 7.1 — 审查 Medium 1).
 *
 * <p>{@code processChain} needs a real {@link Entity}, which is heavy to
 * bootstrap headlessly, so the tests target the extracted minimal seams
 * (阶段 7 / 任务 7.1 — 最小可测 seam):</p>
 * <ul>
 *   <li><b>Empty chain:</b> {@link DamageHandlerRegistry#runChain} with an
 *       empty list returns {@code baseDamage} unchanged (mirrors the empty
 *       registry short-circuit).</li>
 *   <li><b>Exception isolation + chain continue:</b> a throwing handler is
 *       logged through {@link RateLimitedLogger} and skipped; the next handler
 *       still runs on the last successfully computed value.</li>
 *   <li><b>Window log throttle:</b> {@link RateLimitedLogger#record} emits at
 *       most once per window per handler key and reports suppressed failures.</li>
 *   <li><b>Errors are not swallowed:</b> an {@link Error} thrown by a handler
 *       propagates out of the chain.</li>
 * </ul>
 */
class DamageHandlerRegistryTest {

    private static BulletRecord bullet() {
        return new BulletRecord(
                new BulletSnapshot(
                        new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>()),
                null, Vec3.ZERO, new Vec3(1, 0, 0), 1, ComposedBulletStyle.DEFAULT);
    }

    @BeforeEach
    @AfterEach
    void resetTimeBuckets() {
        // The static rate-limit map is shared; reset between cases so the
        // window assertions are deterministic.
        RateLimitedLogger.resetForTests();
    }

    // ------------------------------------------------------------------
    // Empty chain returns baseDamage unchanged
    // ------------------------------------------------------------------

    @Test
    void emptyChainReturnsBaseDamageUnchanged() {
        assertEquals(42.0, DamageHandlerRegistry.runChain(List.of(), bullet(), null, 42.0),
                "an empty handler list returns the base damage unmodified");
    }

    // ------------------------------------------------------------------
    // Exception isolation: throwing handler skipped, chain continues
    // ------------------------------------------------------------------

    @Test
    void throwingHandlerIsSkippedAndChainContinues() {
        DamageHandler throwing = (b, t, d) -> {
            throw new IllegalStateException("deliberate test failure");
        };
        DamageHandler passThrough = (b, t, d) -> d * 2.0;

        double result = DamageHandlerRegistry.runChain(
                List.of(throwing, passThrough), bullet(), null, 10.0);

        // The throwing handler is logged and skipped; the chain continues from
        // the last successfully computed value (10.0) through the second handler.
        assertEquals(20.0, result,
                "a throwing handler is skipped and the remaining chain continues");
    }

    @Test
    void throwingHandlerDoesNotAbortLaterHandlers() {
        AtomicInteger laterInvocations = new AtomicInteger();
        DamageHandler throwing = (b, t, d) -> {
            throw new RuntimeException("boom");
        };
        DamageHandler later = (b, t, d) -> {
            laterInvocations.incrementAndGet();
            return d + 1;
        };

        double result = DamageHandlerRegistry.runChain(
                List.of(throwing, later), bullet(), null, 5.0);

        assertEquals(6.0, result, "the later handler still runs after an exception");
        assertEquals(1, laterInvocations.get(), "the later handler is invoked exactly once");
    }

    @Test
    void exceptionIsSwallowedNeverEscapesChain() {
        DamageHandler throwing = (b, t, d) -> {
            throw new RuntimeException("must be swallowed");
        };
        // No later handlers: the exception must still be swallowed (no throw).
        assertEquals(7.0, DamageHandlerRegistry.runChain(
                        List.of(throwing), bullet(), null, 7.0),
                "a throwing handler's exception is swallowed and the last value is returned");
    }

    @Test
    void errorThrownByHandlerIsNotSwallowed() {
        DamageHandler fatal = (b, t, d) -> {
            throw new AssertionError("fatal must propagate");
        };

        org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class, () ->
                DamageHandlerRegistry.runChain(List.of(fatal), bullet(), null, 3.0));
    }

    // ------------------------------------------------------------------
    // Window log throttle (RateLimitedLogger semantics)
    // ------------------------------------------------------------------

    @Test
    void sameWindowSuppressesSecondLogForSameKey() {
        String key = "damage_handler:examplemod.ThrowingHandler";

        RateLimitedLogger.Decision first = RateLimitedLogger.record(key, 100L);
        assertTrue(first.log(), "first occurrence in a window logs");
        assertEquals(0, first.suppressed());

        RateLimitedLogger.Decision second = RateLimitedLogger.record(key, 100L);
        assertFalse(second.log(), "second occurrence in the same window is suppressed");
    }

    @Test
    void nextWindowLogsAgainAndReportsSuppressedCount() {
        String key = "damage_handler:examplemod.OtherHandler";

        assertTrue(RateLimitedLogger.record(key, 100L).log(), "first window logs");
        assertFalse(RateLimitedLogger.record(key, 100L).log(), "same window suppressed");
        assertFalse(RateLimitedLogger.record(key, 100L).log(), "same window suppressed again");
        RateLimitedLogger.Decision next = RateLimitedLogger.record(key, RateLimitedLogger.WINDOW_MILLIS + 100L);
        assertTrue(next.log(), "a new window permits another log");
        assertEquals(2, next.suppressed(), "the two hidden failures are reported");
    }

    @Test
    void differentHandlersHaveIndependentWindows() {
        assertTrue(RateLimitedLogger.record("damage_handler:mod.h1", 200L).log());
        assertTrue(RateLimitedLogger.record("damage_handler:mod.h2", 200L).log());
        assertFalse(RateLimitedLogger.record("damage_handler:mod.h1", 200L).log(),
                "h1's second hit in the same window is suppressed");
        assertFalse(RateLimitedLogger.record("damage_handler:mod.h2", 200L).log(),
                "h2's second hit in the same window is suppressed");
    }
}
