package org.yanbwe.modularshoot.trait;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.api.BulletSnapshot;

/**
 * Functional interfaces for the six trait runtime hooks (five server-side,
 * one client-side).
 *
 * <p>Each interface corresponds to a {@link TraitHookType} and is invoked by
 * the bullet engine at the matching lifecycle point. Third-party mods
 * implement these interfaces (typically as lambdas) and register them through
 * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerTraitHook}.</p>
 *
 * <p>All interfaces extend the empty {@link TraitCallback} marker so that
 * the framework can store heterogeneous callbacks in a single map and
 * validate the callback type against the hook type at registration time.</p>
 *
 * <p>Server-side callbacks receive a read-only {@link BulletHandle} and a
 * read-only {@link BulletSnapshot}. The handle exposes flight getters only,
 * and the snapshot exposes no mutators, so neither argument is a supported way
 * to change flight state, stats, traits or damage type. Numeric hit damage
 * belongs to the damage post-processor chain
 * ({@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)});
 * firing-time per-pellet stats, traits and damage type belong to
 * {@link org.yanbwe.modularshoot.shooting.ShootEffect} and its
 * {@link org.yanbwe.modularshoot.api.MutableBulletSnapshot} view.</p>
 *
 * <h2>Lambda usage</h2>
 * <p>Because {@link TraitTickCallback} and {@link TraitExpireCallback} share
 * the same parameter list {@code (BulletHandle, BulletSnapshot)}, an inline
 * lambda passed to
 * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerTraitHook} must
 * be cast to the specific interface so the compiler can infer the target
 * type:</p>
 * <pre>{@code
 * ModularShootAPI.registerTraitHook(
 *     ResourceLocation.parse("examplemod:ramping_damage"),
 *     TraitHookType.ON_TICK,
 *     (TraitTickCallback) (bullet, snapshot) -> {
 *         if (snapshot.getTrait(ResourceLocation.parse("examplemod:ramping_damage"))) {
 *             double dmg = snapshot.getStat(ModularShootAttributes.HIT_DAMAGE);
 *             // snapshot is read-only: inspect values; damage changes use a DamageHandler
 *         }
 *     }
 * );
 * }</pre>
 * <p>Alternatively, assign the lambda to a typed variable first — the cast is
 * then unnecessary:</p>
 * <pre>{@code
 * TraitTickCallback hook = (bullet, snapshot) -> { ... };
 * ModularShootAPI.registerTraitHook(id, TraitHookType.ON_TICK, hook);
 * }</pre>
 *
 * @see TraitHookType
 * @see org.yanbwe.modularshoot.api.ModularShootAPI
 */
public final class TraitCallbacks {

    private TraitCallbacks() {
    }

    /**
     * Empty marker supertype for all trait hook callbacks.
     *
     * <p>Implemented by every callback interface in this file so that
     * {@link TraitHookRegistry} can store and retrieve callbacks in a single
     * typed map. This interface declares no methods and is not a functional
     * interface; it exists solely for type unification.</p>
     */
    public interface TraitCallback {
    }

    /**
     * Fired every server tick while the bullet is alive
     * ({@link TraitHookType#ON_TICK}).
     *
     * <p>Hooks receive a read-only {@link BulletHandle} for flight observations
     * and a read-only {@link BulletSnapshot} for inspecting the frozen stats,
     * traits and per-bullet state. Neither the handle nor the snapshot exposes
     * mutators, so tick hooks cannot change trajectory, stats or damage type.
     * Numeric damage is decided before application by the
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} chain; firing-time
     * per-pellet changes belong to {@link org.yanbwe.modularshoot.shooting.ShootEffect}.
     * Multiple callbacks for the same trait fire in registration order.</p>
     */
    @FunctionalInterface
    public interface TraitTickCallback extends TraitCallback {

        /**
         * @param bullet   the live bullet handle (read-only flight getters)
         * @param snapshot the read-only bullet snapshot
         */
        void onTick(BulletHandle bullet, BulletSnapshot snapshot);
    }

    /**
     * Fired when the bullet collides with an entity
     * ({@link TraitHookType#ON_HIT}).
     *
     * <p>Damage is applied to the entity <em>before</em> the {@code ON_HIT}
     * callbacks fire, so hooks cannot retroactively adjust {@code hit_damage}
     * or replace the damage type for the current hit. The {@code ON_HIT} hook is
     * intended for side effects only (ignite, knockback, particles, etc.). The
     * supplied snapshot and handle are read-only: {@code hit_damage} cannot be
     * modified, and no such change can propagate to later penetration targets.
     * To rewrite damage values, register a
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} through
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)};
     * that chain runs before damage application.</p>
     */
    @FunctionalInterface
    public interface TraitHitCallback extends TraitCallback {

        /**
         * @param bullet   the live bullet handle (read-only)
         * @param snapshot the read-only bullet snapshot
         * @param entity   the entity that was hit; never {@code null}
         */
        void onHit(BulletHandle bullet, BulletSnapshot snapshot, Entity entity);
    }

    /**
     * Fired when the bullet collides with a block face
     * ({@link TraitHookType#ON_BLOCK_HIT}).
     *
     * <p>Receives the exact block position and the direction of the impacted
     * face, together with read-only bullet data. Hooks may spawn impact effects
     * or inspect the frozen snapshot, but the public callback arguments do not
     * expose mutation of penetration behaviour, trajectory or snapshot values.
     * Numeric damage changes belong to the
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} chain.</p>
     */
    @FunctionalInterface
    public interface TraitBlockHitCallback extends TraitCallback {

        /**
         * @param bullet    the live bullet handle (read-only)
         * @param snapshot  the read-only bullet snapshot
         * @param blockPos  the world position of the hit block; never {@code null}
         * @param direction the face that was impacted; never {@code null}
         */
        void onBlockHit(BulletHandle bullet, BulletSnapshot snapshot, BlockPos blockPos, Direction direction);
    }

    /**
     * Fired when the bullet exceeds its {@code range} or the configured
     * maximum lifetime and its life ends ({@link TraitHookType#ON_EXPIRE}).
     *
     * <p>This is the "lifetime expired" specialist hook. It fires only for
     * the range-exceeded and maximum-lifetime-exceeded scenarios; other
     * removal causes (hit, unloaded chunk, etc.) do not trigger this hook.
     * After {@code ON_EXPIRE} completes, {@link TraitHookType#ON_REMOVE} fires
     * with {@link RemoveReason#EXPIRED} (range) or
     * {@link RemoveReason#MAX_LIFETIME} (maximum age).</p>
     */
    @FunctionalInterface
    public interface TraitExpireCallback extends TraitCallback {

        /**
         * @param bullet   the live bullet handle (read-only)
         * @param snapshot the read-only bullet snapshot
         */
        void onExpire(BulletHandle bullet, BulletSnapshot snapshot);
    }

    /**
     * Fired before the bullet is removed from the manager for any reason
     * ({@link TraitHookType#ON_REMOVE}).
     *
     * <p>This is the universal cleanup hook. The {@link RemoveReason}
     * parameter distinguishes the removal scenario. Listeners that need to
     * release resources in all cases should register here rather than
     * listening to each individual hook.</p>
     */
    @FunctionalInterface
    public interface TraitRemoveCallback extends TraitCallback {

        /**
         * @param bullet       the live bullet handle (read-only)
         * @param snapshot     the read-only bullet snapshot
         * @param removeReason the reason the bullet is being removed;
         *                     never {@code null}
         */
        void onRemove(BulletHandle bullet, BulletSnapshot snapshot, RemoveReason removeReason);
    }

    /**
     * Fired every render frame on the client before a bullet is drawn
     * ({@link TraitHookType#ON_VISUAL_TICK}).
     *
     * <p>This is the only client-side hook. It runs once per frame (not per
     * server tick) and is intended for smooth visual mutations: swapping the
     * projectile texture, adjusting scale, or switching between billboard and
     * 3d render modes.</p>
     *
     * <p><strong>Parameter type contract.</strong> Both parameters are typed
     * {@link Object} so that this common interface does not depend on
     * client-only classes &mdash; referencing
     * {@code org.yanbwe.modularshoot.network.ClientBulletSnapshot} or
     * {@code org.yanbwe.modularshoot.client.render.BulletRenderObject} here
     * would cause a {@code ClassNotFoundException} on a dedicated server that
     * loads this common module. On the client the actual arguments are always
     * a {@code ClientBulletSnapshot} (carrying the bullet's frozen
     * stats/traits and identity) and a {@code BulletRenderObject} (the
     * mutable render data); implementations cast them back before use:</p>
     * <pre>{@code
     * ModularShootAPI.registerTraitHook(
     *     ResourceLocation.parse("examplemod:glowing_bullet"),
     *     TraitHookType.ON_VISUAL_TICK,
     *     (TraitVisualTickCallback) (snapshot, renderObject) -> {
     *         ClientBulletSnapshot snap = (ClientBulletSnapshot) snapshot;
     *         BulletRenderObject ro = (BulletRenderObject) renderObject;
     *         if (snap.getTrait(ResourceLocation.parse("examplemod:glowing_bullet"))) {
     *             ro.setScale(1.5f);
     *         }
     *     }
     * );
     * }</pre>
     * <p>The dispatch is driven by
     * {@code org.yanbwe.modularshoot.client.render.VisualTickHookDispatcher},
     * which passes the typed {@code ClientBulletSnapshot} and
     * {@code BulletRenderObject} on the client.</p>
     */
    @FunctionalInterface
    public interface TraitVisualTickCallback extends TraitCallback {

        /**
         * @param snapshot     the client-side {@code ClientBulletSnapshot}
         *                     carrying the bullet's frozen stats/traits and
         *                     identity, passed as {@link Object} to avoid a
         *                     common-module dependency on client classes;
         *                     never {@code null} on the client. Cast to
         *                     {@code org.yanbwe.modularshoot.network.ClientBulletSnapshot}
         *                     before use.
         * @param renderObject the client-side {@code BulletRenderObject},
         *                     passed as {@link Object} to avoid a
         *                     common-module dependency on client classes;
         *                     never {@code null} on the client
         */
        void onVisualTick(Object snapshot, Object renderObject);
    }
}
