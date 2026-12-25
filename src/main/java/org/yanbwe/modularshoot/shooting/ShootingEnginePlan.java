package org.yanbwe.modularshoot.shooting;

import java.util.List;
import java.util.function.Consumer;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.variant.VariantPoolService;

/**
 * Plan/commit stage of one shot (射击时序步骤 3-10), extracted from
 * {@link ShootingEngine#fire} so the ordering and rollback rules can be
 * exercised with controlled stages.
 *
 * <p>Ordering contract implemented by {@link #run(String, String)}:</p>
 * <ol>
 *   <li>predicates are evaluated first; a denial reports the reason and ends the
 *       shot before any plan is built, so no cooldown is committed and no post
 *       action runs;</li>
 *   <li>the frozen snapshot is prepared and the variant pool is built; a
 *       {@link RuntimeException} from the pool build is logged and ends the shot
 *       before the cooldown commit, so {@code lastShootTick} is unchanged;</li>
 *   <li>the fire-rate gate is re-checked without writing and only a ready
 *       request commits the tick;</li>
 *   <li>a cancelled pre-shot event rolls the commit back;</li>
 *   <li>pellets are registered; zero registered bullets (budget rejection)
 *       rolls the commit back;</li>
 *   <li>only a shot that produced bullets runs the success side effects
 *       (sound, animation, post-shot event) and then the post actions.</li>
 * </ol>
 *
 * <p>The class is stateless apart from {@link #currentTick}, which a subclass
 * sets in {@link #isReady()} and reads in {@link #commit()}.</p>
 */
public abstract class ShootingEnginePlan {

    /** Terminal outcome of {@link #run(String, String)}. */
    public enum Outcome {
        /** A predicate denied the shot; nothing was committed. */
        PREDICATE_DENIED,
        /** The variant pool build threw; nothing was committed. */
        PLAN_FAILED,
        /** The fire-rate gate was not ready; nothing was committed. */
        NOT_READY,
        /** A pre-shot listener cancelled the shot; the commit was rolled back. */
        CANCELLED,
        /** No bullet survived registration (budget rejection); the commit was rolled back. */
        NO_BULLETS,
        /** The shot fired: side effects and post actions ran. */
        FIRED
    }

    /** Tick of the accepted fire-rate check, set by {@link #isReady()}. */
    protected int currentTick;

    /** Runs the predicates collected from the gun and its plugins. */
    protected abstract ShootDecision evaluatePredicates();

    /** Shows the denial reason to the player. */
    protected abstract void onPredicateDenied(String reason);

    /** Builds the frozen attribute/trait snapshot used by every pellet. */
    protected abstract void prepareShot();

    /**
     * Builds the variant pool. A {@link RuntimeException} aborts the shot before
     * the cooldown commit.
     */
    protected abstract VariantPoolService.PoolBuild buildPool();

    /** Re-checks fire-rate readiness without writing; {@code true} when ready. */
    protected abstract boolean isReady();

    /** Commits the cooldown tick and returns the rollback handle. */
    protected abstract FireRateController.CommitToken commit();

    /** Posts the cancelable pre-shot event; {@code true} when a listener cancelled it. */
    protected abstract boolean postPreShootEvent();

    /** Registers one bullet per pellet; an empty list means every pellet was rejected. */
    protected abstract List<BulletRecord> registerPellets(VariantPoolService.PoolBuild pool);

    /** Success side effects: sound, third-person animation and the post-shot event. */
    protected abstract void afterShotFired(List<BulletRecord> records);

    /** Runs the post actions collected by the predicates, in order. */
    protected abstract void runPostActions(List<BulletRecord> records);

    /**
     * Runs the post actions collected by the predicates, in order.
     *
     * <p>Every action is guarded on its own through
     * {@link ExtensionInvoker#run}: an action that throws is logged (rate-limited)
     * and skipped, later actions still run and the bullets already registered for
     * this shot are untouched.</p>
     *
     * @param postActions actions collected by the predicates, in registration order
     * @param invoker     adapter that invokes one action with the shot context
     */
    public static void runActions(List<PostShootAction> postActions, Consumer<PostShootAction> invoker) {
        for (PostShootAction action : postActions) {
            ExtensionInvoker.run("post_shoot_action:" + action.getClass().getName(),
                    () -> invoker.accept(action));
        }
    }

    /**
     * Runs the plan/commit sequence described in the class documentation.
     *
     * @param warnKey     rate-limited log key for a failed pool build
     * @param warnMessage rate-limited log message for a failed pool build
     * @return the terminal outcome of this shot
     */
    public final Outcome run(String warnKey, String warnMessage) {
        ShootDecision decision = evaluatePredicates();
        if (!decision.allow()) {
            onPredicateDenied(decision.reason());
            return Outcome.PREDICATE_DENIED;
        }
        prepareShot();
        VariantPoolService.PoolBuild pool;
        try {
            pool = buildPool();
        } catch (RuntimeException e) {
            RateLimitedLogger.warn(warnKey, warnMessage, e);
            return Outcome.PLAN_FAILED;
        }
        if (!isReady()) {
            return Outcome.NOT_READY;
        }
        FireRateController.CommitToken token = commit();
        if (postPreShootEvent()) {
            FireRateController.rollback(token);
            return Outcome.CANCELLED;
        }
        List<BulletRecord> records = registerPellets(pool);
        if (records == null || records.isEmpty()) {
            FireRateController.rollback(token);
            return Outcome.NO_BULLETS;
        }
        afterShotFired(records);
        runPostActions(records);
        return Outcome.FIRED;
    }
}
