package org.yanbwe.modularshoot.network;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * State-machine tests for {@link ShootAnimSyncService} (WP-03 / R1):
 * validated packets keep {@code isFiring} alive, periodic resync fires every
 * {@link ShootAnimSyncService#RESYNC_INTERVAL_TICKS} ticks while firing, the
 * timeout flips back to false, and the outbound plans for logout, dimension
 * change, death and start-tracking carry the explicit reset or the current
 * state. The handler-level rejection path (a rejected packet never reaches the
 * service) is exercised against a real server player in
 * {@code ShootingIntegrationGameTests}; the structural guard below keeps the
 * notify call site after the rejection branch.
 */
class ShootAnimStateMachineTest {

    private final ShootAnimSyncService service = new ShootAnimSyncService();

    @AfterEach
    void cleanUp() {
        service.clear();
    }

    @Test
    void validatedPacketsKeepFiringAndResyncEveryTenTicks() {
        UUID id = UUID.randomUUID();
        for (int tick = 1; tick <= ShootAnimSyncService.RESYNC_INTERVAL_TICKS - 1; tick++) {
            service.onShootPacketReceived(id);
            service.advanceTick(id);
            assertTrue(service.drainPendingBroadcasts().isEmpty(),
                    "no resync broadcast before tick " + ShootAnimSyncService.RESYNC_INTERVAL_TICKS);
        }
        service.onShootPacketReceived(id);
        service.advanceTick(id);
        Map<UUID, ShootAnimSyncService.PendingOutbound> pending = service.drainPendingBroadcasts();
        assertEquals(1, pending.size(), "the tenth firing tick emits exactly one resync broadcast");
        ShootAnimSyncService.PendingOutbound out = pending.get(id);
        assertTrue(out.isFiring(), "resync carries the live isFiring state");
        assertEquals(0.0f, out.shootAnimTimer(), 0.0f, "no shot fired yet, so the live timer is zero");
        assertTrue(service.drainPendingBroadcasts().isEmpty(), "pending broadcasts are drained once");
    }

    @Test
    void resyncBroadcastCarriesLiveDecayedTimer() {
        UUID id = UUID.randomUUID();
        service.onShootFired(id); // peak timer, also a pending peak broadcast this tick
        service.drainPendingBroadcasts();
        for (int tick = 1; tick <= ShootAnimSyncService.RESYNC_INTERVAL_TICKS; tick++) {
            service.onShootPacketReceived(id);
            service.advanceTick(id);
        }
        Map<UUID, ShootAnimSyncService.PendingOutbound> pending = service.drainPendingBroadcasts();
        assertEquals(1, pending.size(), "a resync broadcast is pending");
        ShootAnimSyncService.PendingOutbound out = pending.get(id);
        assertTrue(out.isFiring());
        assertEquals(0.0f, out.shootAnimTimer(), 0.0f, "the timer decayed to zero long before the resync");
    }

    @Test
    void activeShootingBroadcastsPeakEveryTickWithoutExtraResync() {
        UUID id = UUID.randomUUID();
        for (int tick = 1; tick <= 15; tick++) {
            service.onShootPacketReceived(id);
            service.onShootFired(id);
            service.advanceTick(id);
            Map<UUID, ShootAnimSyncService.PendingOutbound> pending = service.drainPendingBroadcasts();
            assertEquals(1, pending.size(), "exactly one broadcast per firing tick");
            assertEquals(ShootAnimSyncService.SHOOT_ANIM_PEAK, pending.get(id).shootAnimTimer(), 0.0f,
                    "an actual shot keeps broadcasting the peak, not a decayed resync value");
            assertTrue(pending.get(id).isFiring());
        }
    }

    @Test
    void timeoutFlipsFiringFalseAndStopsResync() {
        UUID id = UUID.randomUUID();
        service.onShootPacketReceived(id);
        for (int i = 0; i < ShootAnimSyncService.FIRING_TIMEOUT_TICKS; i++) {
            service.advanceTick(id);
        }
        Map<UUID, ShootAnimSyncService.PendingOutbound> pending = service.drainPendingBroadcasts();
        assertEquals(1, pending.size(), "the timeout flip is broadcast once");
        assertFalse(pending.get(id).isFiring(), "after the timeout the state is not firing");
        for (int i = 0; i < ShootAnimSyncService.RESYNC_INTERVAL_TICKS + 2; i++) {
            service.advanceTick(id);
        }
        assertTrue(service.drainPendingBroadcasts().isEmpty(),
                "a non-firing player never emits periodic resync broadcasts");
    }

    @Test
    void aNewFiringSessionRestartsTheResyncWindow() {
        UUID id = UUID.randomUUID();
        for (int tick = 1; tick <= 6; tick++) {
            service.onShootPacketReceived(id);
            service.advanceTick(id);
        }
        service.drainPendingBroadcasts();
        // Let the timeout flip isFiring to false and reset the resync counter.
        for (int i = 0; i < ShootAnimSyncService.FIRING_TIMEOUT_TICKS; i++) {
            service.advanceTick(id);
        }
        service.drainPendingBroadcasts();

        for (int tick = 1; tick <= ShootAnimSyncService.RESYNC_INTERVAL_TICKS - 1; tick++) {
            service.onShootPacketReceived(id);
            service.advanceTick(id);
            assertTrue(service.drainPendingBroadcasts().isEmpty(),
                    "the new session counts from zero again (tick " + tick + ")");
        }
        service.onShootPacketReceived(id);
        service.advanceTick(id);
        assertEquals(1, service.drainPendingBroadcasts().size(),
                "the tenth tick of the new session resyncs");
    }

    @Test
    void clearDropsAllStateAndPendingBroadcasts() {
        UUID id = UUID.randomUUID();
        service.onShootFired(id);
        service.clear();
        assertTrue(service.drainPendingBroadcasts().isEmpty());
        // After clear the player is unknown again: one packet restarts at tick 0.
        for (int tick = 1; tick <= ShootAnimSyncService.RESYNC_INTERVAL_TICKS - 1; tick++) {
            service.onShootPacketReceived(id);
            service.advanceTick(id);
            assertTrue(service.drainPendingBroadcasts().isEmpty());
        }
    }

    // --- Structural guard: rejected packets never touch the anim service ----

    @Test
    void rejectedPacketsNeverReachTheAnimService() throws Exception {
        String source = read("src/main/java/org/yanbwe/modularshoot/shooting/ShootPacketHandler.java");
        int validate = source.indexOf("ShootRequestValidator.validate(request)");
        int rejected = source.indexOf("if (verdict.rejected())");
        int notify = source.indexOf("ShootAnimSyncService.getInstance().onShootPacketReceived(player)");
        int fire = source.indexOf("ShootingEngine.fire(player, gunData, fireRate)");

        assertTrue(validate >= 0, "handler validates through ShootRequestValidator");
        assertTrue(rejected > validate, "rejection branch is checked after validation");
        assertTrue(notify > rejected, "anim state is only notified after the rejection branch returned");
        assertTrue(fire > notify, "the anim state is set before the engine runs, never for rejected packets");
        assertEquals(1, count(source, "onShootPacketReceived("), "the handler has exactly one notify call site");
    }

    // --- Lifecycle: outbound reset plans for logout / dimension change / death ---

    @Test
    void firingPlayerResetPlanCarriesExplicitFalseAndLastPosition() {
        UUID id = UUID.randomUUID();
        service.onShootFired(id);
        service.advanceTick(id);
        assertTrue(service.isFiring(id));
        assertEquals(ShootAnimSyncService.SHOOT_ANIM_PEAK - 1f, service.shootAnimTimer(id), 0f);

        ShootAnimSyncService.ResetBroadcast reset = service.dropPlayerForReset(id);
        assertNotNull(reset, "a firing player yields an explicit reset broadcast");
        assertEquals(id, reset.uuid());
        assertFalse(reset.packet().isFiring(), "logout / dimension change / death broadcast isFiring=false");
        assertEquals(0f, reset.packet().shootAnimTimer(), 0f, "and timer 0");
        assertFalse(service.isFiring(id), "the state entry is dropped");
        assertNull(service.dropPlayerForReset(id), "a second reset (state already dropped) broadcasts nothing");
        assertFalse(service.startTrackingSnapshot(id).isFiring(), "a tracker arriving after the reset sees false");
    }

    @Test
    void resetPlanIsNotProducedForIdlePlayers() {
        UUID id = UUID.randomUUID();
        assertNull(service.dropPlayerForReset(id), "unknown player: nothing to reset");
        service.onShootPacketReceived(id);
        service.advanceTick(id);
        service.advanceTick(id);
        assertFalse(service.isFiring(id), "the timeout already flipped the firing flag");
        assertNull(service.dropPlayerForReset(id), "an idle player (not firing, timer 0) produces no reset");
        assertTrue(service.drainPendingBroadcasts().isEmpty(), "the dropped idle state has no pending broadcast");
    }

    @Test
    void startTrackingSnapshotReportsCurrentState() {
        UUID id = UUID.randomUUID();
        ShootAnimSyncService.PendingOutbound idle = service.startTrackingSnapshot(id);
        assertEquals(id, idle.uuid());
        assertFalse(idle.isFiring());
        assertEquals(0f, idle.shootAnimTimer(), 0f);

        service.onShootPacketReceived(id);
        service.onShootFired(id);
        ShootAnimSyncService.PendingOutbound firing = service.startTrackingSnapshot(id);
        assertTrue(firing.isFiring(), "a tracker arriving mid-firing sees the current firing state");
        assertEquals(ShootAnimSyncService.SHOOT_ANIM_PEAK, firing.shootAnimTimer(), 0f,
                "and the current animation timer");
    }

    private static int count(String haystack, String needle) {
        int count = 0;
        int index = 0;
        while ((index = haystack.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static String read(String relative) throws Exception {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 8 && dir != null; i++) {
            Path candidate = dir.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("cannot locate " + relative);
    }
}
