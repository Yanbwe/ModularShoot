package org.yanbwe.modularshoot.shooting;

/**
 * Shared fire-rate interval maths.
 *
 * <p>Single source of truth for converting the {@code fire_rate} attribute
 * value (shots per second) into a minimum tick interval between two shots.
 * The server-authoritative {@link FireRateController} and the client-side
 * {@code org.yanbwe.modularshoot.client.ClientFireRatePredictor} both delegate
 * to {@link #computeInterval(double)} so the visual cadence predicted on the
 * client always matches the actual cadence the server enforces, with exactly
 * one formula to maintain.</p>
 *
 * <p>Only finite, strictly positive values are valid fire rates. Such values
 * are accepted at definition load time and are the only ones that can ever
 * release a shot at runtime; every other value (zero, negative, NaN, either
 * infinity) is invalid and maps to {@link #NEVER} so a gun with such a value
 * never fires.</p>
 */
public final class FireRateMath {

    /** Vanilla tick rate (ticks per second), used to convert shots/s into a tick interval. */
    public static final int TICKS_PER_SECOND = 20;

    /** Interval returned for invalid fire rates and for rates slower than one shot per {@code Integer.MAX_VALUE} ticks. */
    public static final int NEVER = Integer.MAX_VALUE;

    private FireRateMath() {
    }

    /**
     * Returns whether {@code fireRate} is a valid fire-rate value: finite and
     * strictly positive. {@code 5e-9} and {@code 1e-9} are valid (they are
     * simply extremely slow); {@code 0}, negative values, {@code NaN} and both
     * infinities are not.
     *
     * @param fireRate the fire-rate value in shots per second
     * @return {@code true} when the value is finite and {@code > 0}
     */
    public static boolean isValidFireRate(double fireRate) {
        return Double.isFinite(fireRate) && fireRate > 0.0;
    }

    /**
     * Computes the minimum interval in ticks between two shots:
     * {@code clamp(ceil(20.0 / fireRate), 1, Integer.MAX_VALUE)}.
     *
     * <p>The division and ceiling happen in {@code double}/{@code long} before
     * the clamp, so a tiny valid rate such as {@code 5e-9} yields
     * {@link #NEVER} ({@code Integer.MAX_VALUE}) instead of wrapping around to
     * a one-tick interval. Very high rates (for example {@code 1024}) yield
     * the minimum interval of one tick. Invalid values also map to
     * {@link #NEVER}; callers must additionally check
     * {@link #isValidFireRate(double)} to distinguish "never fires" from a
     * legitimate but astronomically slow rate.</p>
     *
     * @param fireRate the fire-rate attribute value (shots per second)
     * @return the minimum number of ticks between two shots, at least {@code 1}
     */
    public static int computeInterval(double fireRate) {
        if (!isValidFireRate(fireRate)) {
            return NEVER;
        }
        double raw = TICKS_PER_SECOND / fireRate;
        long ticks = (long) Math.ceil(raw);
        if (ticks < 1L) {
            ticks = 1L;
        }
        if (ticks > NEVER) {
            ticks = NEVER;
        }
        return (int) ticks;
    }
}
