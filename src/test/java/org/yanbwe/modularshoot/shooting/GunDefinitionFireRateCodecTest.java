package org.yanbwe.modularshoot.shooting;

import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WP-03 / R4: {@link GunDefinition} rejects a non-finite or non-positive
 * {@code fire_rate} stat at decode time instead of admitting a definition that
 * would later be truncated to a one-tick interval.
 */
class GunDefinitionFireRateCodecTest {

    private static final String FIRE_RATE = "modularshoot:fire_rate";

    private static DataResult<GunDefinition> decode(Object fireRate) {
        JsonObject stats = new JsonObject();
        stats.addProperty(FIRE_RATE, (Number) fireRate);
        JsonObject gun = new JsonObject();
        gun.addProperty("texture", "modularshoot:tex");
        gun.add("stats", stats);
        return GunDefinition.CODEC.parse(JsonOps.INSTANCE, gun);
    }

    @Test
    void validTinyFireRateIsAcceptedAndPreserved() {
        GunDefinition gun = decode(5e-9).getOrThrow(msg -> new AssertionError("5e-9 must be a valid fire rate: " + msg));
        assertEquals(5e-9, gun.stats().get(net.minecraft.resources.ResourceLocation.parse(FIRE_RATE)), 0.0,
                "the tiny rate is preserved, not clamped or rounded");
        GunDefinition slower = decode(1e-9).getOrThrow(msg -> new AssertionError("1e-9 must be valid: " + msg));
        assertEquals(1e-9, slower.stats().values().iterator().next(), 0.0);
    }

    @Test
    void normalFireRateIsAccepted() {
        GunDefinition gun = decode(4.0).getOrThrow(msg -> new AssertionError("4.0 must be valid: " + msg));
        assertEquals(4.0, gun.stats().values().iterator().next(), 0.0);
    }

    @Test
    void missingFireRateUsesEmptyStats() {
        GunDefinition gun = GunDefinition.CODEC.parse(JsonOps.INSTANCE,
                        new com.google.gson.JsonParser().parse("{\"texture\":\"modularshoot:tex\"}"))
                .getOrThrow(msg -> new AssertionError("no stats is valid: " + msg));
        assertTrue(gun.stats().isEmpty());
    }

    @Test
    void zeroFireRateIsRejected() {
        assertRejected(0.0);
    }

    @Test
    void negativeZeroFireRateIsRejected() {
        assertRejected(-0.0);
    }

    @Test
    void negativeFireRateIsRejected() {
        assertRejected(-1.0);
    }

    @Test
    void nanFireRateIsRejected() {
        assertRejected(Double.NaN);
    }

    @Test
    void positiveInfinityFireRateIsRejected() {
        assertRejected(Double.POSITIVE_INFINITY);
    }

    @Test
    void negativeInfinityFireRateIsRejected() {
        assertRejected(Double.NEGATIVE_INFINITY);
    }

    @Test
    void otherInvalidStatsAreStillDecodedAndLeftToRuntimeClamping() {
        // Only fire_rate is decode-validated; other stats keep their previous
        // lenient behaviour (runtime clamps them where needed).
        JsonObject stats = new JsonObject();
        stats.addProperty("modularshoot:test_other_stat", -3.5);
        JsonObject gun = new JsonObject();
        gun.addProperty("texture", "modularshoot:tex");
        gun.add("stats", stats);
        GunDefinition decoded = GunDefinition.CODEC.parse(JsonOps.INSTANCE, gun)
                .getOrThrow(msg -> new AssertionError("other stats stay lenient: " + msg));
        assertEquals(-3.5, decoded.stats().values().iterator().next(), 0.0);
    }

    private static void assertRejected(double fireRate) {
        DataResult<GunDefinition> result = decode(fireRate);
        assertTrue(result.error().isPresent(), "fire_rate=" + fireRate + " must fail to decode");
        String message = result.error().get().message();
        assertTrue(message.contains("stats.fire_rate"), "error is field-specific: " + message);
        assertFalse(result.result().isPresent());
    }
}
