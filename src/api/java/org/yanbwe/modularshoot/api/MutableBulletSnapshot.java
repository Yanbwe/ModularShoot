package org.yanbwe.modularshoot.api;

import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;

/**
 * Writable view of one pellet's snapshot during shot assembly.
 *
 * <p>The runtime passes this public API type to
 * {@link org.yanbwe.modularshoot.shooting.ShootEffect#apply} callbacks after
 * copying the shot snapshot for an individual pellet. Effects run in
 * registration order on the same view, so every later effect observes the
 * values written by earlier effects. The resulting values are used for spread
 * and are copied into the bullet record when the pellet is registered.</p>
 *
 * <p>This writable view is scoped to the assembly window. It must not be
 * retained beyond the callback. The registered bullet exposes only a
 * read-only {@link BulletSnapshot} through {@link BulletHandle#getSnapshot()};
 * its data is an independent defensive copy.</p>
 *
 * <h2>Mutation contract</h2>
 * <p>Recommended mutations are {@link #setTrait} (boolean traits stack
 * naturally), {@link #multiplyStat} (multiplicative scaling composes) and
 * {@link #setStat} (deliberate, deterministic overwrite). Per-bullet working
 * memory can be seeded with the state methods. {@link #setDamageType} is
 * available for effects that own the damage-type decision, but damage type is
 * an exclusive single-value field: independently registered effects must not
 * compete to overwrite it. Exclusive gameplay or visual variants belong to
 * the variant pool; the visual base style override is not exposed here.</p>
 *
 * <p>Mutating the view never mutates the caller's original snapshot, another
 * pellet's view, or an already registered bullet.</p>
 */
public interface MutableBulletSnapshot extends BulletSnapshot {

    /** Sets or overwrites the stat value for {@code statId}. */
    void setStat(ResourceLocation statId, double value);

    /** Multiplies the current stat value by {@code factor}, treating an absent stat as {@code 0.0}. */
    void multiplyStat(ResourceLocation statId, double factor);

    /** Sets or overwrites the activated flag for {@code traitId}. */
    void setTrait(ResourceLocation traitId, boolean value);

    /** Replaces this pellet's damage type. */
    void setDamageType(Holder<DamageType> damageType);

    /**
     * Sets or overwrites per-bullet working memory without registry validation.
     *
     * <p>Use the {@link #setState(ResourceLocation, Object, RegistryAccess)}
     * overload when a registry view is available and the value must match a
     * registered bullet-domain state definition.</p>
     */
    <T> void setState(ResourceLocation stateId, T value);

    /**
     * Sets or overwrites per-bullet working memory after registry validation.
     *
     * <p>An unregistered id, a state from another domain, or a value of the
     * wrong runtime type is skipped with a warning; this method does not throw
     * for those cases. The default value of an unset state is provided by the
     * read-only getter, not by this map.</p>
     */
    void setState(ResourceLocation stateId, Object value, RegistryAccess registryAccess);

    /** Removes a working-memory entry, restoring the registered default on validated reads. */
    void clearState(ResourceLocation stateId);
}
