package org.yanbwe.modularshoot.bullet;

import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.yanbwe.modularshoot.api.BulletSnapshot;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.trait.RemoveReason;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookType;

/**
 * Server-side dispatcher for the per-bullet trait hooks (onTick, onHit,
 * onBlockHit, onExpire, onRemove).
 *
 * <p>Hooks are only invoked for bullets whose frozen snapshot carries the
 * trait that registered them. Callbacks receive the read-only
 * {@link BulletSnapshot} view. Every callback runs through
 * {@link ExtensionInvoker}: an exception is logged (first stack trace per
 * window, then an aggregated count) and skipped, later hooks and the bullet
 * pipeline continue, and {@link Error}s are never caught.</p>
 *
 * <p>This class is not instantiable.</p>
 */
public final class BulletHookInvoker {

    private BulletHookInvoker() {
    }

    /** Fires ON_TICK hooks for a bullet at the start of its tick processing. */
    public static void fireOnTick(BulletRecord bullet) {
        BulletSnapshot snapshot = bullet.getSnapshot();
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_TICK);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitTickCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_TICK, TraitCallbacks.TraitTickCallback.class);
            for (TraitCallbacks.TraitTickCallback hook : hooks) {
                ExtensionInvoker.run(key(traitId, TraitHookType.ON_TICK, hook),
                        () -> hook.onTick(bullet, snapshot));
            }
        }
    }

    /** Fires ON_HIT hooks for a bullet after it collides with an entity. */
    public static void fireOnHit(BulletRecord bullet, Entity target) {
        BulletSnapshot snapshot = bullet.getSnapshot();
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_HIT);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitHitCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_HIT, TraitCallbacks.TraitHitCallback.class);
            for (TraitCallbacks.TraitHitCallback hook : hooks) {
                ExtensionInvoker.run(key(traitId, TraitHookType.ON_HIT, hook),
                        () -> hook.onHit(bullet, snapshot, target));
            }
        }
    }

    /** Fires ON_BLOCK_HIT hooks for a bullet after it collides with a block face. */
    public static void fireOnBlockHit(BulletRecord bullet, BlockPos pos, Direction face) {
        BulletSnapshot snapshot = bullet.getSnapshot();
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_BLOCK_HIT);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitBlockHitCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_BLOCK_HIT, TraitCallbacks.TraitBlockHitCallback.class);
            for (TraitCallbacks.TraitBlockHitCallback hook : hooks) {
                ExtensionInvoker.run(key(traitId, TraitHookType.ON_BLOCK_HIT, hook),
                        () -> hook.onBlockHit(bullet, snapshot, pos, face));
            }
        }
    }

    /** Fires ON_EXPIRE hooks for a bullet whose range lifetime has ended. */
    public static void fireOnExpire(BulletRecord bullet) {
        BulletSnapshot snapshot = bullet.getSnapshot();
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_EXPIRE);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitExpireCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_EXPIRE, TraitCallbacks.TraitExpireCallback.class);
            for (TraitCallbacks.TraitExpireCallback hook : hooks) {
                ExtensionInvoker.run(key(traitId, TraitHookType.ON_EXPIRE, hook),
                        () -> hook.onExpire(bullet, snapshot));
            }
        }
    }

    /** Fires ON_REMOVE hooks for every removal cause. */
    public static void fireOnRemove(BulletRecord bullet, RemoveReason reason) {
        BulletSnapshot snapshot = bullet.getSnapshot();
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_REMOVE);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitRemoveCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_REMOVE, TraitCallbacks.TraitRemoveCallback.class);
            for (TraitCallbacks.TraitRemoveCallback hook : hooks) {
                ExtensionInvoker.run(key(traitId, TraitHookType.ON_REMOVE, hook),
                        () -> hook.onRemove(bullet, snapshot, reason));
            }
        }
    }

    private static String key(ResourceLocation traitId, TraitHookType type, Object hook) {
        return "trait:" + traitId + ":" + type.name() + ":" + hook.getClass().getName();
    }
}
