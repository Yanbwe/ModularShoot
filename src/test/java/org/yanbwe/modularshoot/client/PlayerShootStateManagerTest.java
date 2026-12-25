package org.yanbwe.modularshoot.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.network.ShootAnimSyncService;

/**
 * Client-side shoot state fixture (WP-03 / R1): the firing flag is independent
 * of the animation timer, tick decay keeps the flag until an explicit release
 * or clear, and state of remote players is dropped when their entity vanishes
 * from the client level or when the client level changes dimension.
 */
class PlayerShootStateManagerTest {

    private final PlayerShootStateManager manager = PlayerShootStateManager.getInstance();

    @BeforeEach
    void reset() {
        manager.clear();
    }

    @AfterEach
    void cleanUp() {
        manager.clear();
    }

    @Test
    void tickDecayKeepsFiringFlagUntilExplicitKeyRelease() {
        UUID local = UUID.randomUUID();
        manager.setFiring(local, true);
        manager.setAnimTimer(local, ShootAnimSyncService.SHOOT_ANIM_PEAK);
        for (int i = 0; i < 10; i++) {
            manager.tickDecay();
        }
        assertTrue(manager.isFiring(local), "tick decay never clears the firing flag");
        assertEquals(0f, manager.getAnimTimer(local), 0f, "the timer decays to zero and stops there");

        manager.setFiring(local, false); // attack key released
        assertFalse(manager.isFiring(local));
        assertEquals(0f, manager.getAnimTimer(local), 0f);
        manager.tickDecay();
        assertEquals(new PlayerShootStateManager.PlayerShootState(false, 0f), manager.getState(local),
                "after the explicit release the idle entry is pruned");
    }

    @Test
    void firingFlagSurvivesTimerDecay() {
        UUID id = UUID.randomUUID();
        manager.setFiring(id, true);
        manager.setAnimTimer(id, 2f);
        manager.tickDecay();
        assertTrue(manager.isFiring(id));
        assertEquals(1f, manager.getAnimTimer(id), 0f);
        manager.tickDecay();
        assertTrue(manager.isFiring(id), "the flag stays true after the timer reached zero");
        assertEquals(0f, manager.getAnimTimer(id), 0f);
    }

    @Test
    void vanishedRemoteEntityIsPrunedButLocalPlayerStays() {
        UUID local = UUID.randomUUID();
        UUID vanished = UUID.randomUUID();
        UUID present = UUID.randomUUID();
        manager.setFiring(local, true);
        manager.setFiring(vanished, true);
        manager.setAnimTimer(vanished, 4f);
        manager.setFiring(present, true);
        manager.setAnimTimer(present, 3f);

        int removed = manager.pruneVanished(local, uuid -> uuid.equals(local) || uuid.equals(present));

        assertEquals(1, removed, "only the remote entry whose entity vanished from the level is removed");
        assertFalse(manager.isFiring(vanished));
        assertEquals(0f, manager.getAnimTimer(vanished), 0f);
        assertTrue(manager.isFiring(local), "the local player entry is never pruned");
        assertTrue(manager.isFiring(present), "a remote player still present in the level keeps its state");
        assertEquals(3f, manager.getAnimTimer(present), 0f);
    }

    @Test
    void dimensionChangeClearsRemoteStatesOnly() {
        UUID local = UUID.randomUUID();
        UUID remote = UUID.randomUUID();
        manager.setFiring(local, true);
        manager.setFiring(remote, true);
        manager.setAnimTimer(remote, 2f);

        int removed = manager.clearRemoteStates(local);

        assertEquals(1, removed);
        assertTrue(manager.isFiring(local), "the local player entry survives a dimension change");
        assertFalse(manager.isFiring(remote), "remote players of the previous dimension are dropped");
        assertEquals(0f, manager.getAnimTimer(remote), 0f);
    }

    @Test
    void clearDropsAllState() {
        UUID local = UUID.randomUUID();
        UUID remote = UUID.randomUUID();
        manager.setFiring(local, true);
        manager.setFiring(remote, true);
        manager.setAnimTimer(remote, 5f);

        manager.clear();

        assertFalse(manager.isFiring(local));
        assertFalse(manager.isFiring(remote));
        assertEquals(0f, manager.getAnimTimer(remote), 0f);
    }
}
