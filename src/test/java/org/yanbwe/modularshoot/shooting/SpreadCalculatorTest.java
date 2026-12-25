package org.yanbwe.modularshoot.shooting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * {@link SpreadCalculator} 纯函数测试：零扩散不消耗随机数、同种子可复现、
 * 偏航/俯仰单轴边界、椭圆包络（偏航角与俯仰角分别不超过各自精度）及
 * 极端精度下仍为单位向量。
 */
class SpreadCalculatorTest {

    private static final Vec3 LOOK = new Vec3(0.0, 0.0, 1.0);

    @Test
    void zeroSpreadReturnsOriginalVectorAndConsumesNoRandomness() {
        RandomSource used = RandomSource.create(7L);
        RandomSource untouched = RandomSource.create(7L);
        Vec3 result = SpreadCalculator.applySpread(LOOK, 0.0, 0.0, used);
        assertSame(LOOK, result);
        assertEquals(untouched.nextInt(), used.nextInt(), "random stream is still at the same position");
    }

    @Test
    void sameSeedProducesIdenticalDirection() {
        Vec3 first = SpreadCalculator.applySpread(LOOK, 30.0, 20.0, RandomSource.create(1234L));
        Vec3 second = SpreadCalculator.applySpread(LOOK, 30.0, 20.0, RandomSource.create(1234L));
        assertEquals(first, second);
    }

    @Test
    void differentSeedsProduceDifferentDirection() {
        Vec3 first = SpreadCalculator.applySpread(LOOK, 30.0, 20.0, RandomSource.create(1L));
        Vec3 second = SpreadCalculator.applySpread(LOOK, 30.0, 20.0, RandomSource.create(2L));
        assertFalse(first.equals(second));
    }

    @Test
    void yawOnlyDeflectsHorizontallyAndKeepsPitch() {
        Vec3 result = SpreadCalculator.applySpread(LOOK, 30.0, 0.0, RandomSource.create(42L));
        assertEquals(0.0, result.y, 1e-12);
        assertTrue(Math.abs(result.x) > 1e-6, "yaw accuracy must actually deflect");
        assertEquals(1.0, result.length(), 1e-3, "float rotation keeps unit length within 0.1%");
        double yawDeg = Math.toDegrees(Math.atan2(result.x, result.z));
        assertTrue(Math.abs(yawDeg) <= 30.0 + 1e-2, "yaw deflection stays inside the requested cone: " + yawDeg);
    }

    @Test
    void pitchOnlyDeflectsVerticallyAndKeepsYaw() {
        Vec3 result = SpreadCalculator.applySpread(LOOK, 0.0, 20.0, RandomSource.create(42L));
        assertEquals(0.0, result.x, 1e-12);
        assertTrue(Math.abs(result.y) > 1e-6, "pitch accuracy must actually deflect");
        assertEquals(1.0, result.length(), 1e-3, "float rotation keeps unit length within 0.1%");
        double pitchDeg = Math.toDegrees(Math.asin(-result.y));
        assertTrue(Math.abs(pitchDeg) <= 20.0 + 1e-2, "pitch deflection stays inside the requested cone: " + pitchDeg);
    }

    @Test
    void ellipticalEnvelopeBoundsBothAxesAcrossManySamples() {
        for (int seed = 0; seed < 200; seed++) {
            Vec3 result = SpreadCalculator.applySpread(LOOK, 30.0, 20.0, RandomSource.create(seed));
            assertEquals(1.0, result.length(), 1e-3, "rotation keeps length within float precision (seed " + seed + ")");
            double yawDeg = Math.toDegrees(Math.atan2(result.x, result.z));
            double pitchDeg = Math.toDegrees(Math.asin(-result.y));
            assertTrue(Math.abs(yawDeg) <= 30.0 + 1e-2, "yaw bound at seed " + seed + ": " + yawDeg);
            assertTrue(Math.abs(pitchDeg) <= 20.0 + 1e-2, "pitch bound at seed " + seed + ": " + pitchDeg);
        }
    }

    @Test
    void extremeAccuracyStillProducesFiniteUnitDirection() {
        for (double accuracy : new double[] { 90.0, 180.0, 360.0 }) {
            Vec3 result = SpreadCalculator.applySpread(LOOK, accuracy, accuracy, RandomSource.create(99L));
            assertTrue(Double.isFinite(result.x) && Double.isFinite(result.y) && Double.isFinite(result.z));
            assertEquals(1.0, result.length(), 1e-3, "accuracy " + accuracy + " stays unit length within float precision");
        }
    }

    @Test
    void lookDirectionIsNotMutated() {
        Vec3 look = new Vec3(0.0, 0.0, 1.0);
        SpreadCalculator.applySpread(look, 45.0, 45.0, RandomSource.create(5L));
        assertEquals(new Vec3(0.0, 0.0, 1.0), look);
    }
}
