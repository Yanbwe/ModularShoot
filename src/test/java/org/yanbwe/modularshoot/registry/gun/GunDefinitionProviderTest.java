package org.yanbwe.modularshoot.registry.gun;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.RegistrationHandle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the snapshot-only gun definition provider channel
 * (改进① 动态定义来源).
 *
 * <p>Contract: {@link GunDefinitionProvider#getDefinitions()} is the sole
 * abstract method. The returned map is copied at registration, is enumerable
 * through {@code getAllGunIds} and is re-read only by
 * {@link RegistrationHandle#refresh()}. Lookup order is Java API then provider
 * then datapack; within one source the registration made last wins. Tests
 * depend only on {@link RegistryAccess#EMPTY}, so falling through the provider
 * source resolves to empty when no datapack registry is present.</p>
 *
 * <p>Static-state isolation: every provider registered here declares only a
 * unique UUID-suffixed gun id and is withdrawn through its handle, so other
 * test classes are unaffected.</p>
 */
class GunDefinitionProviderTest {

    private static final RegistryAccess EMPTY = RegistryAccess.EMPTY;

    /** Builds a minimal valid GunDefinition (only texture is required). */
    private static GunDefinition minimalDef(String path) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", path),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(), Map.of(),
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    /** Generates a unique gun id for static-state isolation. */
    private static ResourceLocation uniqueId(String discriminator) {
        return ResourceLocation.parse(
                "mypack:provider_" + discriminator + "_" + UUID.randomUUID());
    }

    /** Definitions-only provider with mutable snapshot state for refresh tests. */
    private static final class MutableGunProvider implements GunDefinitionProvider {
        private Map<ResourceLocation, GunDefinition> definitions;
        private boolean fail;

        MutableGunProvider(Map<ResourceLocation, GunDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Map<ResourceLocation, GunDefinition> getDefinitions() {
            if (fail) {
                throw new IllegalStateException("provider refresh exploded");
            }
            return definitions;
        }
    }

    @Test
    void providerProvidesDefinition() {
        ResourceLocation id = uniqueId("provide");
        GunDefinition provided = minimalDef("provided");
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(id, provided));
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

            assertTrue(result.isPresent(), "a definitions-only provider must resolve its declared gunId");
            assertSame(provided, result.get(), "the provider's own definition instance is returned");
            assertEquals(DefinitionSource.PROVIDER,
                    GunRegistry.getGunDefinition(EMPTY, id).orElseThrow().source());
            assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id),
                    "snapshot providers are enumerable by source");
        } finally {
            assertTrue(handle.unregister());
        }
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
    }

    @Test
    void snapshotIsCopiedAtRegistrationAndRereadOnlyByRefresh() {
        ResourceLocation id = uniqueId("snapshot_copy");
        GunDefinition initial = minimalDef("snapshot_initial");
        GunDefinition replacement = minimalDef("snapshot_replacement");
        AtomicReference<Map<ResourceLocation, GunDefinition>> source =
                new AtomicReference<>(Map.of(id, initial));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(source::get);
        try {
            source.set(Map.of(id, replacement));
            assertSame(initial, GunRegistry.getGun(EMPTY, id).orElseThrow(),
                    "provider state changes are not observed before refresh");

            long beforeRefresh = DefinitionGeneration.current();
            assertTrue(handle.refresh(), "a snapshot provider is refreshable");
            assertTrue(DefinitionGeneration.current() > beforeRefresh, "successful refresh advances the generation");
            assertSame(replacement, GunRegistry.getGun(EMPTY, id).orElseThrow(),
                    "refresh re-reads the provider's definitions");
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void failingRefreshKeepsPreviousSnapshot() {
        ResourceLocation id = uniqueId("refresh_failure");
        GunDefinition initial = minimalDef("refresh_initial");
        GunDefinition replacement = minimalDef("refresh_replacement");
        MutableGunProvider provider = new MutableGunProvider(Map.of(id, initial));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(provider);
        try {
            provider.fail = true;
            assertFalse(handle.refresh(), "a throwing refresh reports failure");
            assertSame(initial, GunRegistry.getGun(EMPTY, id).orElseThrow(),
                    "the previous snapshot stays active after a failed refresh");

            provider.fail = false;
            provider.definitions = Map.of(id, replacement);
            assertTrue(handle.refresh());
            assertSame(replacement, GunRegistry.getGun(EMPTY, id).orElseThrow());
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void javaApiTakesPriorityOverProvider() {
        ResourceLocation id = uniqueId("priority");
        GunDefinition javaApiDef = minimalDef("java_api");
        GunDefinition providerDef = minimalDef("provider");
        RegistrationHandle javaHandle = GunRegistry.registerGun(id, javaApiDef);
        RegistrationHandle providerHandle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(id, providerDef));
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

            assertTrue(result.isPresent(), "both the Java API definition and the provider are resolvable");
            assertSame(javaApiDef, result.get(), "Java API registration takes priority over a provider");
            assertSame(providerDef, GunRegistry.getGun(EMPTY, id, DefinitionSource.PROVIDER).orElseThrow());
        } finally {
            assertTrue(providerHandle.unregister());
            assertTrue(javaHandle.unregister());
        }
    }

    @Test
    void providerEmptyFallsThrough() {
        ResourceLocation id = uniqueId("fallthrough");
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(Map::of);
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

            assertTrue(result.isEmpty(),
                    "an empty provider snapshot falls through; EMPTY has no datapack registry");
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void lastProviderWinsInRegistrationOrder() {
        ResourceLocation id = uniqueId("order");
        GunDefinition first = minimalDef("first");
        GunDefinition second = minimalDef("second");
        RegistrationHandle firstHandle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(id, first));
        RegistrationHandle secondHandle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(id, second));
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

            assertTrue(result.isPresent(), "the later of two providers declaring the same id resolves");
            assertSame(second, result.get(), "the provider registered last wins within the provider source");
        } finally {
            assertTrue(secondHandle.unregister());
            assertTrue(firstHandle.unregister());
        }
    }

    @Test
    void emptyEarlierProviderFallsThroughToLaterProvider() {
        ResourceLocation id = uniqueId("order_fallthrough");
        GunDefinition def = minimalDef("second_wins");
        RegistrationHandle emptyHandle = GunRegistry.registerGunDefinitionProvider(Map::of);
        RegistrationHandle defHandle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(id, def));
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

            assertTrue(result.isPresent(), "an empty earlier snapshot is skipped in favour of a later provider");
            assertSame(def, result.get());
        } finally {
            assertTrue(defHandle.unregister());
            assertTrue(emptyHandle.unregister());
        }
    }

    @Test
    void nullDefinitionMapIsRejectedAtRegistration() {
        GunDefinitionProvider nullMap = () -> null;
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> GunRegistry.registerGunDefinitionProvider(nullMap),
                "a null snapshot map must be rejected at the boundary");
        assertTrue(error.getMessage().contains("null definition map"));
        assertFalse(GunRegistry.getGunDefinitionProviders().contains(nullMap),
                "a rejected provider must not be registered");
    }

    @Test
    void throwingProviderIsRejectedAtRegistration() {
        ResourceLocation id = uniqueId("throwing");
        GunDefinitionProvider throwing = () -> {
            throw new IllegalStateException("provider exploded");
        };
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> GunRegistry.registerGunDefinitionProvider(throwing),
                "a provider that throws while supplying its initial snapshot is rejected");
        assertTrue(error.getMessage().contains("failed to supply its initial snapshot"));
        assertFalse(GunRegistry.getGunDefinitionProviders().contains(throwing));
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
    }

    @Test
    void nullProviderRegistrationRejected() {
        assertThrows(NullPointerException.class,
                () -> GunRegistry.registerGunDefinitionProvider(null),
                "null provider must be rejected at the boundary");
    }

    @Test
    void unregisteredIdStaysEmptyWithoutProviders() {
        // Regression: getGun behaviour is unchanged when no provider declares the id.
        ResourceLocation id = uniqueId("regression");

        Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

        assertTrue(result.isEmpty(), "an undeclared id resolves to empty (no provider, no datapack registry)");
    }

    @Test
    void providerDoesNotAnswerUndeclaredIds() {
        ResourceLocation registeredId = uniqueId("related");
        ResourceLocation otherId = uniqueId("other");
        GunDefinition def = minimalDef("related");
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(registeredId, def));
        try {
            Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, otherId);

            assertTrue(result.isEmpty(), "a snapshot provider must not answer ids outside its map");
            assertSame(def, GunRegistry.getGun(EMPTY, registeredId).orElseThrow());
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void providerListViewExposesRegisteredProviders() {
        GunDefinitionProvider p = Map::of;
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(p);
        try {
            List<GunDefinitionProvider> view = GunRegistry.getGunDefinitionProviders();

            assertTrue(view.contains(p), "the registration view contains the registered provider");
            assertThrows(UnsupportedOperationException.class, () -> view.add(p),
                    "the view is an immutable snapshot");
        } finally {
            assertTrue(handle.unregister());
        }
        assertFalse(GunRegistry.getGunDefinitionProviders().contains(p));
    }

    @Test
    void facadeRegistersProvider() {
        ResourceLocation id = uniqueId("facade");
        GunDefinition def = minimalDef("facade");
        ModularShootAPI.registerGunDefinitionProvider(() -> Map.of(id, def));

        Optional<GunDefinition> result = GunRegistry.getGun(EMPTY, id);

        assertTrue(result.isPresent(), "a provider registered through the facade resolves");
        assertSame(def, result.get(), "the facade forwards the provider's definition unchanged");
        assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
    }
}
