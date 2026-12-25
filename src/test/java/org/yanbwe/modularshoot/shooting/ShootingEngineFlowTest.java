package org.yanbwe.modularshoot.shooting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.variant.VariantContributionSink;
import org.yanbwe.modularshoot.variant.VariantContributor;
import org.yanbwe.modularshoot.variant.VariantContributorRegistry;
import org.yanbwe.modularshoot.variant.VariantPoolService;

/**
 * Engine-level tests for the plan/commit stage of one shot
 * ({@link ShootingEnginePlan}, the seam extracted from
 * {@link ShootingEngine#fire}).
 *
 * <p>The scripted stage double records every callback in order and drives the
 * real {@link FireRateController} and the real post-action guard, so the
 * rollback and ordering rules are exercised through the same code the server
 * runs. Contributor isolation is checked against the real
 * {@link VariantContributorRegistry} and {@link VariantPoolService}.</p>
 */
class ShootingEngineFlowTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:flow_test_gun");
    private static final ResourceLocation VARIANT_A = ResourceLocation.parse("modularshoot:flow_test_variant_a");
    private static final UUID PLAYER_ID = UUID.fromString("8d0c5f0e-4a4e-4f0e-9f7a-2b1c3d4e5f60");

    @BeforeEach
    void resetState() {
        FireRateController.clearPlayer(PLAYER_ID);
        clearContributors();
        RateLimitedLogger.resetForTests();
    }

    @AfterEach
    void cleanUp() {
        FireRateController.clearPlayer(PLAYER_ID);
        clearContributors();
    }

    /** {@code VariantContributorRegistry.clear()} is package-private (test isolation hook). */
    private static void clearContributors() {
        try {
            java.lang.reflect.Method clear = VariantContributorRegistry.class.getDeclaredMethod("clear");
            clear.setAccessible(true);
            clear.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot clear variant contributors", e);
        }
    }

    // --- (1) contributor isolation ------------------------------------------

    @Test
    void throwingContributorIsIsolatedAndUndeclaredPoolStillFiresNormalBullet() {
        RegistrationHandle throwing = VariantContributorRegistry.register(new ThrowingContributor());
        RegistrationHandle nulls = VariantContributorRegistry.register(sink -> {
            sink.add(null, null);
            sink.add(VARIANT_A, null);
            sink.add(null, new AttributeModifier(VARIANT_A, 1.0, AttributeModifier.Operation.ADD_VALUE));
        });
        try {
            assertTrue(VariantContributorRegistry.collect().isEmpty(),
                    "a throwing contributor contributes nothing and null entries are ignored");

            VariantPoolService.PoolBuild pool = VariantPoolService.buildPool(null, gunWithVariants(Map.of()), gunData());
            assertTrue(pool.normalFallback(), "a gun without declared variants keeps its normal-bullet fallback");
            assertTrue(pool.candidates().isEmpty(), "no variant candidate survived from the failed contributors");
            assertTrue(pool.total() > 0.0, "the fallback weight keeps the pool rollable");

            RandomSource random = RandomSource.create(424242L);
            for (int i = 0; i < 200; i++) {
                Optional<ResourceLocation> rolled = VariantPoolService.rollFromPool(pool, random);
                assertTrue(rolled.isEmpty(), "every roll lands on the normal-bullet fallback, sample " + i);
            }
            assertFalse(RateLimitedLogger.record("variant_contributor:" + ThrowingContributor.class.getName(),
                            System.currentTimeMillis()).log(),
                    "the isolated contributor failure was logged through the rate-limited logger");
        } finally {
            throwing.unregister();
            nulls.unregister();
        }
    }

    // --- (2) pool build failure ---------------------------------------------

    @Test
    void poolBuildFailureLeavesLastShootTickUnchanged() {
        ScriptedPlan first = new ScriptedPlan();
        first.commitTick = 100;
        assertEquals(ShootingEnginePlan.Outcome.FIRED, first.run("shoot_plan:test", "pool failed"));
        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID));

        ScriptedPlan failing = new ScriptedPlan();
        failing.commitTick = 200;
        failing.poolFailure = new IllegalStateException("deliberate pool build failure");
        assertEquals(ShootingEnginePlan.Outcome.PLAN_FAILED, failing.run("shoot_plan:test", "pool failed"));

        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID),
                "a failed pool build must not consume the cooldown");
        assertEquals(List.of("predicates", "prepare", "buildPool"), failing.calls,
                "nothing after the pool build runs");
        assertFalse(failing.calls.contains("postActions"), "no post action runs for an aborted shot");
    }

    // --- (3) predicate denial and cancelled pre-shot event -------------------

    @Test
    void predicateDenialConsumesNoCooldownAndRunsNoPostActions() {
        ScriptedPlan first = new ScriptedPlan();
        first.commitTick = 100;
        first.run("shoot_plan:test", "pool failed");
        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID));

        ScriptedPlan denied = new ScriptedPlan();
        denied.commitTick = 300;
        denied.decision = ShootDecision.deny("no ammo");
        assertEquals(ShootingEnginePlan.Outcome.PREDICATE_DENIED, denied.run("shoot_plan:test", "pool failed"));

        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID),
                "a predicate denial keeps the previous shot tick");
        assertEquals(List.of("predicates", "denied:no ammo"), denied.calls,
                "a denial reports the reason and stops before the plan is built");
        assertTrue(denied.postActionLog.isEmpty(), "a denied shot runs no post action");
    }

    @Test
    void cancelledPreShootEventRollsBackTheCooldownCommit() {
        ScriptedPlan first = new ScriptedPlan();
        first.commitTick = 100;
        first.run("shoot_plan:test", "pool failed");

        ScriptedPlan cancelled = new ScriptedPlan();
        cancelled.commitTick = 150;
        cancelled.canceled = true;
        assertEquals(ShootingEnginePlan.Outcome.CANCELLED, cancelled.run("shoot_plan:test", "pool failed"));

        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID),
                "a cancelled pre-shot event restores the previous shot tick");
        assertEquals(List.of("predicates", "prepare", "buildPool", "isReady", "commit", "preShootEvent"),
                cancelled.calls, "a cancelled shot registers no pellet and runs no success side effect");
        assertTrue(cancelled.postActionLog.isEmpty(), "a cancelled shot runs no post action");

        FireRateController.clearPlayer(PLAYER_ID);
        ScriptedPlan cancelledFirstEver = new ScriptedPlan();
        cancelledFirstEver.commitTick = 10;
        cancelledFirstEver.canceled = true;
        assertEquals(ShootingEnginePlan.Outcome.CANCELLED,
                cancelledFirstEver.run("shoot_plan:test", "pool failed"));
        assertNull(FireRateController.lastShootTick(PLAYER_ID, GUN_ID),
                "a cancelled first shot leaves no shot tick behind");
    }

    // --- (4) success: ordered post actions, isolated failures -----------------

    @Test
    void successfulShotRunsPostActionsInOrderAndThrowingActionDoesNotAffectLaterActionsOrBullets() {
        List<String> log = new ArrayList<>();
        PostShootAction first = (player, gun, bullets) -> log.add("first:" + bullets.size());
        PostShootAction throwing = new ThrowingPostAction(log);
        PostShootAction last = (player, gun, bullets) -> log.add("last:" + bullets.size());

        ScriptedPlan plan = new ScriptedPlan();
        plan.commitTick = 100;
        plan.decision = ShootDecision.permit(List.of(first, throwing, last));
        plan.records = Arrays.asList((BulletRecord) null, (BulletRecord) null);
        plan.postActionLog = log;

        assertEquals(ShootingEnginePlan.Outcome.FIRED, plan.run("shoot_plan:test", "pool failed"));

        assertEquals(List.of("predicates", "prepare", "buildPool", "isReady", "commit", "preShootEvent",
                "registerPellets", "afterShotFired:2", "postActions:2"), plan.calls,
                "success side effects run after registration and before the post actions");
        assertEquals(List.of("first:2", "throwing:2", "last:2"), log,
                "post actions run in order; the throwing action does not stop the later one");
        assertEquals(2, plan.records.size(), "the bullets registered for this shot are untouched by the failure");
        assertEquals(100, FireRateController.lastShootTick(PLAYER_ID, GUN_ID));
        assertFalse(RateLimitedLogger.record("post_shoot_action:" + ThrowingPostAction.class.getName(),
                        System.currentTimeMillis()).log(),
                "the isolated post action failure was logged through the rate-limited logger");
    }

    // --- additional rollback coverage ---------------------------------------

    @Test
    void notReadyShotCommitsNothing() {
        ScriptedPlan plan = new ScriptedPlan();
        plan.ready = false;
        plan.commitTick = 500;
        assertEquals(ShootingEnginePlan.Outcome.NOT_READY, plan.run("shoot_plan:test", "pool failed"));
        assertNull(FireRateController.lastShootTick(PLAYER_ID, GUN_ID));
        assertEquals(List.of("predicates", "prepare", "buildPool", "isReady"), plan.calls);
    }

    @Test
    void zeroRegisteredBulletsRollBackTheCommitAndSkipSuccessSideEffects() {
        ScriptedPlan plan = new ScriptedPlan();
        plan.commitTick = 500;
        plan.records = List.of();
        assertEquals(ShootingEnginePlan.Outcome.NO_BULLETS, plan.run("shoot_plan:test", "pool failed"));
        assertNull(FireRateController.lastShootTick(PLAYER_ID, GUN_ID),
                "a budget rejection rolls the cooldown commit back");
        assertEquals(List.of("predicates", "prepare", "buildPool", "isReady", "commit", "preShootEvent",
                "registerPellets"), plan.calls);
        assertTrue(plan.postActionLog.isEmpty());
    }

    // --- helpers -------------------------------------------------------------

    /** Contributor with a stable class name (the log key contains the class name). */
    private static final class ThrowingContributor implements VariantContributor {
        @Override
        public void contribute(VariantContributionSink sink) {
            throw new IllegalStateException("deliberate contributor failure");
        }
    }

    /** Post action with a stable class name; records its turn and throws. */
    private static final class ThrowingPostAction implements PostShootAction {
        private final List<String> log;

        ThrowingPostAction(List<String> log) {
            this.log = log;
        }

        @Override
        public void execute(net.minecraft.world.entity.player.Player player,
                            net.minecraft.world.item.ItemStack gun,
                            List<BulletHandle> firedBullets) {
            log.add("throwing:" + firedBullets.size());
            throw new IllegalStateException("deliberate post action failure");
        }
    }

    private static GunDefinition gunWithVariants(Map<ResourceLocation, Double> variants) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.parse("modularshoot:flow_test_texture"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty(),
                variants,
                Map.of(),
                Optional.empty());
    }

    private static GunData gunData() {
        return new GunData(GUN_ID, UUID.randomUUID(), List.of(), 0, new CompoundTag());
    }

    /** Programmable stage double: records every callback in order. */
    private static final class ScriptedPlan extends ShootingEnginePlan {
        final List<String> calls = new ArrayList<>();
        List<String> postActionLog = new ArrayList<>();
        ShootDecision decision = ShootDecision.ALLOW;
        boolean ready = true;
        boolean canceled;
        List<BulletRecord> records = Arrays.asList((BulletRecord) null);
        RuntimeException poolFailure;
        int commitTick;

        @Override
        protected ShootDecision evaluatePredicates() {
            calls.add("predicates");
            return decision;
        }

        @Override
        protected void onPredicateDenied(String reason) {
            calls.add("denied:" + reason);
        }

        @Override
        protected void prepareShot() {
            calls.add("prepare");
        }

        @Override
        protected VariantPoolService.PoolBuild buildPool() {
            calls.add("buildPool");
            if (poolFailure != null) {
                throw poolFailure;
            }
            return new VariantPoolService.PoolBuild(List.of(), 1.0, true);
        }

        @Override
        protected boolean isReady() {
            calls.add("isReady");
            currentTick = commitTick;
            return ready;
        }

        @Override
        protected FireRateController.CommitToken commit() {
            calls.add("commit");
            return FireRateController.commit(PLAYER_ID, GUN_ID, currentTick);
        }

        @Override
        protected boolean postPreShootEvent() {
            calls.add("preShootEvent");
            return canceled;
        }

        @Override
        protected List<BulletRecord> registerPellets(VariantPoolService.PoolBuild pool) {
            calls.add("registerPellets");
            return records;
        }

        @Override
        protected void afterShotFired(List<BulletRecord> records) {
            calls.add("afterShotFired:" + records.size());
        }

        @Override
        protected void runPostActions(List<BulletRecord> records) {
            calls.add("postActions:" + records.size());
            List<BulletHandle> handles = new ArrayList<>();
            for (BulletRecord record : records) {
                handles.add(record);
            }
            ShootingEnginePlan.runActions(decision.postActions(), action -> action.execute(null, null, handles));
        }
    }
}
