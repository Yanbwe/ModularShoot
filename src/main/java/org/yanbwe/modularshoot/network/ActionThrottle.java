package org.yanbwe.modularshoot.network;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;

/**
 * Server-side per-player throttle for {@link ActionC2SPacket}.
 *
 * <p>The client may send the action packet repeatedly (for example while a key
 * is held or a packet is retried); the server accepts at most one action per
 * player per tick and enforces a minimum interval between accepted actions
 * ({@link ModularShootCommonConfig#getActionMinIntervalTicks()}, default 2
 * ticks). Throttled packets are dropped before {@code ActionEvent} is posted;
 * a rate-limited WARN records the rejection.</p>
 *
 * <p>The throttle is stateful per player: it remembers the server tick of the
 * last accepted action. Entries are dropped on logout.</p>
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class ActionThrottle {

    private static final ActionThrottle INSTANCE = new ActionThrottle();

    /** Last server tick at which an action was accepted, per player. */
    private final Map<UUID, Integer> lastAcceptedTick = new HashMap<>();

    ActionThrottle() {
    }

    /**
     * {@return the shared server-side throttle instance}
     */
    public static ActionThrottle getInstance() {
        return INSTANCE;
    }

    /**
     * Outcome of one throttle check.
     */
    public enum Decision {
        /** The action is accepted; the caller posts {@code ActionEvent}. */
        ACCEPT,
        /** Another action of the same player was already accepted in this tick. */
        DUPLICATE_TICK,
        /** The previous accepted action is closer than the minimum interval. */
        TOO_SOON
    }

    /**
     * Checks whether an action from the given player at the given server tick
     * is accepted and, when accepted, records the tick.
     *
     * <p>Pure bookkeeping: no network or event side effects, so the contract
     * can be unit tested without a server.</p>
     *
     * @param playerUuid      the acting player's UUID
     * @param currentTick     the server tick count
     * @param minIntervalTicks minimum ticks between accepted actions (>= 1)
     * @return {@link Decision#ACCEPT} when the action should be posted,
     *         {@link Decision#DUPLICATE_TICK} for a second action in the same
     *         tick, or {@link Decision#TOO_SOON} when the interval is shorter
     *         than {@code minIntervalTicks}
     */
    public Decision tryAccept(UUID playerUuid, int currentTick, int minIntervalTicks) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        int interval = Math.max(1, minIntervalTicks);
        Integer last = lastAcceptedTick.get(playerUuid);
        if (last != null) {
            long elapsed = (long) currentTick - (long) last;
            if (elapsed <= 0L) {
                return Decision.DUPLICATE_TICK;
            }
            if (elapsed < interval) {
                return Decision.TOO_SOON;
            }
        }
        lastAcceptedTick.put(playerUuid, currentTick);
        return Decision.ACCEPT;
    }

    /**
     * Drops the throttle state of the given player.
     *
     * @param playerUuid the player UUID
     */
    public void clearPlayer(UUID playerUuid) {
        lastAcceptedTick.remove(playerUuid);
    }

    /**
     * Drops all throttle state (tests, server shutdown).
     */
    public void clear() {
        lastAcceptedTick.clear();
    }

    /**
     * Returns the last tick at which an action of the given player was
     * accepted, or {@code null} when none was accepted since login.
     *
     * @param playerUuid the player UUID
     * @return the last accepted server tick or {@code null}
     */
    public Integer lastAcceptedTick(UUID playerUuid) {
        return lastAcceptedTick.get(playerUuid);
    }

    /**
     * Drops the leaving player's throttle state.
     *
     * @param event the logout event
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        INSTANCE.clearPlayer(event.getEntity().getUUID());
    }
}
