package org.yanbwe.modularshoot.damage;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.Entity;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;

/**
 * Registry and chain executor for {@link DamageHandler}s.
 *
 * <p>Provides the extension point where third-party mods register global
 * damage post-processors that run <b>before</b> a bullet's damage is
 * applied to the hit entity. The framework itself registers zero handlers
 * by default; gameplay modifiers (PvP caps, falloff, armour-piercing) are
 * intentionally left to other mods.</p>
 *
 * <p>The handler list is a {@link CopyOnWriteArrayList} so that registration
 * from mod init threads and iteration from the server hit path do not
 * require external synchronisation. Registration happens rarely (during mod
 * init) while iteration happens on every bullet hit; the copy-on-write cost
 * is therefore paid on the rare path and iteration is lock-free. This
 * mirrors the concurrency strategy of
 * {@code ShootPredicateRegistry}.</p>
 *
 * <h2>Chain execution</h2>
 * <p>The chain follows these rules:</p>
 * <ul>
 *   <li>All registered handlers execute in registration order.</li>
 *   <li>The return value of each handler becomes the input to the next.</li>
 *   <li>The final return value is the damage actually applied to the target
 *       via {@link DamageApplier#applyDamage(BulletRecord, Entity, double)}.</li>
 *   <li>When no handlers are registered, the base damage is returned
 *       unchanged.</li>
 * </ul>
 *
 * <p>All methods are static; the class is not instantiable.</p>
 *
 * @see DamageHandler
 * @see DamageApplier
 */
public final class DamageHandlerRegistry {

    /**
     * Thread-safe list of damage handlers registered by third-party mods.
     */
    private static final List<DamageHandler> HANDLERS = new CopyOnWriteArrayList<>();

    private DamageHandlerRegistry() {
    }

    /**
     * Registers a custom damage handler.
     *
     * <p>Registered handlers are executed by
     * {@link #processChain(BulletRecord, Entity, double)} on every bullet
     * hit, in registration order, before the damage is applied to the
     * target. The handler is appended to the end of the chain, so it runs
     * after all previously registered handlers.</p>
     *
     * <p>Safe to call during mod common-setup; the underlying list is
     * thread-safe.</p>
     *
     * @param handler the damage handler to register; must not be {@code null}
     */
    public static org.yanbwe.modularshoot.registry.RegistrationHandle register(DamageHandler handler) {
        Objects.requireNonNull(handler, "handler");
        HANDLERS.add(handler);
        return org.yanbwe.modularshoot.registry.RegistrationHandle.of("damage_handlers", null, () -> HANDLERS.remove(handler));
    }

    /**
     * Runs every registered damage handler against a bullet hit, producing
     * the final damage value to apply to the target.
     *
     * <p>Handlers are executed in registration order. Each handler receives
     * the output of the previous one (or {@code baseDamage} for the first
     * handler) and its return value is fed to the next. The final handler's
     * return value is returned to the caller, which should pass it to
     * {@link DamageApplier#applyDamage(BulletRecord, Entity, double)} as
     * the actual damage to deal. When no handlers are registered,
     * {@code baseDamage} is returned unchanged.</p>
     *
     * <p>This method performs no damage application itself — it only
     * computes the final numeric value. The caller is responsible for the
     * subsequent {@code hurt()} call.</p>
     *
     * <p>Exception isolation: a handler that throws an exception is logged
     * and skipped; the chain continues with the last successfully computed
     * value (抛异常的第三方 handler 被记录并跳过，链以最近一次成功结果继续).
     * The error log is rate-limited to at most once per minute bucket per
     * handler class, so a handler that throws on every consecutive bullet hit
     * cannot flood the log.</p>
     *
     * @param bullet      the bullet record that hit the target; must not be
     *                    {@code null}
     * @param target      the entity hit by the bullet; must not be
     *                    {@code null}
     * @param baseDamage  the initial damage value before any handlers run
     *                    (typically the snapshot's {@code hit_damage})
     * @return the final damage value after all handlers have processed it,
     *         or {@code baseDamage} unchanged when no handlers are
     *         registered
     */
    public static double processChain(BulletRecord bullet, Entity target, double baseDamage) {
        Objects.requireNonNull(bullet, "bullet");
        Objects.requireNonNull(target, "target");
        // No handlers registered: short-circuit and return the base damage
        // unmodified, avoiding an empty iteration.
        // The empty-list handling lives in runChain so it is unit-testable
        // headlessly.
        return runChain(HANDLERS, bullet, target, baseDamage);
    }

    /**
     * Executes a damage-handler chain over {@code handlers}, returning the
     * final damage value.
     *
     * <p>Extracted as the pure, headless-testable core of
     * {@link #processChain(BulletRecord, Entity, double)}: it takes the handler list explicitly so tests
     * can exercise the empty-list, exception-swallowing, and chain-continue
     * behaviour without a real {@link Entity} (the seam may receive a
     * {@code null} target; production passes the hit entity). An empty list
     * returns {@code baseDamage} unchanged; a throwing handler is logged at
     * most once per minute bucket (via {@link #logExceptionRateLimited}) and
     * skipped, letting the rest of the chain continue with the last
     * successfully computed value.</p>
     *
     * @param handlers   the handler chain to execute (may be empty)
     * @param bullet     the bullet record; must not be {@code null}
     * @param target     the hit entity (may be {@code null} when called from
     *                   tests that ignore the target)
     * @param baseDamage the initial damage value
     * @return the final damage after the whole chain, or {@code baseDamage}
     *         unchanged when {@code handlers} is empty
     */
    static double runChain(
            List<DamageHandler> handlers, BulletRecord bullet, Entity target, double baseDamage) {
        if (handlers.isEmpty()) {
            return baseDamage;
        }
        double current = baseDamage;
        for (DamageHandler handler : handlers) {
            final double input = current;
            current = ExtensionInvoker.invoke(
                    "damage_handler:" + handler.getClass().getName(),
                    () -> handler.processDamage(bullet, target, input),
                    input);
        }
        return current;
    }

}
