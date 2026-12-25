package org.yanbwe.modularshoot.api;

import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;

/**
 * Fluent builder for bullet snapshots. Changing the builder after
 * {@link #build()} never changes snapshots already built.
 */
public interface BulletSnapshotBuilder {
    BulletSnapshotBuilder stat(ResourceLocation id, double value);

    BulletSnapshotBuilder trait(ResourceLocation id, boolean value);

    BulletSnapshotBuilder state(ResourceLocation id, Object value);

    BulletSnapshotBuilder style(BulletStyle style);

    BulletSnapshotBuilder damageType(Holder<DamageType> holder);

    BulletSnapshot build();

    BulletSnapshot build(RegistryAccess registryAccess);
}
