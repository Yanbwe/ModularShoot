package org.yanbwe.modularshoot.gametest;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.shooting.FireRateController;
import org.yanbwe.modularshoot.shooting.FireRateMath;
import org.yanbwe.modularshoot.shooting.ShootRequestValidator;

/**
 * WP-03 runtime smoke tests for the shooting pipeline: fire-rate maths and
 * cooldown commit/rollback, the pure shoot-request validator and the
 * extension-callback isolation boundary. All state used here is either pure
 * or keyed by a random UUID and cleared again, so the tests do not depend on
 * players being online.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class ShootingGameTests {

    @GameTest(template = "empty")
    public void fireRateMathHandlesSubTickRatesAndInvalidValues(GameTestHelper helper) {
        helper.assertTrue(FireRateMath.isValidFireRate(5e-9), "5e-9 is a valid finite positive fire rate");
        helper.assertTrue(FireRateMath.isValidFireRate(1e-9), "1e-9 is a valid finite positive fire rate");
        helper.assertTrue(!FireRateMath.isValidFireRate(0.0), "zero fire rate is invalid");
        helper.assertTrue(!FireRateMath.isValidFireRate(Double.NaN), "NaN fire rate is invalid");
        helper.assertTrue(!FireRateMath.isValidFireRate(Double.POSITIVE_INFINITY), "infinite fire rate is invalid");
        helper.assertTrue(FireRateMath.computeInterval(5e-9) == FireRateMath.NEVER,
                "an astronomically slow rate must clamp to NEVER instead of wrapping");
        helper.assertTrue(FireRateMath.computeInterval(1024.0) == 1,
                "an extreme but valid rate must not be truncated above one tick");
        helper.assertTrue(FireRateMath.computeInterval(10.0) == 2, "10 shots/s is a 2 tick interval");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void fireRateControllerCommitAndRollbackAreAtomic(GameTestHelper helper) {
        UUID playerId = UUID.randomUUID();
        ResourceLocation gunId = ResourceLocation.parse("modularshoot:gametest_fire_rate");
        try {
            helper.assertTrue(FireRateController.isReady(1000, null, 4.0), "first shot is ready");
            FireRateController.CommitToken token = FireRateController.commit(playerId, gunId, 1000);
            Integer recorded = FireRateController.lastShootTick(playerId, gunId);
            helper.assertTrue(recorded != null && recorded == 1000, "commit records the shot tick, got " + recorded);
            helper.assertTrue(!FireRateController.isReady(1004, recorded, 4.0), "4 shots/s needs a 5 tick interval");
            helper.assertTrue(FireRateController.isReady(1005, recorded, 4.0), "the shot is ready again at tick 1005");
            FireRateController.rollback(token);
            helper.assertTrue(FireRateController.lastShootTick(playerId, gunId) == null,
                    "rollback of a first shot clears the cooldown again");
            FireRateController.CommitToken second = FireRateController.commit(playerId, gunId, 2000);
            FireRateController.CommitToken later = FireRateController.commit(playerId, gunId, 2001);
            FireRateController.rollback(later);
            Integer restored = FireRateController.lastShootTick(playerId, gunId);
            helper.assertTrue(restored != null && restored == 2000,
                    "rolling back a later commit restores the previous tick, got " + restored);
            FireRateController.rollback(second);
            helper.assertTrue(FireRateController.lastShootTick(playerId, gunId) == null,
                    "rolling back the first commit clears the entry");
        } finally {
            FireRateController.clearPlayer(playerId);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void shootRequestValidatorRejectsStaleAndInvalidRequests(GameTestHelper helper) {
        ShootRequestValidator.Request valid = new ShootRequestValidator.Request(
                false, true, true, 3, 3, 10.0, 100, null, true, false);
        ShootRequestValidator.Verdict ok = ShootRequestValidator.validate(valid);
        helper.assertTrue(ok.allowed() && ok.reason() == null && ok.intervalTicks() == 2,
                "a valid request is allowed with the 2 tick interval of fire_rate 10");
        ShootRequestValidator.Verdict stale = ShootRequestValidator.validate(new ShootRequestValidator.Request(
                false, true, true, 2, 3, 10.0, 100, null, true, false));
        helper.assertTrue(stale.reason() == ShootRequestValidator.RejectReason.MODIFIER_VERSION_MISMATCH,
                "a stale modifier version is rejected, got " + stale.reason());
        ShootRequestValidator.Verdict nan = ShootRequestValidator.validate(new ShootRequestValidator.Request(
                false, true, true, 3, 3, Double.NaN, 100, null, true, false));
        helper.assertTrue(nan.reason() == ShootRequestValidator.RejectReason.INVALID_FIRE_RATE,
                "a non-finite fire rate is rejected, got " + nan.reason());
        ShootRequestValidator.Verdict cooling = ShootRequestValidator.validate(new ShootRequestValidator.Request(
                false, true, true, 3, 3, 10.0, 101, 100, true, false));
        helper.assertTrue(cooling.reason() == ShootRequestValidator.RejectReason.COOLDOWN,
                "a shot inside the cooldown is rejected, got " + cooling.reason());
        ShootRequestValidator.Verdict dead = ShootRequestValidator.validate(new ShootRequestValidator.Request(
                false, true, true, 3, 3, 10.0, 100, null, false, false));
        helper.assertTrue(dead.reason() == ShootRequestValidator.RejectReason.PLAYER_NOT_ALIVE,
                "a dead player is rejected, got " + dead.reason());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void extensionInvokerIsolatesFailuresAndPropagatesErrors(GameTestHelper helper) {
        boolean ran = ExtensionInvoker.run("gametest:t10", () -> {
            throw new IllegalStateException("deliberate GameTest failure");
        });
        helper.assertTrue(!ran, "a throwing callback reports failure");
        boolean ok = ExtensionInvoker.run("gametest:t10", () -> {
        });
        helper.assertTrue(ok, "a normal callback reports success");
        String value = ExtensionInvoker.invoke("gametest:t10", () -> null, "fallback");
        helper.assertTrue("fallback".equals(value), "a null callback result falls back, got " + value);
        String real = ExtensionInvoker.invoke("gametest:t10", () -> "value", "fallback");
        helper.assertTrue("value".equals(real), "a non-null callback result is returned, got " + real);
        boolean errorPropagated = false;
        try {
            ExtensionInvoker.run("gametest:t10", () -> {
                throw new AssertionError("deliberate Error");
            });
        } catch (AssertionError expected) {
            errorPropagated = true;
        }
        helper.assertTrue(errorPropagated, "Errors must not be swallowed by the extension boundary");
        helper.succeed();
    }
}
