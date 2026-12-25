package org.yanbwe.modularshoot.network;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import org.yanbwe.modularshoot.ModularShoot;

/**
 * Server-side shoot animation state tracker and synchronization broadcaster.
 *
 * <p>Maintains per-player "recently shooting" state on the server and
 * broadcasts {@link ShootAnimS2CPacket}s to nearby clients so that remote
 * players see the third-person shoot animation and the {@code while_firing}
 * texture mode. The server is the authority for remote-player visibility;
 * the local player's own state is maintained client-side with zero delay
 * (see {@link org.yanbwe.modularshoot.client.PlayerShootStateManager}).</p>
 *
 * <p><b>State machine (per player):</b></p>
 * <ul>
 *   <li>Receiving a {@code ShootC2SPacket} that passed <em>all</em> server-side
 *       validation sets {@code isFiring=true} and resets the 2-tick timeout
 *       counter (see {@link #onShootPacketReceived}; the packet handler only
 *       calls it after validation succeeded).</li>
 *   <li>When a shot actually fires (shooting step 8), the animation timer is
 *       set to the peak (see {@link #onShootFired}).</li>
 *   <li>Each server tick, the timeout counter increments; when it reaches
 *       {@value #FIRING_TIMEOUT_TICKS} ticks without a new shoot packet,
 *       {@code isFiring} flips to {@code false} and a final false broadcast is
 *       queued. The timer also decays by 1 per tick.</li>
 *   <li>While {@code isFiring} is true the current state is re-broadcast every
 *       {@value #RESYNC_INTERVAL_TICKS} ticks (periodic resync), so a client
 *       that missed a packet converges to the server state.</li>
 *   <li>A tracker that starts observing the shooter
 *       ({@link PlayerEvent.StartTracking}) immediately receives the shooter's
 *       current state.</li>
 *   <li>Logout, dimension change and death explicitly broadcast
 *       {@code isFiring=false} to nearby trackers and reset the state.</li>
 * </ul>
 *
 * <p><b>Broadcast batching.</b> Broadcasts are
 * no longer emitted eagerly from {@code onShootFired} or from the timeout
 * flip. Instead they are deferred: each player is marked as needing a
 * broadcast (with the tick's peak timer recorded), and a single
 * {@link ServerTickEvent.Post} flush sends one {@link ShootAnimS2CPacket} per
 * pending player. This guarantees each player broadcasts <em>at most once per
 * tick</em>, and when the player fires many shots in one tick only the peak
 * animation timer is transmitted &mdash; collapsing O(shots) packets into one
 * per player per tick (最多 1 tick 延迟，符合要求).</p>
 *
 * <p><b>Broadcast target:</b> the shooter is excluded from the broadcast
 * (they maintain their own state with zero delay), so only nearby remote
 * clients receive the packet.</p>
 *
 * <p><b>Registration:</b> registered on the NeoForge game event bus without a
 * side filter. {@link ServerTickEvent.Post} only fires on the logical server,
 * so the handler is effectively server-only.</p>
 *
 * <p><b>Testability:</b> the bookkeeping (state + batching) is exposed through
 * package-private {@code UUID}-based overloads and
 * {@link #drainPendingBroadcasts()}, so the one-broadcast-per-tick and
 * peak-preservation contracts can be unit tested without a
 * {@link ServerPlayer} or the network stack.</p>
 *
 * @see ShootAnimS2CPacket
 * @see org.yanbwe.modularshoot.client.PlayerShootStateManager
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class ShootAnimSyncService {

    /** Peak animation timer value (in ticks) set when a shot fires. */
    public static final float SHOOT_ANIM_PEAK = 5.0f;

    /** Number of ticks without a shoot packet before a player is considered to have stopped firing. */
    public static final int FIRING_TIMEOUT_TICKS = 2;

    /** While firing, the current state is re-broadcast every this many ticks (periodic resync). */
    public static final int RESYNC_INTERVAL_TICKS = 10;

    /** Radius (in blocks) within which clients receive the animation broadcast. */
    public static final double BROADCAST_RADIUS = 64.0;

    private static final ShootAnimSyncService INSTANCE = new ShootAnimSyncService();

    private final Map<UUID, ServerShootState> states = new HashMap<>();

    ShootAnimSyncService() {
    }

    /**
     * {@return the singleton server-side sync service instance}
     */
    public static ShootAnimSyncService getInstance() {
        return INSTANCE;
    }

    /**
     * Called when a {@code ShootC2SPacket} is received from a player.
     *
     * <p>Marks the player as firing and resets the 2-tick timeout counter.
     * {@link org.yanbwe.modularshoot.shooting.ShootPacketHandler} calls this only after <em>all</em> packet
     * validation passed (container state, gun, gun data, modifier version,
     * alive/spectator state, fire rate and cooldown), so a rejected packet
     * never flips the animation state.</p>
     *
     * @param player the shooting server player; must not be {@code null}
     */
    public void onShootPacketReceived(ServerPlayer player) {
        rememberPosition(player.getUUID(), player.position());
        onShootPacketReceived(player.getUUID());
    }

    /** Records the shooter's latest position for cleanup broadcasts. */
    private void rememberPosition(UUID uuid, Vec3 pos) {
        ServerShootState state = getOrCreate(uuid);
        state.lastX = pos.x;
        state.lastY = pos.y;
        state.lastZ = pos.z;
    }

    /**
     * Package-private UUID overload used for pure unit testing.
     *
     * @param uuid the shooting player's UUID
     */
    void onShootPacketReceived(UUID uuid) {
        ServerShootState state = getOrCreate(uuid);
        state.isFiring = true;
        state.ticksSinceLastPacket = 0;
        // Do not reset ticksSinceResync here: validated packets arrive every tick
        // while the trigger is held, and resetting would starve the periodic
        // resync. Only an actual shot broadcast (onShootFired) or the timeout
        // flip restarts the resync window.
    }

    /**
     * Called when a shot actually fires (shooting step 8) to set the
     * animation timer to the peak and schedule the tick-end broadcast.
     *
     * <p>Marks the player as pending-broadcast for this tick and records the
     * peak timer; the packet itself is sent once at tick end
     * ({@link #onServerTickPost}). Multiple calls within the same tick keep
     * the peak value — later fires overwrite nothing except the (identical)
     * peak, and only one broadcast per player per tick is emitted.</p>
     *
     * @param player the shooting server player; must not be {@code null}
     */
    public void onShootFired(ServerPlayer player) {
        rememberPosition(player.getUUID(), player.position());
        onShootFired(player.getUUID());
    }

    /**
     * Package-private UUID overload used for pure unit testing.
     *
     * @param uuid the firing player's UUID
     */
    void onShootFired(UUID uuid) {
        ServerShootState state = getOrCreate(uuid);
        state.isFiring = true;
        state.shootAnimTimer = SHOOT_ANIM_PEAK;
        state.pendingBroadcast = true;
        state.pendingAnimTimer = SHOOT_ANIM_PEAK;
        state.ticksSinceResync = 0;
    }

    /**
     * Per-server-tick hook: advances the timeout counter for every online
     * player, flips {@code isFiring} to {@code false} when the timeout is
     * reached, decays the animation timer, then flushes all pending
     * broadcasts — sending at most one {@link ShootAnimS2CPacket} per player.
     *
     * @param event the post server-tick event
     */
    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ShootAnimSyncService mgr = getInstance();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            mgr.advanceTick(player.getUUID());
        }
        mgr.flushAll(server);
    }

    /**
     * Advances the per-player state for one tick (pure: no network IO).
     *
     * @param uuid the online player's UUID
     */
    void advanceTick(UUID uuid) {
        ServerShootState state = states.get(uuid);
        if (state == null) {
            return;
        }
        state.ticksSinceLastPacket++;
        if (state.ticksSinceLastPacket >= FIRING_TIMEOUT_TICKS && state.isFiring) {
            state.isFiring = false;
            state.ticksSinceResync = 0;
            // Clear any peak recorded by a same-tick onShootFired so the merged
            // single packet is never a contradictory (false, PEAK): the timeout
            // flip carries the already-decayed live timer value, not the stale
            // shoot-tick peak.
            state.pendingAnimTimer = 0f;
            state.pendingBroadcast = true;
        }
        if (state.shootAnimTimer > 0f) {
            state.shootAnimTimer -= 1f;
        }
        if (state.isFiring) {
            state.ticksSinceResync++;
            if (state.ticksSinceResync >= RESYNC_INTERVAL_TICKS) {
                // Periodic resync while firing: queue the live state. Setting the
                // pending peak to 0 makes drainPendingBroadcasts fall back to the
                // live decayed timer; a same-tick shot still wins with its peak.
                state.ticksSinceResync = 0;
                state.pendingBroadcast = true;
                state.pendingAnimTimer = 0f;
            }
        }
    }

    /**
     * Flushes all pending broadcasts for the current tick, sending one
     * {@link ShootAnimS2CPacket} per pending online player and clearing the
     * pending markers.
     *
     * @param server the server whose online players should receive broadcasts
     */
    private void flushAll(MinecraftServer server) {
        Map<UUID, PendingOutbound> pending = drainPendingBroadcasts();
        for (PendingOutbound out : pending.values()) {
            ServerPlayer player = server.getPlayerList().getPlayer(out.uuid());
            if (player != null) {
                send(player, new ShootAnimS2CPacket(out.uuid(), out.isFiring(), out.shootAnimTimer()));
            }
        }
    }

    /**
     * Removes the per-player state entry when a player logs out, preventing
     * unbounded growth of the {@link #states} map.
     *
     * <p>Without this hook every player who ever fires a shot would leave a
     * residual entry in {@code states} forever, since the timeout counter in
     * {@link #advanceTick} only flips {@code isFiring} to {@code false} but
     * never removes the entry. On a long-running server this causes a
     * steadily growing memory leak.</p>
     *
     * <p>Mirrors the cleanup pattern in
     * {@link GunSyncService#onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent)}
     * and
     * {@link BulletSyncService#onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent)},
     * both of which remove the disconnecting player's entries from their
     * respective state maps on the same event.</p>
     *
     * @param event the player-logged-out event
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            getInstance().states.remove(event.getEntity().getUUID());
            return;
        }
        // The leaving player is no longer in the level; send the explicit false
        // to everyone who was near the shooter's last position.
        ResetBroadcast reset = getInstance().dropPlayerForReset(player.getUUID());
        if (reset != null) {
            PacketDistributor.sendToPlayersNear(player.serverLevel(), null,
                    reset.x(), reset.y(), reset.z(), BROADCAST_RADIUS, reset.packet());
        }
    }

    /**
     * Dimension change: explicitly broadcast {@code isFiring=false} to nearby
     * players in the dimension the shooter is leaving, then drop the state.
     * Trackers in the new dimension receive the (false) state when they start
     * tracking the player.
     *
     * @param event the dimension-change event
     */
    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ResetBroadcast reset = getInstance().dropPlayerForReset(player.getUUID());
        if (reset == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        ServerLevel from = server == null ? null : server.getLevel(event.getFrom());
        if (from != null) {
            PacketDistributor.sendToPlayersNear(from, null,
                    reset.x(), reset.y(), reset.z(), BROADCAST_RADIUS, reset.packet());
        }
    }

    /**
     * Death: explicitly broadcast {@code isFiring=false} to nearby players and
     * drop the state so a dead shooter never keeps a stale firing flag.
     *
     * @param event the living-death event
     */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ResetBroadcast reset = getInstance().dropPlayerForReset(player.getUUID());
        if (reset == null) {
            return;
        }
        Vec3 pos = player.position();
        PacketDistributor.sendToPlayersNear(player.serverLevel(), null,
                pos.x, pos.y, pos.z, BROADCAST_RADIUS, reset.packet());
    }

    /**
     * A tracker started observing a player: send the tracked player's current
     * shoot state immediately (default {@code false, 0} when no state exists),
     * so late observers converge without waiting for the next shot.
     *
     * @param event the start-tracking event
     */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer tracker)
                || !(event.getTarget() instanceof ServerPlayer target)) {
            return;
        }
        PendingOutbound snapshot = getInstance().startTrackingSnapshot(target.getUUID());
        PacketDistributor.sendToPlayer(tracker,
                new ShootAnimS2CPacket(snapshot.uuid(), snapshot.isFiring(), snapshot.shootAnimTimer()));
    }

    /**
     * Pure outbound plan for a player leaving the firing state (logout,
     * dimension change or death): removes the player's state and, when there was
     * a firing state or a live timer, returns the explicit
     * {@code isFiring=false, shootAnimTimer=0} reset together with the last known
     * shooter position used to pick the nearby recipients.
     *
     * @param uuid the leaving player's UUID
     * @return the reset to broadcast, or {@code null} when the player had no
     *         firing state to reset
     */
    public @Nullable ResetBroadcast dropPlayerForReset(UUID uuid) {
        ServerShootState state = states.remove(uuid);
        if (state == null || (!state.isFiring && state.shootAnimTimer <= 0f)) {
            return null;
        }
        return new ResetBroadcast(uuid, state.lastX, state.lastY, state.lastZ);
    }

    /**
     * Pure outbound plan for {@link PlayerEvent.StartTracking}: the tracked
     * player's current state, or {@code isFiring=false, shootAnimTimer=0} when
     * no state exists.
     *
     * @param targetUuid the tracked player's UUID
     * @return the state to send to the new tracker (never {@code null})
     */
    public PendingOutbound startTrackingSnapshot(UUID targetUuid) {
        ServerShootState state = states.get(targetUuid);
        return state == null
                ? new PendingOutbound(targetUuid, false, 0f)
                : new PendingOutbound(targetUuid, state.isFiring, state.shootAnimTimer);
    }

    /**
     * {@return whether the player is currently in the server-side firing state}
     *
     * @param uuid the player UUID
     */
    public boolean isFiring(UUID uuid) {
        ServerShootState state = states.get(uuid);
        return state != null && state.isFiring;
    }

    /**
     * {@return the server-side animation timer of the player, or {@code 0} when no state exists}
     *
     * @param uuid the player UUID
     */
    public float shootAnimTimer(UUID uuid) {
        ServerShootState state = states.get(uuid);
        return state == null ? 0f : state.shootAnimTimer;
    }

    /**
     * Collects and clears the pending broadcasts for the current tick: at
     * most one {@link PendingOutbound} per player, carrying the peak animation
     * timer when a shot fired this tick (or the live decayed timer on a
     * timeout flip).
     *
     * <p>This is the pure contract consumed by {@link #flushAll}; exposing it
     * package-private lets unit tests verify the one-broadcast-per-tick and
     * peak-preservation guarantees without the network stack.</p>
     *
     * @return a map of player UUID to the single outbound state to send; empty
     *         when no player has a pending broadcast
     */
    Map<UUID, PendingOutbound> drainPendingBroadcasts() {
        Map<UUID, PendingOutbound> out = new HashMap<>();
        for (Map.Entry<UUID, ServerShootState> entry : states.entrySet()) {
            ServerShootState state = entry.getValue();
            if (state.pendingBroadcast) {
                float timer = state.pendingAnimTimer > 0f ? state.pendingAnimTimer : state.shootAnimTimer;
                out.put(entry.getKey(), new PendingOutbound(entry.getKey(), state.isFiring, timer));
                state.pendingBroadcast = false;
                state.pendingAnimTimer = 0f;
            }
        }
        return out;
    }

    /**
     * Sends a {@link ShootAnimS2CPacket} to all clients within
     * {@link #BROADCAST_RADIUS} of the player, excluding the shooter.
     *
     * @param player the shooting server player
     * @param packet the state packet to broadcast
     */
    private void send(ServerPlayer player, ShootAnimS2CPacket packet) {
        Vec3 pos = player.position();
        PacketDistributor.sendToPlayersNear(
                player.serverLevel(), player, pos.x, pos.y, pos.z, BROADCAST_RADIUS, packet);
    }

    /**
     * Returns the existing state for the given UUID, or creates a new default
     * entry if none exists.
     *
     * @param uuid the player UUID
     * @return the state entry (never {@code null})
     */
    private ServerShootState getOrCreate(UUID uuid) {
        return states.computeIfAbsent(uuid, k -> new ServerShootState());
    }

    /**
     * Clears all per-player server state.
     */
    public void clear() {
        states.clear();
    }

    /**
     * Explicit reset broadcast planned when a firing player logs out, changes
     * dimension or dies: {@code isFiring=false, shootAnimTimer=0} sent near the
     * shooter's last known position.
     *
     * @param uuid the leaving player's UUID
     * @param x    last known shooter x position
     * @param y    last known shooter y position
     * @param z    last known shooter z position
     */
    public record ResetBroadcast(UUID uuid, double x, double y, double z) {
        /** {@return the reset packet carried by this plan} */
        public ShootAnimS2CPacket packet() {
            return new ShootAnimS2CPacket(uuid, false, 0f);
        }
    }

    /**
     * The single outbound animation state scheduled for one player in one
     * tick.
     *
     * @param uuid           the player UUID the packet targets
     * @param isFiring       whether the player is in the firing state
     * @param shootAnimTimer the animation timer to transmit (peak on a shot,
     *                       live value on a timeout flip)
     */
    public record PendingOutbound(UUID uuid, boolean isFiring, float shootAnimTimer) {
    }

    /**
     * Mutable per-player server-side shoot state.
     *
     * <p>Mutated in place every tick by {@link #advanceTick} to avoid per-tick
     * allocation in the server tick loop. Fields are accessed directly by the
     * enclosing service.</p>
     */
    private static final class ServerShootState {
        private boolean isFiring;
        private int ticksSinceLastPacket;
        private float shootAnimTimer;
        /** True when this player needs a single broadcast at tick end. */
        private boolean pendingBroadcast;
        /** Peak timer recorded when a shot fired this tick (0 = none). */
        private float pendingAnimTimer;
        /** Ticks since the last periodic resync while firing. */
        private int ticksSinceResync;
        /** Last known shooter position, used for logout/dimension/death false broadcasts. */
        private double lastX;
        private double lastY;
        private double lastZ;
    }
}
