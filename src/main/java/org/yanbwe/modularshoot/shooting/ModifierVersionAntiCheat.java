package org.yanbwe.modularshoot.shooting;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;

/**
 * Server-side modifier-version anti-cheat bookkeeping.
 *
 * <p>Every {@code ShootC2SPacket} carries the {@code modifierVersion} the
 * client believes the main-hand gun has. {@link ShootRequestValidator} rejects
 * every packet whose version differs from the server's
 * {@link org.yanbwe.modularshoot.component.GunData#modifierVersion()}, so a
 * stale client can never fire. This class keeps the per-player count of
 * consecutive mismatches purely to decide when a cheat verdict is logged: three
 * consecutive mismatches emit one rate-limited {@code WARN} (player name,
 * packet version, server version) and reset the counter. A matching packet also
 * resets the counter. The player is never kicked, to avoid false positives from
 * network jitter or legitimate plugin install/remove timing.</p>
 *
 * <p><b>Log throttling:</b> the verdict log goes through
 * {@link RateLimitedLogger} with the key
 * {@code anticheat:<player uuid>:modifier_version}, so a client that keeps
 * sending mismatched packets cannot flood the log even across verdicts.</p>
 *
 * <p><b>State:</b> a {@code player uuid → consecutive mismatch counter} map,
 * mutated only on the main game thread (NeoForge runs payload handlers there),
 * so a plain {@link HashMap} is sufficient.</p>
 */
public final class ModifierVersionAntiCheat {

    /** Number of consecutive mismatches that triggers a cheat verdict log. */
    public static final int CHEAT_THRESHOLD = 3;

    /** Per-player consecutive mismatch counter. */
    private static final Map<UUID, Integer> mismatchStreaks = new HashMap<>();

    private ModifierVersionAntiCheat() {
    }

    /**
     * Records one rejected mismatching packet. When the player reaches
     * {@link #CHEAT_THRESHOLD} consecutive mismatches a rate-limited cheat
     * verdict is logged and the counter restarts at zero.
     *
     * @param playerId      the player uuid
     * @param playerName    the player name shown in the log
     * @param packetVersion the modifier version carried by the packet
     * @param serverVersion the modifier version of the server-side gun data
     */
    public static void recordMismatch(UUID playerId, String playerName, int packetVersion, int serverVersion) {
        Objects.requireNonNull(playerId, "playerId");
        int streak = mismatchStreaks.merge(playerId, 1, Integer::sum);
        if (streak < CHEAT_THRESHOLD) {
            return;
        }
        RateLimitedLogger.warn(
                "anticheat:" + playerId + ":modifier_version",
                "Modifier version anti-cheat triggered for player " + playerName
                        + ": packet version=" + packetVersion + ", server version=" + serverVersion
                        + ", consecutive mismatches=" + streak,
                null);
        mismatchStreaks.put(playerId, 0);
    }

    /** Resets the consecutive mismatch counter after a matching packet. */
    public static void recordMatch(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        mismatchStreaks.remove(playerId);
    }

    /**
     * Returns the current consecutive mismatch counter for a player (0 when
     * none is recorded). Package-private for unit tests.
     */
    static int mismatchStreak(UUID playerId) {
        return mismatchStreaks.getOrDefault(playerId, 0);
    }

    /**
     * Clears the anti-cheat state for the given player on disconnect.
     *
     * @param playerId the player uuid to clear; must not be {@code null}
     */
    public static void clearPlayer(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        mismatchStreaks.remove(playerId);
    }

    /** Clears all anti-cheat state (test support). */
    static void clearAllForTests() {
        mismatchStreaks.clear();
    }
}
