package org.yanbwe.modularshoot.client.hit;

import org.yanbwe.modularshoot.network.BulletHitS2CPacket.HitType;

/**
 * Short-lived crosshair hit marker state (client only, no rendering).
 *
 * <p>One marker is shown at a time: a newer hit replaces the previous one.
 * The marker lives for {@link #DURATION_NANOS} and fades out linearly in its
 * alpha channel. Colour encodes the result: a killing blow is red, an
 * ordinary entity hit is white, and a block hit is grey. Time is passed in by
 * the caller so the state machine is deterministic and testable without a
 * running client.</p>
 */
public final class HitMarkerState {

    /** How long a marker stays visible. */
    public static final long DURATION_NANOS = 350_000_000L;

    /** Ordinary entity hit. */
    public static final int COLOR_HIT = 0xFFFFFFFF;

    /** Lethal entity hit. */
    public static final int COLOR_KILL = 0xFFFF3B30;

    /** Block hit. */
    public static final int COLOR_BLOCK = 0xFFAAB2BD;

    private static final HitMarkerState SHARED = new HitMarkerState();

    private boolean active;
    private long startedAt;
    private long expiresAt;
    private int color;

    /** Returns the state instance used by the client hit pipeline and overlay. */
    public static HitMarkerState shared() {
        return SHARED;
    }

    /**
     * Shows a marker for one hit, replacing any marker already on screen.
     *
     * @param hitType   kind of hit
     * @param kill      whether the hit killed its target
     * @param nowNanos  monotonic timestamp in nanoseconds
     */
    public void trigger(HitType hitType, boolean kill, long nowNanos) {
        this.color = colorFor(hitType, kill);
        this.startedAt = nowNanos;
        this.expiresAt = nowNanos + DURATION_NANOS;
        this.active = true;
    }

    /**
     * Maps a hit to the marker colour.
     *
     * @param hitType kind of hit
     * @param kill    whether the hit killed its target
     * @return opaque ARGB colour
     */
    public static int colorFor(HitType hitType, boolean kill) {
        if (hitType == HitType.BLOCK) {
            return COLOR_BLOCK;
        }
        return kill ? COLOR_KILL : COLOR_HIT;
    }

    /**
     * @param nowNanos monotonic timestamp in nanoseconds
     * @return whether a marker should be drawn at this instant
     */
    public boolean isActive(long nowNanos) {
        return active && nowNanos >= startedAt && nowNanos < expiresAt;
    }

    /**
     * Returns the marker colour with its alpha faded by elapsed time.
     *
     * @param nowNanos monotonic timestamp in nanoseconds
     * @return ARGB colour, or {@code 0} (fully transparent) when inactive
     */
    public int argb(long nowNanos) {
        if (!isActive(nowNanos)) {
            return 0;
        }
        float remaining = (expiresAt - nowNanos) / (float) DURATION_NANOS;
        int alpha = Math.round(Math.max(0.0F, Math.min(1.0F, remaining)) * ((color >>> 24) & 0xFF));
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** Hides the marker immediately. */
    public void clear() {
        active = false;
    }
}
