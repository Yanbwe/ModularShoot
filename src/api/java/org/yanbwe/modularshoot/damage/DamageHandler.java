package org.yanbwe.modularshoot.damage;

import net.minecraft.world.entity.Entity;
import org.yanbwe.modularshoot.api.BulletHandle;

/**
 * Functional interface for global bullet-damage post-processors.
 *
 * <p>Third-party mods register handlers via
 * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(DamageHandler)}.
 * The framework invokes the registered handlers <b>before</b> the damage is
 * applied to the target — i.e. before the target's
 * {@link Entity#hurt(net.minecraft.world.damagesource.DamageSource, float)}
 * call is made.
 * The chain's final return value becomes the actual damage dealt, letting
 * mods implement PvP damage caps, armour-piercing modifiers, distance-based
 * falloff, damage-type-aware reductions, etc.</p>
 *
 * <h2>Responsibility boundary</h2>
 * <p>The responsibility boundary is:</p>
 * <ul>
 *   <li><b>Damage handlers</b> (this interface) run <i>before</i> damage
 *       application and decide the final numeric value. They may freely
 *       rewrite the incoming {@code damage} argument.</li>
 *   <li><b>{@code onHit} trait hooks</b> run <i>after</i> damage application
 *       and are for side effects (ignite, knockback, particles) only. They
 *       receive read-only bullet data: the snapshot has no mutators, so an
 *       {@code onHit} hook cannot modify {@code hit_damage} or the damage type,
 *       and nothing it does through that snapshot propagates to later
 *       penetration targets.</li>
 * </ul>
 *
 * <h2>Chain semantics</h2>
 * <p>Handlers execute in registration order. Each handler receives the
 * output of the previous one (or the base damage for the first handler) and
 * returns the value to feed into the next. A handler that does not wish to
 * modify the damage simply returns its {@code damage} argument unchanged.</p>
 *
 * <h2>Example</h2>
 * <pre>{@code
 * ModularShootAPI.registerDamageHandler((bullet, target, damage) -> {
 *     if (target instanceof Player && damage > 20) {
 *         return damage * 0.5; // PvP damage cap
 *     }
 *     return damage; // pass through unchanged
 * });
 * }</pre>
 *
 * @see org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(DamageHandler)
 * @see org.yanbwe.modularshoot.api.BulletHandle
 */
@FunctionalInterface
public interface DamageHandler {

    /**
     * Transforms the current damage value for a bullet hit.
     *
     * <p>Called in registration order by the framework's damage
     * post-processing chain registered through
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(DamageHandler)}.
     * The {@code damage} parameter is either the base damage (for the first
     * registered handler) or the return value of the previous handler. The
     * returned value is fed to the next handler, or — if this is the last
     * handler — becomes the final damage applied to {@code target}.</p>
     *
     * <p>Implementations should be pure with respect to the damage value:
     * read {@code bullet} and {@code target} for context, compute a new
     * damage number, and return it. Side effects on the target (e.g.
     * applying potion effects) belong in the {@code onHit} hook, not here.</p>
     *
     * @param bullet  the read-only bullet handle that hit the target (supplies
     *                the attribute snapshot, shooter, damage type, etc.)
     * @param target  the entity hit by the bullet
     * @param damage  the current damage value (base damage for the first
     *                handler, otherwise the previous handler's output)
     * @return the processed damage value to pass to the next handler or to
     *         apply to the target; returning {@code damage} unchanged is a
     *         valid no-op pass-through
     */
    double processDamage(BulletHandle bullet, Entity target, double damage);
}
