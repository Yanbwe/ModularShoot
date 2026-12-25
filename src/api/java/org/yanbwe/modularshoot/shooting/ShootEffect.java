package org.yanbwe.modularshoot.shooting;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.MutableBulletSnapshot;

/**
 * Functional interface for per-pellet shoot effects.
 *
 * <p>Third-party mods register implementations of this interface via
 * {@link ShootEffectRegistry#register(ShootEffect)} to apply stackable,
 * per-pellet modifications to a shot — e.g. a 10% chance to activate a boolean
 * trait or a 10% chance to double the bullet's damage. Unlike the variant pool,
 * effects are <em>additive</em>: every registered effect runs on the
 * same pellet and their mutations compose instead of competing for a single
 * winner.</p>
 *
 * <p><strong>Execution timing</strong>: effects run inside the
 * step-seven pellet loop, once per pellet, on a runtime-owned copy of the
 * pellet snapshot, right before spread application and bullet registration.
 * Each effect receives the public {@link MutableBulletSnapshot} writable view
 * of that copy. The {@code pelletIndex}/{@code totalPellets} pair therefore
 * reaches every effect, so the index may be used as a per-pellet
 * differentiation seed (rule and barrage differentiation). Effects execute in registration
 * order; a later effect sees all mutations made by earlier ones on the same
 * view. The resulting values are frozen into the bullet's read-only snapshot
 * when the bullet is registered.</p>
 *
 * <p><strong>Usage red lines</strong>: recommended mutation
 * methods are {@link MutableBulletSnapshot#setTrait} (boolean traits stack
 * naturally), {@link MutableBulletSnapshot#multiplyStat} (multiplicative
 * scaling composes) and {@link MutableBulletSnapshot#setStat} (deliberate,
 * deterministic overwrite). Per-bullet working memory can be seeded through
 * the state methods on the same view. Mutating an <em>exclusive single-value</em>
 * field by competing independent effects causes field-level fragmentation
 * (the exact problem the variant pool was designed to solve): do not overwrite
 * {@link MutableBulletSnapshot#setDamageType damage type}, and exclusive
 * gameplay or visual variants must go through the variant pool
 * instead. The visual base style override is not exposed on the writable
 * view. This is a documented contract, not a hard technical block.</p>
 *
 * <p>Implementations should be side-effect free apart from mutating the
 * supplied pellet view: they receive the player and gun stack as read-only
 * inputs and must not mutate the stack, the player, or any global state. Do not
 * retain the view beyond the call. Heavy work should be minimised since effects
 * run on the server shoot path for every pellet of every shot.</p>
 *
 * <p>The framework registers zero effects by default; probabilistic
 * gameplay effects are intentionally left to third-party mods.</p>
 */
@FunctionalInterface
public interface ShootEffect {

    /**
     * Applies this effect to one pellet's snapshot.
     *
     * @param player       the shooting player; must not be {@code null}
     * @param gun          the gun item stack being fired; carries
     *                     {@code gun_data} when it is a
     *                     {@code modularshoot:gun} stack
     * @param snapshot     this pellet's writable API view; effects mutate it in
     *                     place and must not retain it beyond the call
     * @param pelletIndex  zero-based index of this pellet within the shot
     *                     (0..{@code totalPellets}-1); usable as a per-pellet
     *                     differentiation seed
     * @param totalPellets total number of pellets in this shot (clamped to the
     *                     engine's {@code MAX_PELLETS}); always at least 1
     */
    void apply(Player player, ItemStack gun, MutableBulletSnapshot snapshot, int pelletIndex, int totalPellets);
}
