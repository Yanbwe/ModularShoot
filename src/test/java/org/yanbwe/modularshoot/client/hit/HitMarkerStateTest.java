package org.yanbwe.modularshoot.client.hit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.network.BulletHitS2CPacket.HitType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic tests for the crosshair hit-marker state machine: colour by
 * outcome, 350 ms lifetime with a linear alpha fade, and replacement by newer
 * hits.
 */
class HitMarkerStateTest {

    @AfterEach
    void resetSharedState() {
        HitMarkerState.shared().clear();
    }

    @Test
    void entityHitIsWhiteAndKillIsRed() {
        HitMarkerState state = new HitMarkerState();
        state.trigger(HitType.ENTITY, false, 1_000L);
        assertEquals(HitMarkerState.COLOR_HIT, state.argb(1_000L));
        assertEquals(0xFFFFFFFF, state.argb(1_000L));
        state.trigger(HitType.ENTITY, true, 1_000L);
        assertEquals(HitMarkerState.COLOR_KILL, state.argb(1_000L));
        assertEquals(0xFFFF3B30, state.argb(1_000L));
    }

    @Test
    void blockHitIsGreyEvenWhenFlaggedAsKill() {
        assertEquals(HitMarkerState.COLOR_BLOCK, HitMarkerState.colorFor(HitType.BLOCK, false));
        assertEquals(HitMarkerState.COLOR_BLOCK, HitMarkerState.colorFor(HitType.BLOCK, true));
        assertEquals(0xFFAAB2BD, HitMarkerState.COLOR_BLOCK);
        HitMarkerState state = new HitMarkerState();
        state.trigger(HitType.BLOCK, true, 0L);
        assertEquals(HitMarkerState.COLOR_BLOCK, state.argb(0L));
    }

    @Test
    void markerLivesFor350MillisecondsThenExpires() {
        HitMarkerState state = new HitMarkerState();
        assertFalse(state.isActive(0L), "a fresh state shows nothing");
        assertEquals(0, state.argb(0L), "an inactive marker is fully transparent");
        state.trigger(HitType.ENTITY, false, 10_000L);
        assertTrue(state.isActive(10_000L));
        assertTrue(state.isActive(10_000L + HitMarkerState.DURATION_NANOS - 1));
        assertFalse(state.isActive(10_000L + HitMarkerState.DURATION_NANOS), "the marker expires at exactly 350 ms");
        assertEquals(0, state.argb(10_000L + HitMarkerState.DURATION_NANOS));
        assertFalse(state.isActive(5_000L), "a timestamp before the trigger is not active");
        assertEquals(350_000_000L, HitMarkerState.DURATION_NANOS);
    }

    @Test
    void alphaFadesLinearlyOverTheLifetime() {
        HitMarkerState state = new HitMarkerState();
        state.trigger(HitType.ENTITY, true, 1_000L);
        int start = state.argb(1_000L);
        assertEquals(0xFF, start >>> 24);
        assertEquals(HitMarkerState.COLOR_KILL & 0x00FFFFFF, start & 0x00FFFFFF, "fading only touches alpha");
        int half = state.argb(1_000L + HitMarkerState.DURATION_NANOS / 2);
        assertEquals(0x80, half >>> 24, "halfway through the marker is about half transparent");
        int late = state.argb(1_000L + HitMarkerState.DURATION_NANOS * 3 / 4);
        assertEquals(0x40, late >>> 24);
        assertTrue((late >>> 24) < (half >>> 24) && (half >>> 24) < (start >>> 24));
    }

    @Test
    void newerHitReplacesThePreviousMarkerAndClearHidesIt() {
        HitMarkerState state = new HitMarkerState();
        state.trigger(HitType.ENTITY, false, 0L);
        state.trigger(HitType.ENTITY, true, 200_000_000L);
        assertEquals(HitMarkerState.COLOR_KILL, state.argb(200_000_000L), "the newest hit decides the colour");
        assertTrue(state.isActive(200_000_000L + HitMarkerState.DURATION_NANOS - 1), "the lifetime restarts with the newer hit");
        assertFalse(state.isActive(200_000_000L + HitMarkerState.DURATION_NANOS));
        state.clear();
        assertFalse(state.isActive(200_000_000L));
        assertEquals(0, state.argb(200_000_000L));
    }

    @Test
    void sharedStateIsTheSingletonUsedByThePipeline() {
        HitMarkerState.shared().trigger(HitType.ENTITY, false, 5L);
        assertTrue(HitMarkerState.shared().isActive(5L));
        assertEquals(HitMarkerState.COLOR_HIT, HitMarkerState.shared().argb(5L));
        HitMarkerState.shared().clear();
        assertFalse(HitMarkerState.shared().isActive(5L));
    }
}

