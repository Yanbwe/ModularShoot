package org.yanbwe.modularshoot.shooting;

import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * Pure shoot-request validation.
 *
 * <p>Decides whether a {@code ShootC2SPacket} may proceed using only a plain
 * snapshot of the request facts ({@link Request}); it never touches the
 * network stack, a {@code ServerPlayer}, registries, attributes or mutable
 * game state. {@link ShootPacketHandler} gathers the facts, calls
 * {@link #validate(Request)} and only then lets the shooting engine build the
 * shot plan and commit the fire-rate cooldown.</p>
 *
 * <p><b>Check order</b> (first failure wins, matching the historic pipeline):
 * container open → main hand is a gun → gun data present → modifier version
 * matches → player alive → not spectator → fire rate valid → fire-rate
 * cooldown elapsed.</p>
 */
public final class ShootRequestValidator {

    private ShootRequestValidator() {
    }

    /** Stable rejection reasons; also used as the per-player rate-limit key suffix. */
    public enum RejectReason {
        /** The player has a container (inventory, chest, ...) open. */
        CONTAINER_OPEN,
        /** The main-hand item is not a framework gun. */
        NOT_HOLDING_GUN,
        /** The main-hand gun carries no {@code gun_data} component. */
        MISSING_GUN_DATA,
        /** The packet's modifier version differs from the server's gun data. */
        MODIFIER_VERSION_MISMATCH,
        /** The player is dead or dying. */
        PLAYER_NOT_ALIVE,
        /** The player is in spectator mode. */
        SPECTATOR,
        /** The effective fire rate is not a finite positive number. */
        INVALID_FIRE_RATE,
        /** The fire-rate interval since the last committed shot has not elapsed. */
        COOLDOWN
    }

    /**
     * Immutable snapshot of everything the validator needs.
     *
     * @param containerOpen         whether the player currently has a container open
     * @param mainHandIsGun         whether the main-hand stack is a framework gun
     * @param hasGunData            whether that gun carries a {@code gun_data} component
     * @param packetModifierVersion the modifier version carried by the packet
     * @param serverModifierVersion the modifier version in the server's gun data
     * @param fireRate              the effective fire rate in shots per second
     * @param currentTick           the current server tick counter
     * @param lastShootTick         the last committed shoot tick for this player and
     *                              gun, or {@code null} when it never fired
     * @param alive                 whether the player is alive
     * @param spectator             whether the player is a spectator
     */
    public record Request(
            boolean containerOpen,
            boolean mainHandIsGun,
            boolean hasGunData,
            int packetModifierVersion,
            int serverModifierVersion,
            double fireRate,
            int currentTick,
            @Nullable Integer lastShootTick,
            boolean alive,
            boolean spectator) {
    }

    /**
     * Result of a validation.
     *
     * @param allowed       whether the request passed every check
     * @param reason        the first failed check, or {@code null} when allowed
     * @param intervalTicks the fire-rate interval in ticks for {@code fireRate}
     *                      ({@link FireRateMath#NEVER} for invalid rates)
     */
    public record Verdict(boolean allowed, @Nullable RejectReason reason, int intervalTicks) {

        /** Returns {@code true} when the request was rejected. */
        public boolean rejected() {
            return !allowed;
        }
    }

    /**
     * Validates one shoot request without side effects.
     *
     * @param request the request facts; must not be {@code null}
     * @return the verdict; never {@code null}
     */
    public static Verdict validate(Request request) {
        Objects.requireNonNull(request, "request");
        int interval = FireRateMath.computeInterval(request.fireRate());
        RejectReason reason = firstFailure(request);
        return reason == null
                ? new Verdict(true, null, interval)
                : new Verdict(false, reason, interval);
    }

    private static @Nullable RejectReason firstFailure(Request r) {
        if (r.containerOpen()) {
            return RejectReason.CONTAINER_OPEN;
        }
        if (!r.mainHandIsGun()) {
            return RejectReason.NOT_HOLDING_GUN;
        }
        if (!r.hasGunData()) {
            return RejectReason.MISSING_GUN_DATA;
        }
        if (r.packetModifierVersion() != r.serverModifierVersion()) {
            return RejectReason.MODIFIER_VERSION_MISMATCH;
        }
        if (!r.alive()) {
            return RejectReason.PLAYER_NOT_ALIVE;
        }
        if (r.spectator()) {
            return RejectReason.SPECTATOR;
        }
        if (!FireRateMath.isValidFireRate(r.fireRate())) {
            return RejectReason.INVALID_FIRE_RATE;
        }
        if (!FireRateController.isReady(r.currentTick(), r.lastShootTick(), r.fireRate())) {
            return RejectReason.COOLDOWN;
        }
        return null;
    }
}
