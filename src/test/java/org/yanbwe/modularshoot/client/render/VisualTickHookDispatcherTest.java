package org.yanbwe.modularshoot.client.render;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.network.ClientBulletSnapshot;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookRegistryTestSupport;
import org.yanbwe.modularshoot.trait.TraitHookType;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * WP-03 / R1: {@link VisualTickHookDispatcher} only dispatches ON_VISUAL_TICK
 * callbacks for traits the synced snapshot actually carries, and isolates
 * throwing callbacks through {@code ExtensionInvoker}.
 */
class VisualTickHookDispatcherTest {

    private static final ResourceLocation TRAIT = ResourceLocation.parse("modularshoot:test_visual_trait");
    private static final ResourceLocation OTHER = ResourceLocation.parse("modularshoot:test_visual_other");

    @BeforeEach
    void resetRegistry() {
        TraitHookRegistryTestSupport.clear();
    }

    private static ClientBulletSnapshot snapshotWithTrait(boolean value) {
        return new ClientBulletSnapshot(Map.of(), Map.of(TRAIT, value), null, UUID.randomUUID());
    }

    @Test
    void activeTraitDispatchesCallbackWithTheSyncedSnapshot() {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<Object> seen = new AtomicReference<>();
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> {
                    calls.incrementAndGet();
                    seen.set(snapshot);
                });
        ClientBulletSnapshot snapshot = snapshotWithTrait(true);
        VisualTickHookDispatcher.dispatchVisualTick(snapshot, null);
        assertEquals(1, calls.get());
        assertSame(snapshot, seen.get(), "the callback receives the client projection, not a server snapshot");
    }

    @Test
    void missingTraitIsSkipped() {
        AtomicInteger calls = new AtomicInteger();
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> calls.incrementAndGet());
        ClientBulletSnapshot snapshot = new ClientBulletSnapshot(Map.of(), Map.of(OTHER, true), null, null);
        VisualTickHookDispatcher.dispatchVisualTick(snapshot, null);
        assertEquals(0, calls.get(), "a hook registered for a trait the snapshot does not carry must not run");
    }

    @Test
    void falseTraitValueIsSkipped() {
        AtomicInteger calls = new AtomicInteger();
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> calls.incrementAndGet());
        VisualTickHookDispatcher.dispatchVisualTick(snapshotWithTrait(false), null);
        assertEquals(0, calls.get(), "a trait present but inactive on the snapshot is not dispatched");
    }

    @Test
    void nullSnapshotDispatchesNothing() {
        AtomicInteger calls = new AtomicInteger();
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> calls.incrementAndGet());
        assertDoesNotThrow(() -> VisualTickHookDispatcher.dispatchVisualTick(null, null));
        assertEquals(0, calls.get(), "no snapshot means no known traits, so no visual hook runs");
    }

    @Test
    void throwingVisualTickCallbackIsIsolated() {
        AtomicInteger later = new AtomicInteger();
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> {
                    throw new IllegalStateException("deliberate test failure");
                });
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> later.incrementAndGet());
        ClientBulletSnapshot snapshot = snapshotWithTrait(true);
        assertDoesNotThrow(() -> VisualTickHookDispatcher.dispatchVisualTick(snapshot, null),
                "a throwing visual callback must not abort the render frame");
        assertEquals(1, later.get(), "the remaining callback for the same trait still runs");
    }

    @Test
    void errorFromVisualTickCallbackPropagates() {
        TraitHookRegistry.register(TRAIT, TraitHookType.ON_VISUAL_TICK,
                (TraitCallbacks.TraitVisualTickCallback) (snapshot, renderObject) -> {
                    throw new AssertionError("deliberate Error");
                });
        ClientBulletSnapshot snapshot = snapshotWithTrait(true);
        assertThrows(AssertionError.class, () -> VisualTickHookDispatcher.dispatchVisualTick(snapshot, null),
                "Errors are never swallowed by the extension boundary");
    }
}
