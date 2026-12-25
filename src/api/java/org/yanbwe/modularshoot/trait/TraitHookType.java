package org.yanbwe.modularshoot.trait;

/**
 * Identifies a bullet lifecycle hook point that trait callbacks can attach to.
 *
 * <p>The framework does not bake any trait behaviour into the bullet engine.
 * Instead it exposes these hook points so that third-party mods can register
 * callbacks via {@link TraitHookRegistry} and implement runtime observations
 * and side effects (tracking rounds, particle bursts, post-hit status effects,
 * etc.). Numeric damage adjustments use the damage post-processor chain
 * instead.</p>
 *
 * <p>Each constant maps 1:1 to a functional interface declared in
 * {@link TraitCallbacks}. The expected callback type for a given hook type is
 * validated at registration time by {@link TraitHookRegistry#register}.</p>
 *
 * <table>
 *   <caption>Hook types and their callback signatures</caption>
 *   <tr><th>Constant</th><th>Callback interface</th><th>Triggered when</th></tr>
 *   <tr><td>{@link #ON_TICK}</td><td>{@link TraitCallbacks.TraitTickCallback}</td>
 *       <td>Every server tick while the bullet is alive</td></tr>
 *   <tr><td>{@link #ON_HIT}</td><td>{@link TraitCallbacks.TraitHitCallback}</td>
 *       <td>The bullet hits a living entity</td></tr>
 *   <tr><td>{@link #ON_BLOCK_HIT}</td>
 *       <td>{@link TraitCallbacks.TraitBlockHitCallback}</td>
 *       <td>The bullet hits a block face</td></tr>
 *   <tr><td>{@link #ON_EXPIRE}</td>
 *       <td>{@link TraitCallbacks.TraitExpireCallback}</td>
 *       <td>The bullet exceeds its {@code range} and its life ends</td></tr>
 *   <tr><td>{@link #ON_REMOVE}</td>
 *       <td>{@link TraitCallbacks.TraitRemoveCallback}</td>
 *       <td>The bullet is removed from the manager for any reason</td></tr>
 *   <tr><td>{@link #ON_VISUAL_TICK}</td>
 *       <td>{@link TraitCallbacks.TraitVisualTickCallback}</td>
 *       <td>Every client render frame before the bullet is drawn
 *           (client-side only)</td></tr>
 * </table>
 *
 * @see TraitCallbacks
 * @see org.yanbwe.modularshoot.api.ModularShootAPI
 * @see RemoveReason
 */
public enum TraitHookType {
    /**
     * Fired every server tick for each active bullet.
     *
     * <p>The callback receives a read-only
     * {@link org.yanbwe.modularshoot.api.BulletHandle} and a read-only
     * {@link org.yanbwe.modularshoot.api.BulletSnapshot} (see
     * {@link TraitCallbacks.TraitTickCallback}). The snapshot is a frozen
     * projection of stats, traits and per-bullet state and exposes no mutators.
     * Neither argument supports changing stats, traits, damage type or flight
     * state; in particular a tick hook cannot ramp attributes by writing to the
     * snapshot. To decide the damage of each hit, register a
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} through
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)};
     * that chain runs before damage is applied and its final return value
     * becomes the damage dealt. To modify each pellet's stats, traits or damage
     * type at firing time, register a
     * {@link org.yanbwe.modularshoot.shooting.ShootEffect} through
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerShootEffect(org.yanbwe.modularshoot.shooting.ShootEffect)}
     * and use the {@link org.yanbwe.modularshoot.api.MutableBulletSnapshot}
     * view before the snapshot is frozen. Those are separate lifecycle points;
     * an {@code ON_TICK} callback runs after firing and cannot reach that
     * writable view.</p>
     *
     * <p><b>中文说明：</b>回调接收只读的
     * {@link org.yanbwe.modularshoot.api.BulletHandle} 与只读的
     * {@link org.yanbwe.modularshoot.api.BulletSnapshot}（见
     * {@link TraitCallbacks.TraitTickCallback}）。快照是属性、特性与逐弹丸状态的冻结投影，
     * 不提供写入方法；两个参数都不支持修改属性、特性、伤害类型或飞行状态，因此不能在
     * tick 钩子里通过写快照实现属性递增（ramping attributes）。如需决定每次命中的伤害，请通过
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)}
     * 注册 {@link org.yanbwe.modularshoot.damage.DamageHandler}：后处理链在伤害应用前运行，
     * 最终返回值即实际伤害。如需在发射时调整每颗弹丸的属性、特性或伤害类型，请通过
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerShootEffect(org.yanbwe.modularshoot.shooting.ShootEffect)}
     * 注册 {@link org.yanbwe.modularshoot.shooting.ShootEffect}，在快照冻结前使用其
     * {@link org.yanbwe.modularshoot.api.MutableBulletSnapshot} 可写视图。两者属于不同的生命周期；
     * {@code ON_TICK} 在发射后运行，无法取得该可写视图。</p>
     */
    ON_TICK,

    /**
     * Fired when a bullet collides with an entity.
     *
     * <p>Receives a read-only {@link org.yanbwe.modularshoot.api.BulletHandle},
     * a read-only {@link org.yanbwe.modularshoot.api.BulletSnapshot} and the hit
     * {@link net.minecraft.world.entity.Entity} (see
     * {@link TraitCallbacks.TraitHitCallback}). Damage is applied to the entity
     * <em>before</em> the {@code ON_HIT} callbacks fire, so hooks cannot
     * retroactively adjust {@code hit_damage} or the damage type for the current
     * hit. The snapshot exposes no mutators: modifying {@code hit_damage} is not
     * supported, and no such change propagates to later penetration targets.
     * The {@code ON_HIT} hook is intended for side effects only (ignite,
     * knockback, particles, etc.). To rewrite damage values, register a
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} through
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)};
     * the post-processor chain runs before damage application in registration
     * order.</p>
     *
     * <p><b>中文说明：</b>回调接收只读的
     * {@link org.yanbwe.modularshoot.api.BulletHandle}、只读的
     * {@link org.yanbwe.modularshoot.api.BulletSnapshot} 与命中的
     * {@link net.minecraft.world.entity.Entity}（见 {@link TraitCallbacks.TraitHitCallback}）。
     * 伤害在 {@code ON_HIT} 回调触发<em>之前</em>应用到实体，因此钩子无法追溯调整当前命中的
     * {@code hit_damage} 或伤害类型。快照不提供写入方法：修改 {@code hit_damage} 不受支持，
     * 也不会传播到后续穿透目标。钩子仅用于副作用（点燃、击退、粒子等）；如需改写伤害数值，
     * 请通过
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#registerDamageHandler(org.yanbwe.modularshoot.damage.DamageHandler)}
     * 注册 {@link org.yanbwe.modularshoot.damage.DamageHandler}，后处理链会在伤害应用前按注册顺序运行。</p>
     */
    ON_HIT,

    /**
     * Fired when a bullet collides with a block face.
     *
     * <p>Receives a read-only {@link org.yanbwe.modularshoot.api.BulletHandle},
     * a read-only {@link org.yanbwe.modularshoot.api.BulletSnapshot}, the
     * {@link net.minecraft.core.BlockPos} of the hit block and the
     * {@link net.minecraft.core.Direction} of the impacted face. Hooks may use
     * this to spawn impact effects or inspect the frozen bullet data; the
     * public hook arguments do not provide mutation of the snapshot, damage or
     * flight state. Numeric damage changes belong to the
     * {@link org.yanbwe.modularshoot.damage.DamageHandler} post-processor chain.</p>
     */
    ON_BLOCK_HIT,

    /**
     * Fired when a bullet exceeds its {@code range} or the configured maximum
     * lifetime and its life ends.
     *
     * <p>This is the "lifetime expired" specialist hook. When the bullet is
     * subsequently removed from the manager, {@link #ON_REMOVE} fires with
     * {@link RemoveReason#EXPIRED} (range exceeded) or
     * {@link RemoveReason#MAX_LIFETIME} (maximum age exceeded) — the two fire
     * in order: {@code ON_EXPIRE} first, then {@code ON_REMOVE}. Other removal
     * scenarios (hit, unloaded chunk, etc.) fire only {@code ON_REMOVE}.</p>
     */
    ON_EXPIRE,

    /**
     * Fired before a bullet is removed from the manager for any reason.
     *
     * <p>Receives the bullet record, snapshot and a {@link RemoveReason}
     * explaining why the bullet is being removed. This is the universal
     * cleanup hook; listeners that need to release resources in all removal
     * scenarios should listen here rather than to each specific hook.</p>
     */
    ON_REMOVE,

    /**
     * Fired every client render frame before a bullet is drawn.
     *
     * <p>This is the only hook that runs <strong>client-side only</strong>;
     * all other hook types fire on the server. It triggers once per render
     * frame (not per server tick), so it runs at a higher frequency than
     * {@link #ON_TICK} and is suited to smooth visual changes.</p>
     *
     * <p>The callback receives the client-side {@code ClientBulletSnapshot}
     * (the bullet's frozen stats/traits projection) and
     * {@code BulletRenderObject}, both passed as {@link Object} to keep this
     * common module free of client-class dependencies. Hooks may read the
     * snapshot to make data-driven visual decisions (e.g. scale by
     * {@code bullet_size}, swap texture when a trait is active) and mutate
     * the render object's texture, scale and render mode in-flight. See
     * {@link TraitCallbacks.TraitVisualTickCallback} for the cast contract
     * and {@code VisualTickHookDispatcher} for the client-side dispatch
     * entry point.</p>
     */
    ON_VISUAL_TICK
}
