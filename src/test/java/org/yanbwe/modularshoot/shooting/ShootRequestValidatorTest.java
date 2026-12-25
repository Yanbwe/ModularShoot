package org.yanbwe.modularshoot.shooting;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure unit tests for {@link ShootRequestValidator} (WP-03 / WP-07A).
 * No server, player or registry is involved: every input is a plain record.
 */
class ShootRequestValidatorTest {

    /** A request that passes every check (fire_rate 10 -> 2 tick interval). */
    private static ShootRequestValidator.Request valid() {
        return new ShootRequestValidator.Request(
                false, true, true, 3, 3, 10.0, 100, null, true, false);
    }

    private static ShootRequestValidator.RejectReason reject(ShootRequestValidator.Request request) {
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(request);
        assertFalse(verdict.allowed());
        assertTrue(verdict.rejected());
        return verdict.reason();
    }

    private static ShootRequestValidator.Request with(
            boolean containerOpen, boolean mainHandIsGun, boolean hasGunData,
            int packetVersion, int serverVersion, double fireRate,
            int currentTick, Integer lastShootTick, boolean alive, boolean spectator) {
        return new ShootRequestValidator.Request(containerOpen, mainHandIsGun, hasGunData,
                packetVersion, serverVersion, fireRate, currentTick, lastShootTick, alive, spectator);
    }

    @Test
    void validRequestIsAllowedWithComputedInterval() {
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(valid());
        assertTrue(verdict.allowed());
        assertFalse(verdict.rejected());
        assertNull(verdict.reason());
        assertEquals(2, verdict.intervalTicks(), "fire_rate 10 -> 20/10 = 2 ticks");
    }

    @Test
    void openContainerIsRejectedFirst() {
        assertEquals(ShootRequestValidator.RejectReason.CONTAINER_OPEN, reject(with(
                true, false, false, 1, 2, 0.0, 0, null, false, true)));
    }

    @Test
    void nonGunMainHandIsRejected() {
        assertEquals(ShootRequestValidator.RejectReason.NOT_HOLDING_GUN, reject(with(
                false, false, false, 1, 2, 0.0, 0, null, false, true)));
    }

    @Test
    void missingGunDataIsRejected() {
        assertEquals(ShootRequestValidator.RejectReason.MISSING_GUN_DATA, reject(with(
                false, true, false, 1, 2, 0.0, 0, null, false, true)));
    }

    @Test
    void modifierVersionMismatchIsRejected() {
        ShootRequestValidator.Request request = new ShootRequestValidator.Request(
                false, true, true, 2, 3, 10.0, 100, null, true, false);
        assertEquals(ShootRequestValidator.RejectReason.MODIFIER_VERSION_MISMATCH, reject(request));
    }

    @Test
    void deadPlayerIsRejectedBeforeSpectator() {
        assertEquals(ShootRequestValidator.RejectReason.PLAYER_NOT_ALIVE, reject(with(
                false, true, true, 1, 1, 10.0, 100, null, false, true)));
        assertEquals(ShootRequestValidator.RejectReason.PLAYER_NOT_ALIVE, reject(with(
                false, true, true, 1, 1, 10.0, 100, null, false, false)));
    }

    @Test
    void spectatorIsRejected() {
        assertEquals(ShootRequestValidator.RejectReason.SPECTATOR, reject(with(
                false, true, true, 1, 1, 10.0, 100, null, true, true)));
    }

    @Test
    void invalidFireRatesAreRejectedAndMapToNever() {
        for (double rate : new double[] {0.0, -0.0, -3.0, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(with(
                    false, true, true, 1, 1, rate, 100, null, true, false));
            assertFalse(verdict.allowed(), "rate " + rate + " must be rejected");
            assertEquals(ShootRequestValidator.RejectReason.INVALID_FIRE_RATE, verdict.reason());
            assertEquals(FireRateMath.NEVER, verdict.intervalTicks());
        }
    }

    @Test
    void tinyValidRateIsAcceptedButIntervalIsNever() {
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(with(
                false, true, true, 1, 1, 5e-9, 100, null, true, false));
        assertTrue(verdict.allowed(), "5e-9 is finite and positive, so it is a valid definition value");
        assertEquals(FireRateMath.NEVER, verdict.intervalTicks());
    }

    @Test
    void cooldownRejectsUntilTheIntervalElapsed() {
        // fire_rate 10 -> 2 tick interval; last committed shot at tick 100.
        ShootRequestValidator.Request tooSoon = new ShootRequestValidator.Request(
                false, true, true, 1, 1, 10.0, 101, 100, true, false);
        assertEquals(ShootRequestValidator.RejectReason.COOLDOWN, reject(tooSoon));

        ShootRequestValidator.Request sameTick = new ShootRequestValidator.Request(
                false, true, true, 1, 1, 10.0, 100, 100, true, false);
        assertEquals(ShootRequestValidator.RejectReason.COOLDOWN, reject(sameTick));

        ShootRequestValidator.Request ready = new ShootRequestValidator.Request(
                false, true, true, 1, 1, 10.0, 102, 100, true, false);
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(ready);
        assertTrue(verdict.allowed());
        assertEquals(2, verdict.intervalTicks());
    }

    @Test
    void firstShotWithoutHistoryIsAllowed() {
        ShootRequestValidator.Request request = new ShootRequestValidator.Request(
                false, true, true, 1, 1, 10.0, 0, null, true, false);
        assertTrue(ShootRequestValidator.validate(request).allowed());
    }

    @Test
    void invalidRateTakesPrecedenceOverCooldown() {
        ShootRequestValidator.Request request = new ShootRequestValidator.Request(
                false, true, true, 1, 1, 0.0, 100, 100, true, false);
        assertEquals(ShootRequestValidator.RejectReason.INVALID_FIRE_RATE, reject(request));
    }

    @Test
    void rejectedVerdictStillReportsInterval() {
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(with(
                true, true, true, 1, 1, 10.0, 100, null, true, false));
        assertFalse(verdict.allowed());
        assertEquals(2, verdict.intervalTicks());
    }

    @Test
    void nullRequestIsRejected() {
        assertThrows(NullPointerException.class, () -> ShootRequestValidator.validate(null));
    }
}
