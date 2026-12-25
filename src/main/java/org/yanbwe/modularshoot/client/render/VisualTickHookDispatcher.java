package org.yanbwe.modularshoot.client.render;

import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.network.ClientBulletSnapshot;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookType;

/**
 * Client-side dispatcher for the {@link TraitHookType#ON_VISUAL_TICK} trait hook.
 *
 * <p>Runs once per render frame for each bullet before it is drawn. A trait's
 * callbacks are invoked only when the bullet's synced snapshot actually carries
 * that trait; a bullet without a snapshot has no known traits and fires none.
 * Every callback runs through {@link ExtensionInvoker}, so an exception is
 * logged (rate-limited) and skipped while the remaining hooks and the rest of
 * the frame still run. {@link Error}s are never caught.</p>
 *
 * <p>Client-only class; not instantiable.</p>
 */
public final class VisualTickHookDispatcher {

    private VisualTickHookDispatcher() {
    }

    /**
     * Fires all registered ON_VISUAL_TICK callbacks whose trait the snapshot
     * carries.
     *
     * @param snapshot     the client-side snapshot projection for this bullet; may
     *                     be {@code null} before snapshots were synced (no traits
     *                     known, so no hook runs)
     * @param renderObject the client-side render object exposed to visual hooks;
     *                     must not be {@code null}
     */
    public static void dispatchVisualTick(
            @Nullable ClientBulletSnapshot snapshot,
            BulletRenderObject renderObject) {
        if (snapshot == null) {
            return;
        }
        Set<ResourceLocation> traitIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_VISUAL_TICK);
        for (ResourceLocation traitId : traitIds) {
            if (!snapshot.getTrait(traitId)) {
                continue;
            }
            List<TraitCallbacks.TraitVisualTickCallback> hooks = TraitHookRegistry.getHooks(
                    traitId, TraitHookType.ON_VISUAL_TICK, TraitCallbacks.TraitVisualTickCallback.class);
            for (TraitCallbacks.TraitVisualTickCallback hook : hooks) {
                ExtensionInvoker.run(
                        "trait:" + traitId + ":" + TraitHookType.ON_VISUAL_TICK.name() + ":" + hook.getClass().getName(),
                        () -> hook.onVisualTick(snapshot, renderObject));
            }
        }
    }
}
