package org.yanbwe.modularshoot.network;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link ActionThrottle}: at most one accepted action per player
 * per tick and a configurable minimum interval between accepted actions.
 */
class ActionThrottleTest {

    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private ActionThrottle throttle;

    @BeforeEach
    void setUp() {
        throttle = new ActionThrottle();
    }

    @Test
    void firstActionIsAcceptedAndRecorded() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(Integer.valueOf(100), throttle.lastAcceptedTick(ALICE));
    }

    @Test
    void secondActionInSameTickIsDuplicate() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(ActionThrottle.Decision.DUPLICATE_TICK, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(ActionThrottle.Decision.DUPLICATE_TICK, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(Integer.valueOf(100), throttle.lastAcceptedTick(ALICE),
                "a rejected packet must not move the last accepted tick");
    }

    @Test
    void actionInsideMinimumIntervalIsTooSoon() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(ActionThrottle.Decision.TOO_SOON, throttle.tryAccept(ALICE, 101, 2));
        assertEquals(Integer.valueOf(100), throttle.lastAcceptedTick(ALICE));
    }

    @Test
    void actionAtMinimumIntervalIsAccepted() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 102, 2));
        assertEquals(Integer.valueOf(102), throttle.lastAcceptedTick(ALICE));
        assertEquals(ActionThrottle.Decision.TOO_SOON, throttle.tryAccept(ALICE, 103, 2));
    }

    @Test
    void intervalOfOneAcceptsEveryNextTick() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 1));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 101, 1));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 102, 1));
    }

    @Test
    void nonPositiveIntervalIsClampedToOne() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 0));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 101, -5));
    }

    @Test
    void playersAreThrottledIndependently() {
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(BOB, 100, 2),
                "another player's action in the same tick is accepted");
        assertEquals(ActionThrottle.Decision.DUPLICATE_TICK, throttle.tryAccept(BOB, 100, 2));
        assertEquals(ActionThrottle.Decision.TOO_SOON, throttle.tryAccept(BOB, 101, 2));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 102, 2));
    }

    @Test
    void clearPlayerForgetsOnlyThatPlayer() {
        throttle.tryAccept(ALICE, 100, 2);
        throttle.tryAccept(BOB, 100, 2);
        throttle.clearPlayer(ALICE);
        assertNull(throttle.lastAcceptedTick(ALICE));
        assertEquals(ActionThrottle.Decision.ACCEPT, throttle.tryAccept(ALICE, 100, 2),
                "after logout state is gone, so the same tick is accepted again");
        assertEquals(ActionThrottle.Decision.TOO_SOON, throttle.tryAccept(BOB, 101, 2));
    }

    @Test
    void clearForgetsEveryPlayer() {
        throttle.tryAccept(ALICE, 100, 2);
        throttle.tryAccept(BOB, 100, 2);
        throttle.clear();
        assertNull(throttle.lastAcceptedTick(ALICE));
        assertNull(throttle.lastAcceptedTick(BOB));
    }

    @Test
    void tickGoingBackwardsNeverBypassesTheThrottle() {
        throttle.tryAccept(ALICE, 100, 2);
        assertEquals(ActionThrottle.Decision.DUPLICATE_TICK, throttle.tryAccept(ALICE, 50, 2));
        assertEquals(Integer.valueOf(100), throttle.lastAcceptedTick(ALICE));
    }

    @Test
    void nullPlayerIsRejected() {
        assertThrows(NullPointerException.class, () -> throttle.tryAccept(null, 1, 2));
    }

    @Test
    void sharedInstanceIsAvailable() {
        assertNotNull(ActionThrottle.getInstance());
        assertEquals(ActionThrottle.getInstance(), ActionThrottle.getInstance());
    }
}
