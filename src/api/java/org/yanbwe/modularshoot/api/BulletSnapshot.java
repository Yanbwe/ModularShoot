package org.yanbwe.modularshoot.api;

import java.util.Map;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;

/**
 * Read-only bullet data visible to API callers through {@link BulletHandle}
 * and to trait hooks. The engine never retains the caller's instance:
 * {@code fireBullet} takes a defensive copy, and the maps returned by
 * {@link #getStats()} / {@link #getTraits()} are unmodifiable snapshots.
 *
 * <p>This interface intentionally exposes no mutators. Mutating the caller's
 * snapshot or builder after a shot has been created never affects an in-flight
 * bullet. {@link #copy()} returns an independent snapshot of the same values.</p>
 *
 * <p>Per-pellet effects are the one controlled write point during assembly:
 * they receive {@link MutableBulletSnapshot}, a writable subtype of this
 * interface, for the runtime's pellet copy before the bullet record freezes
 * its own read-only data. That subtype is not exposed by
 * {@link BulletHandle#getSnapshot()}.</p>
 */
public interface BulletSnapshot {
    Map<ResourceLocation, Double> getStats();

    Map<ResourceLocation, Boolean> getTraits();

    double getStat(ResourceLocation statId);

    boolean getTrait(ResourceLocation traitId);

    @Nullable Holder<DamageType> getDamageType();

    <T> T getState(ResourceLocation stateId);

    <T> T getState(ResourceLocation stateId, RegistryAccess registryAccess);

    @Nullable UUID getShooter();

    @Nullable ResourceLocation getGunId();

    @Nullable UUID getGunInstanceUuid();

    @Nullable BulletStyle getVariantStyleOverride();

    BulletSnapshot copy();
}
