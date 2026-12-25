package org.yanbwe.modularshoot.shooting;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative fire-rate controller driven by the global server tick
 * counter.
 *
 * <p>Implements the fire-rate gate. The server
 * is the sole authority on when a shot may fire: every
 * {@link org.yanbwe.modularshoot.network.ShootC2SPacket ShootC2SPacket} is
 * checked against a per-player, per-gun last-shoot tick, and the request is
 * rejected when it arrives before the computed tick interval has elapsed.</p>
 *
 * <p><b>Interval calculation:</b> the {@code fire_rate} attribute is expressed
 * in shots per second and converted by {@link FireRateMath#computeInterval(double)}.
 * Only finite, strictly positive rates can fire; a rate of {@code 0}, a negative
 * value, {@code NaN} or an infinity never releases a shot and never commits a
 * cooldown.</p>
 *
 * <p><b>Commit after validation.</b> The shoot pipeline first validates
 * the packet, computes attributes and traits and builds the variant pool and
 * predicates without touching fire-rate state. Only when the whole plan was
 * built does it call {@link #commit(UUID, ResourceLocation, int)}; a cancelled
 * {@code PreShootEvent} restores the previous tick through
 * {@link #rollback(CommitToken)}. A failed validation or variant build therefore
 * never consumes the cooldown. {@link #canShoot(ServerPlayer, ResourceLocation, double)}
 * remains as the check-and-commit convenience for callers that have nothing
 * else to validate.</p>
 *
 * <p><b>Tick-driven, not wall-clock:</b> the counter comes from
 * {@link MinecraftServer#getTickCount()}, so when the server TPS drops the
 * actual fire rate drops proportionally. The framework never performs
 * wall-clock-based catch-up; a dropped packet simply means one fewer shot,
 * with no cascading desync.</p>
 *
 * <p><b>State:</b> a {@code player uuid &rarr; (gun id &rarr; last shoot tick)}
 * map tracks the last accepted shot per player per gun. The state is mutated
 * only on the main game thread (NeoForge runs payload handlers there), so a
 * plain {@link HashMap} is sufficient.</p>
 */
public final class FireRateController {

    /** Per-player, per-gun last shoot tick: player uuid &rarr; (gun id &rarr; last shoot tick). */
    private static final Map<UUID, Map<ResourceLocation, Integer>> lastShootTicks = new HashMap<>();

    private FireRateController() {
    }

    /**
     * Pure readiness check: whether a shot with {@code fireRate} is allowed
     * {@code currentTick} ticks into the server lifetime, given the recorded
     * {@code lastShootTick} (may be {@code null} when this gun never fired).
     *
     * <p>Invalid fire rates are never ready. No state is read or written.</p>
     *
     * @param currentTick   the server tick counter
     * @param lastShootTick the tick of the previous accepted shot, or {@code null}
     * @param fireRate      the effective fire rate in shots per second
     * @return {@code true} when the interval has elapsed
     */
    public static boolean isReady(int currentTick, @Nullable Integer lastShootTick, double fireRate) {
        if (!FireRateMath.isValidFireRate(fireRate)) {
            return false;
        }
        if (lastShootTick == null) {
            return true;
        }
        long elapsed = (long) currentTick - lastShootTick;
        return elapsed >= FireRateMath.computeInterval(fireRate);
    }

    /**
     * Checks whether the player may fire the given gun this tick under the
     * fire-rate limit, and records the current tick as the last-shoot tick
     * when the shot is allowed.
     *
     * <p>When the shot is rejected (interval not yet elapsed, invalid fire
     * rate, or no server available) the last-shoot tick is left unchanged, so
     * a later valid request is not penalised for an earlier rejected one.</p>
     *
     * @param player   the shooting player; must not be {@code null}
     * @param gunId    the gun definition id of the main-hand gun; must not be
     *                 {@code null}
     * @param fireRate the final {@code fire_rate} attribute value (shots per
     *                 second); non-finite or {@code <= 0} means the gun never fires
     * @return {@code true} if the shot may proceed (and the last-shoot tick
     *         has been updated); {@code false} if the request must be dropped
     */
    public static boolean canShoot(ServerPlayer player, ResourceLocation gunId, double fireRate) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(gunId, "gunId");
        if (!FireRateMath.isValidFireRate(fireRate)) {
            return false;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        int currentTick = server.getTickCount();
        UUID playerId = player.getUUID();
        if (!isReady(currentTick, lastShootTick(playerId, gunId), fireRate)) {
            return false;
        }
        setLastShootTick(playerId, gunId, currentTick);
        return true;
    }

    /**
     * Returns the last recorded shoot tick for the given player and gun, or
     * {@code null} when the player has never fired this gun.
     *
     * @param playerId the player uuid
     * @param gunId    the gun definition id
     * @return the last shoot tick, or {@code null} when no shot has been recorded
     */
    public static @Nullable Integer lastShootTick(UUID playerId, ResourceLocation gunId) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(gunId, "gunId");
        Map<ResourceLocation, Integer> perPlayer = lastShootTicks.get(playerId);
        return perPlayer == null ? null : perPlayer.get(gunId);
    }

    /**
     * Records {@code tick} as the last-shoot tick for this player and gun.
     *
     * <p>Must only be called after the whole shot plan (validation, attributes,
     * traits, variant pool, predicates) was built successfully.</p>
     *
     * @param playerId the player uuid
     * @param gunId    the gun definition id
     * @param tick     the tick at which the shot is being committed
     * @return a token capturing the previous value, to be passed to
     *         {@link #rollback(CommitToken)} when the shot is cancelled afterwards
     */
    public static CommitToken commit(UUID playerId, ResourceLocation gunId, int tick) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(gunId, "gunId");
        Integer previous = lastShootTick(playerId, gunId);
        setLastShootTick(playerId, gunId, tick);
        return new CommitToken(playerId, gunId, previous);
    }

    /**
     * Restores the state captured by {@link #commit(UUID, ResourceLocation, int)}:
     * a cancelled shot consumes no cooldown and leaves the previous shot's tick
     * (if any) in place.
     *
     * @param token the token returned by {@code commit}; must not be {@code null}
     */
    public static void rollback(CommitToken token) {
        Objects.requireNonNull(token, "token");
        if (token.previousTick() == null) {
            Map<ResourceLocation, Integer> perPlayer = lastShootTicks.get(token.playerId());
            if (perPlayer != null) {
                perPlayer.remove(token.gunId());
            }
        } else {
            setLastShootTick(token.playerId(), token.gunId(), token.previousTick());
        }
    }

    /**
     * Records the last shoot tick for the given player and gun, creating the
     * per-player sub-map on first access.
     *
     * @param playerId the player uuid
     * @param gunId    the gun definition id
     * @param tick     the tick at which the shot was accepted
     */
    private static void setLastShootTick(UUID playerId, ResourceLocation gunId, int tick) {
        lastShootTicks.computeIfAbsent(playerId, k -> new HashMap<>()).put(gunId, tick);
    }

    /**
     * Clears all fire-rate state for the given player.
     *
     * <p>Should be called when the player disconnects to avoid retaining
     * per-player state indefinitely. Safe to call even when no state exists.</p>
     *
     * @param playerId the player uuid to clear; must not be {@code null}
     */
    public static void clearPlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        lastShootTicks.remove(playerId);
    }

    /**
     * Opaque record of one committed cooldown write, used to roll it back when
     * the shot is cancelled after the commit (for example by a cancelling
     * {@code PreShootEvent} listener).
     *
     * @param playerId     the player uuid
     * @param gunId        the gun definition id
     * @param previousTick the tick recorded before the commit, or {@code null}
     *                     when the gun had never fired
     */
    public record CommitToken(UUID playerId, ResourceLocation gunId, @Nullable Integer previousTick) {
    }
}
