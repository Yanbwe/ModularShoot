package org.yanbwe.modularshoot.api;

import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Stable handle to a registered bullet. It stays valid for the lifetime of
 * the bullet and exposes only read access.
 */
public interface BulletHandle {
    BulletSnapshot getSnapshot();

    @Nullable UUID getShooter();

    Vec3 getPosition();

    Vec3 getDirection();

    float getTraveledDistance();

    int getAge();

    int getBulletId();
}
