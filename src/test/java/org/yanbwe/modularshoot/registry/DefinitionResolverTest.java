package org.yanbwe.modularshoot.registry;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.datapack.DiagnosticIssue;
import org.yanbwe.modularshoot.datapack.ValidationReport;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginDefinitionProvider;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.plugin.TraitMergeService;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source precedence, enumeration and lifecycle tests for the unified
 * {@link DefinitionResolver} (plan WP-01, §2.1).
 *
 * <p>Every test uses a fresh UUID-suffixed id and withdraws its registrations
 * in a {@code finally} block, so the process-wide Java API / provider lists
 * and the global validation report stay clean for other test classes.</p>
 */
class DefinitionResolverTest {

    private static final RegistryAccess EMPTY = RegistryAccess.EMPTY;

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureFrameworkItemsRegistered();
    }

    private static ResourceLocation uniqueId(String discriminator) {
        return ResourceLocation.parse("wptest:" + discriminator + "_" + UUID.randomUUID());
    }

    private static GunDefinition gun(String texturePath) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", texturePath),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(), Map.of(),
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    private static PluginDefinition plugin(int priority) {
        return plugin(priority, Map.of());
    }

    private static PluginDefinition plugin(int priority, Map<ResourceLocation, Boolean> traits) {
        return new PluginDefinition(
                List.of(),
                priority,
                ResourceLocation.parse("modularshoot:textures/plugin/icon.png"),
                TextureScaleMode.AUTO,
                List.of(new PluginModifier(ResourceLocation.parse("minecraft:generic.attack_damage"),
                        PluginModifier.Operation.ADD, 1.0)),
                traits,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    private static <T> RegistryAccess access(net.minecraft.resources.ResourceKey<? extends Registry<T>> key,
            Map<ResourceLocation, T> entries) {
        MappedRegistry<T> registry = new MappedRegistry<>(key, Lifecycle.stable());
        entries.forEach((id, value) -> Registry.register(registry, id, value));
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    private static List<DiagnosticIssue> conflictsFor(ResourceLocation id) {
        return ValidationReport.global().conflicts().stream()
                .filter(issue -> issue.id().equals(id))
                .toList();
    }

    /** Definitions-only provider: get(id) uses the interface default over getDefinitions(). */
    private static class SnapshotGunProvider implements GunDefinitionProvider {
        private Map<ResourceLocation, GunDefinition> definitions;
        private boolean fail;

        SnapshotGunProvider(Map<ResourceLocation, GunDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Map<ResourceLocation, GunDefinition> getDefinitions() {
            if (fail) {
                throw new IllegalStateException("boom");
            }
            return definitions;
        }
    }

    private static final class SnapshotPluginProvider implements PluginDefinitionProvider {
        private Map<ResourceLocation, PluginDefinition> definitions;

        SnapshotPluginProvider(Map<ResourceLocation, PluginDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Map<ResourceLocation, PluginDefinition> getDefinitions() {
            return definitions;
        }
    }

    // ---- Datapack only ----------------------------------------------------

    @Test
    void datapackOnlyDefinitionResolvesAndEnumeratesAsDatapackSource() {
        ResourceLocation id = uniqueId("dp");
        GunDefinition def = gun("dp");
        RegistryAccess access = access(ModularShootRegistries.GUNS_KEY, Map.of(id, def));

        ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(access, id).orElseThrow();
        assertEquals(DefinitionSource.DATAPACK, resolved.source());
        assertEquals(id, resolved.id());
        assertSame(def, resolved.value());
        assertSame(def, GunRegistry.getGun(access, id).orElseThrow());
        assertSame(def, GunRegistry.getGun(access, id, DefinitionSource.DATAPACK).orElseThrow());
        assertTrue(GunRegistry.getGun(access, id, DefinitionSource.JAVA_API).isEmpty());
        assertTrue(GunRegistry.getGun(access, id, DefinitionSource.PROVIDER).isEmpty());
        assertTrue(GunRegistry.getAllGunIds(access).contains(id));
        assertTrue(GunRegistry.getAllGunIds(access, DefinitionSource.DATAPACK).contains(id));
        assertFalse(GunRegistry.getAllGunIds(access, DefinitionSource.JAVA_API).contains(id));
        assertFalse(GunRegistry.getAllGunIds(access, DefinitionSource.PROVIDER).contains(id));
        assertTrue(conflictsFor(id).isEmpty(), "a single datapack source is not a conflict");
    }

    @Test
    void unknownIdResolvesToEmpty() {
        ResourceLocation id = uniqueId("missing");
        assertTrue(GunRegistry.getGunDefinition(EMPTY, id).isEmpty());
        assertTrue(PluginRegistry.getPluginDefinition(EMPTY, id).isEmpty());
        assertFalse(GunRegistry.getAllGunIds(EMPTY).contains(id));
        assertFalse(PluginRegistry.getAllPluginIds(EMPTY).contains(id));
    }

    // ---- Java API only ----------------------------------------------------

    @Test
    void javaApiGunIsResolvedEnumeratedAndWithdrawnByHandle() {
        ResourceLocation id = uniqueId("java_gun");
        GunDefinition def = gun("java_gun");
        RegistrationHandle handle = GunRegistry.registerGun(id, def);
        try {
            assertTrue(handle.isActive());
            assertEquals(id, handle.id());
            assertEquals(DefinitionSource.JAVA_API, handle.source());
            assertEquals("guns", handle.registryName());
            assertFalse(handle.refresh(), "a Java API registration has nothing to refresh");
            ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(EMPTY, id).orElseThrow();
            assertEquals(DefinitionSource.JAVA_API, resolved.source());
            assertSame(def, resolved.value());
            assertSame(def, GunRegistry.getGun(EMPTY, id).orElseThrow());
            assertSame(def, GunRegistry.getGun(EMPTY, id, DefinitionSource.JAVA_API).orElseThrow());
            assertTrue(GunRegistry.getGun(EMPTY, id, DefinitionSource.PROVIDER).isEmpty());
            assertTrue(GunRegistry.getAllGunIds(EMPTY).contains(id));
            assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.JAVA_API).contains(id));
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
            assertSame(def, GunRegistry.getJavaApiRegisteredGuns().get(id));
        } finally {
            assertTrue(handle.unregister());
        }
        assertFalse(handle.isActive());
        assertFalse(handle.unregister(), "second unregister must be a no-op");
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
        assertTrue(GunRegistry.getGunDefinition(EMPTY, id).isEmpty());
        assertFalse(GunRegistry.getAllGunIds(EMPTY).contains(id));
        assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.JAVA_API).contains(id));
        assertFalse(GunRegistry.getJavaApiRegisteredGuns().containsKey(id));
        assertTrue(conflictsFor(id).isEmpty());
    }

    @Test
    void javaApiPluginIsResolvedEnumeratedAndWithdrawnByHandle() {
        ResourceLocation id = uniqueId("java_plugin");
        PluginDefinition def = plugin(5);
        RegistrationHandle handle = PluginRegistry.registerPlugin(id, def);
        try {
            assertEquals(DefinitionSource.JAVA_API, handle.source());
            assertEquals("plugins", handle.registryName());
            ResolvedDefinition<PluginDefinition> resolved =
                    PluginRegistry.getPluginDefinition(EMPTY, id).orElseThrow();
            assertEquals(DefinitionSource.JAVA_API, resolved.source());
            assertSame(def, resolved.value());
            assertSame(def, PluginRegistry.getPlugin(EMPTY, id).orElseThrow());
            assertSame(def, PluginRegistry.getPlugin(EMPTY, id, DefinitionSource.JAVA_API).orElseThrow());
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY).contains(id));
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.JAVA_API).contains(id));
            assertFalse(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
            assertSame(def, PluginRegistry.getJavaApiRegisteredPlugins().get(id));
        } finally {
            assertTrue(handle.unregister());
        }
        assertTrue(PluginRegistry.getPlugin(EMPTY, id).isEmpty());
        assertFalse(PluginRegistry.getAllPluginIds(EMPTY).contains(id));
        assertFalse(PluginRegistry.getJavaApiRegisteredPlugins().containsKey(id));
        assertFalse(handle.unregister());
    }

    @Test
    void laterJavaApiRegistrationOfSameIdWinsAndReportsConflict() {
        ResourceLocation id = uniqueId("java_twice");
        GunDefinition first = gun("first");
        GunDefinition second = gun("second");
        RegistrationHandle firstHandle = GunRegistry.registerGun(id, first);
        RegistrationHandle secondHandle = null;
        try {
            secondHandle = GunRegistry.registerGun(id, second);
            assertSame(second, GunRegistry.getGun(EMPTY, id).orElseThrow());
            assertTrue(conflictsFor(id).stream().anyMatch(issue ->
                    issue.message().contains("later JAVA_API registration overrides an earlier JAVA_API")));
            // The superseded handle is inert: it cannot withdraw the newer registration.
            assertFalse(firstHandle.isActive());
            assertFalse(firstHandle.unregister(), "a superseded handle must not unregister the winner");
            assertSame(second, GunRegistry.getGun(EMPTY, id).orElseThrow());
        } finally {
            if (secondHandle != null) {
                secondHandle.unregister();
            }
        }
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
        assertTrue(conflictsFor(id).isEmpty());
    }

    // ---- Provider only ----------------------------------------------------

    @Test
    void snapshotGunProviderIsEnumerableResolvableAndUnregisterable() {
        ResourceLocation id = uniqueId("snap_gun");
        GunDefinition def = gun("snap_gun");
        SnapshotGunProvider provider = new SnapshotGunProvider(Map.of(id, def));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(provider);
        try {
            assertEquals(DefinitionSource.PROVIDER, handle.source());
            assertEquals("guns", handle.registryName());
            ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(EMPTY, id).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, resolved.source());
            assertSame(def, resolved.value());
            assertSame(def, GunRegistry.getGun(EMPTY, id).orElseThrow());
            assertSame(def, GunRegistry.getGun(EMPTY, id, DefinitionSource.PROVIDER).orElseThrow());
            assertTrue(GunRegistry.getGun(EMPTY, id, DefinitionSource.JAVA_API).isEmpty());
            assertTrue(GunRegistry.getAllGunIds(EMPTY).contains(id));
            assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.JAVA_API).contains(id));
            assertTrue(GunRegistry.getGunDefinitionProviders().contains(provider));
        } finally {
            assertTrue(handle.unregister());
        }
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
        assertFalse(GunRegistry.getAllGunIds(EMPTY).contains(id));
        assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
        assertFalse(GunRegistry.getGunDefinitionProviders().contains(provider));
        assertFalse(handle.unregister());
    }

    @Test
    void snapshotPluginProviderIsEnumerableResolvableAndUnregisterable() {
        ResourceLocation id = uniqueId("snap_plugin");
        PluginDefinition def = plugin(9);
        SnapshotPluginProvider provider = new SnapshotPluginProvider(Map.of(id, def));
        RegistrationHandle handle = PluginRegistry.registerPluginDefinitionProvider(provider);
        try {
            assertEquals(DefinitionSource.PROVIDER, handle.source());
            assertEquals("plugins", handle.registryName());
            ResolvedDefinition<PluginDefinition> resolved =
                    PluginRegistry.getPluginDefinition(EMPTY, id).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, resolved.source());
            assertSame(def, resolved.value());
            assertSame(def, PluginRegistry.getPlugin(EMPTY, id).orElseThrow());
            assertSame(def, PluginRegistry.getPlugin(EMPTY, id, DefinitionSource.PROVIDER).orElseThrow());
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY).contains(id));
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
            assertFalse(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.JAVA_API).contains(id));
            assertTrue(PluginRegistry.getPluginDefinitionProviders().contains(provider));
        } finally {
            assertTrue(handle.unregister());
        }
        assertTrue(PluginRegistry.getPlugin(EMPTY, id).isEmpty());
        assertFalse(PluginRegistry.getAllPluginIds(EMPTY).contains(id));
        assertFalse(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
        assertFalse(PluginRegistry.getPluginDefinitionProviders().contains(provider));
    }

    @Test
    void snapshotProviderGunIsMaterializedByCreateGunStack() {
        ResourceLocation id = uniqueId("provider_stack");
        GunDefinition def = gun("provider_stack");
        SnapshotGunProvider provider = new SnapshotGunProvider(Map.of(id, def));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(provider);
        try {
            // Without a resolvable definition createGunStack does not run applyModifiers,
            // so the stack keeps the vanilla default component (showInTooltip = true).
            ItemStack unresolved = GunRegistry.createGunStack(uniqueId("unresolved_stack"), UUID.randomUUID(), EMPTY);
            ItemAttributeModifiers unresolvedModifiers = unresolved.get(DataComponents.ATTRIBUTE_MODIFIERS);
            assertNotNull(unresolvedModifiers);
            assertTrue(unresolvedModifiers.showInTooltip(), "no definition was applied to the unresolved stack");

            ItemStack stack = GunRegistry.createGunStack(id, UUID.randomUUID(), EMPTY);
            GunData data = stack.get(ModularShootDataComponents.GUN_DATA.get());
            assertNotNull(data, "a provider-backed gun stack must carry gun_data");
            assertEquals(id, data.gunId());
            ItemAttributeModifiers applied = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
            assertNotNull(applied);
            assertFalse(applied.showInTooltip(),
                    "the resolved provider definition must have its item-side modifiers applied");
        } finally {
            handle.unregister();
        }
    }

    @Test
    void laterSnapshotProviderOfSameIdWinsAndReportsConflict() {
        ResourceLocation id = uniqueId("snap_twice");
        GunDefinition first = gun("snap_first");
        GunDefinition second = gun("snap_second");
        SnapshotGunProvider firstProvider = new SnapshotGunProvider(Map.of(id, first));
        SnapshotGunProvider secondProvider = new SnapshotGunProvider(Map.of(id, second));
        RegistrationHandle firstHandle = GunRegistry.registerGunDefinitionProvider(firstProvider);
        RegistrationHandle secondHandle = GunRegistry.registerGunDefinitionProvider(secondProvider);
        try {
            assertSame(second, GunRegistry.getGun(EMPTY, id).orElseThrow(), "later provider wins");
            List<DiagnosticIssue> issues = conflictsFor(id);
            assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("later PROVIDER registration")),
                    "provider-vs-provider override must be reported: " + issues);
            // Provider handles are independent: withdrawing the earlier one removes only itself.
            assertTrue(firstHandle.unregister(), "the earlier provider handle withdraws its own registration");
            assertSame(second, GunRegistry.getGun(EMPTY, id).orElseThrow(), "the later provider remains the winner");
            assertTrue(conflictsFor(id).isEmpty(), "no provider-vs-provider conflict remains after withdrawing one");
            assertFalse(firstHandle.unregister(), "a withdrawn provider handle is idempotent");
        } finally {
            secondHandle.unregister();
        }
        assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
        assertTrue(conflictsFor(id).isEmpty(), "conflicts must disappear when the provider is withdrawn");
    }

    @Test
    void everyRegisteredDefinitionProviderIsSnapshotBackedEnumerableAndRefreshable() {
        ResourceLocation gunId = uniqueId("lambda_gun");
        ResourceLocation pluginId = uniqueId("lambda_plugin");
        ResourceLocation traitId = ResourceLocation.fromNamespaceAndPath("wptest", "lambda_trait");
        GunDefinition firstGun = gun("lambda_gun_first");
        GunDefinition secondGun = gun("lambda_gun_second");
        PluginDefinition enabledPlugin = plugin(1, Map.of(traitId, true));
        PluginDefinition disabledPlugin = plugin(1, Map.of(traitId, false));
        AtomicReference<Map<ResourceLocation, GunDefinition>> gunSource =
                new AtomicReference<>(Map.of(gunId, firstGun));
        AtomicReference<Map<ResourceLocation, PluginDefinition>> pluginSource =
                new AtomicReference<>(Map.of(pluginId, enabledPlugin));
        // Definitions-only providers: only getDefinitions() is implemented, get(id) is the default.
        GunDefinitionProvider gunProvider = gunSource::get;
        PluginDefinitionProvider pluginProvider = pluginSource::get;
        RegistrationHandle gunHandle = GunRegistry.registerGunDefinitionProvider(gunProvider);
        RegistrationHandle pluginHandle = PluginRegistry.registerPluginDefinitionProvider(pluginProvider);
        try {
            ResolvedDefinition<GunDefinition> gunResolved =
                    GunRegistry.getGunDefinition(EMPTY, gunId).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, gunResolved.source());
            assertSame(firstGun, gunResolved.value());
            assertSame(firstGun, GunRegistry.getGun(EMPTY, gunId).orElseThrow());
            assertTrue(GunRegistry.getAllGunIds(EMPTY).contains(gunId));
            assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(gunId));
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.JAVA_API).contains(gunId));
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.DATAPACK).contains(gunId));
            assertTrue(GunRegistry.getGunDefinitionProviders().contains(gunProvider));

            ResolvedDefinition<PluginDefinition> pluginResolved =
                    PluginRegistry.getPluginDefinition(EMPTY, pluginId).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, pluginResolved.source());
            assertSame(enabledPlugin, pluginResolved.value());
            assertSame(enabledPlugin, PluginRegistry.getPlugin(EMPTY, pluginId).orElseThrow());
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY).contains(pluginId));
            assertTrue(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.PROVIDER).contains(pluginId));
            assertFalse(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.JAVA_API).contains(pluginId));
            assertFalse(PluginRegistry.getAllPluginIds(EMPTY, DefinitionSource.DATAPACK).contains(pluginId));
            assertTrue(PluginRegistry.getPluginDefinitionProviders().contains(pluginProvider));

            // A datapack entry with the same id loses to each provider and is reported as a conflict.
            RegistryAccess gunDatapackAccess = access(ModularShootRegistries.GUNS_KEY,
                    Map.of(gunId, gun("lambda_gun_datapack")));
            assertSame(firstGun, GunRegistry.getGun(gunDatapackAccess, gunId).orElseThrow());
            assertTrue(conflictsFor(gunId).stream()
                            .anyMatch(issue -> issue.message().contains("PROVIDER overrides DATAPACK")),
                    "gun provider override must be reported: " + conflictsFor(gunId));
            RegistryAccess pluginDatapackAccess = access(ModularShootRegistries.PLUGINS_KEY,
                    Map.of(pluginId, plugin(2)));
            assertSame(enabledPlugin, PluginRegistry.getPlugin(pluginDatapackAccess, pluginId).orElseThrow());
            assertTrue(conflictsFor(pluginId).stream()
                            .anyMatch(issue -> issue.message().contains("PROVIDER overrides DATAPACK")),
                    "plugin provider override must be reported: " + conflictsFor(pluginId));

            // Warm the derived trait cache through the provider-backed gun and plugin definitions.
            MappedRegistry<PluginDefinition> datapackPlugins = new MappedRegistry<>(
                    ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
            RegistryAccess cacheAccess = new RegistryAccess.ImmutableRegistryAccess(List.of(datapackPlugins));
            ItemStack stack = new ItemStack(Items.STICK);
            stack.set(ModularShootDataComponents.GUN_DATA.get(),
                    new GunData(gunId, UUID.randomUUID(),
                            List.of(new PluginInstance(pluginId, UUID.randomUUID(),
                                    ResourceLocation.parse("modularshoot:type"), false)),
                            0, new CompoundTag()));
            assertEquals(Map.of(traitId, true), TraitMergeService.computeTraits(stack, cacheAccess),
                    "provider definitions feed the derived trait cache");

            long beforeRefresh = DefinitionGeneration.current();
            pluginSource.set(Map.of(pluginId, disabledPlugin));
            assertTrue(pluginHandle.refresh(), "a definitions-only provider is refreshable");
            long afterRefresh = DefinitionGeneration.current();
            assertTrue(afterRefresh > beforeRefresh, "a successful refresh advances the generation");
            assertSame(disabledPlugin, PluginRegistry.getPlugin(EMPTY, pluginId).orElseThrow());
            assertEquals(Map.of(traitId, false), TraitMergeService.computeTraits(stack, cacheAccess),
                    "the derived cache must not reuse the previous generation after refresh");

            long beforeGunRefresh = DefinitionGeneration.current();
            gunSource.set(Map.of(gunId, secondGun));
            assertTrue(gunHandle.refresh(), "the gun provider is refreshable too");
            assertTrue(DefinitionGeneration.current() > beforeGunRefresh);
            assertSame(secondGun, GunRegistry.getGun(EMPTY, gunId).orElseThrow());
        } finally {
            assertTrue(gunHandle.unregister());
            assertTrue(pluginHandle.unregister());
        }
        assertTrue(GunRegistry.getGun(EMPTY, gunId).isEmpty());
        assertTrue(PluginRegistry.getPlugin(EMPTY, pluginId).isEmpty());
        assertTrue(conflictsFor(gunId).isEmpty());
        assertTrue(conflictsFor(pluginId).isEmpty());
    }

    @Test
    void providerRefreshReplacesSnapshotAndAdvancesGeneration() {
        ResourceLocation id = uniqueId("refresh");
        GunDefinition first = gun("refresh_first");
        GunDefinition second = gun("refresh_second");
        SnapshotGunProvider provider = new SnapshotGunProvider(new java.util.HashMap<>(Map.of(id, first)));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(provider);
        try {
            assertSame(first, GunRegistry.getGun(EMPTY, id).orElseThrow());
            // Mutating the map returned by the provider has no effect before refresh().
            provider.definitions = new java.util.HashMap<>(Map.of(id, second));
            assertSame(first, GunRegistry.getGun(EMPTY, id).orElseThrow(),
                    "provider definitions are snapshotted at registration");
            long beforeRefresh = DefinitionGeneration.current();
            assertTrue(handle.refresh());
            assertTrue(DefinitionGeneration.current() > beforeRefresh, "refresh must advance the generation");
            assertSame(second, GunRegistry.getGun(EMPTY, id).orElseThrow());
            assertSame(second, GunRegistry.getGun(EMPTY, id, DefinitionSource.PROVIDER).orElseThrow());
            assertTrue(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
            // Refreshing to an empty snapshot withdraws the id from enumeration.
            provider.definitions = new java.util.HashMap<>();
            long beforeEmptyRefresh = DefinitionGeneration.current();
            assertTrue(handle.refresh());
            assertTrue(DefinitionGeneration.current() > beforeEmptyRefresh);
            assertTrue(GunRegistry.getGun(EMPTY, id).isEmpty());
            assertFalse(GunRegistry.getAllGunIds(EMPTY, DefinitionSource.PROVIDER).contains(id));
        } finally {
            handle.unregister();
        }
    }

    @Test
    void failingProviderSnapshotKeepsPreviousSnapshot() {
        ResourceLocation id = uniqueId("failing_refresh");
        GunDefinition first = gun("failing_first");
        SnapshotGunProvider provider = new SnapshotGunProvider(Map.of(id, first));
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(provider);
        try {
            assertSame(first, GunRegistry.getGun(EMPTY, id).orElseThrow());
            // A provider that throws during refresh must not corrupt the active snapshot.
            provider.fail = true;
            long before = DefinitionGeneration.current();
            assertFalse(handle.refresh(), "a failed snapshot must report false");
            assertEquals(before, DefinitionGeneration.current(), "a failed refresh must not advance the generation");
            assertSame(first, GunRegistry.getGun(EMPTY, id).orElseThrow());
        } finally {
            handle.unregister();
        }
    }

    // ---- Cross-source precedence ------------------------------------------

    @Test
    void precedenceIsJavaApiThenProviderThenDatapack() {
        ResourceLocation id = uniqueId("precedence");
        GunDefinition datapackDef = gun("precedence_dp");
        GunDefinition providerDef = gun("precedence_provider");
        GunDefinition javaDef = gun("precedence_java");
        RegistryAccess access = access(ModularShootRegistries.GUNS_KEY, Map.of(id, datapackDef));
        SnapshotGunProvider provider = new SnapshotGunProvider(Map.of(id, providerDef));
        RegistrationHandle providerHandle = GunRegistry.registerGunDefinitionProvider(provider);
        RegistrationHandle javaHandle = null;
        try {
            // PROVIDER > DATAPACK
            ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(access, id).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, resolved.source());
            assertSame(providerDef, resolved.value());
            assertSame(providerDef, GunRegistry.getGun(access, id).orElseThrow());
            assertSame(datapackDef, GunRegistry.getGun(access, id, DefinitionSource.DATAPACK).orElseThrow());
            assertTrue(conflictsFor(id).stream().anyMatch(issue ->
                    issue.message().contains("PROVIDER overrides DATAPACK")),
                    "provider-over-datapack override must be reported: " + conflictsFor(id));
            assertTrue(conflictsFor(id).stream().allMatch(issue -> issue.severity() == DiagnosticIssue.Severity.WARN));

            // JAVA_API > PROVIDER > DATAPACK
            javaHandle = GunRegistry.registerGun(id, javaDef);
            resolved = GunRegistry.getGunDefinition(access, id).orElseThrow();
            assertEquals(DefinitionSource.JAVA_API, resolved.source());
            assertSame(javaDef, resolved.value());
            assertSame(javaDef, GunRegistry.getGun(access, id).orElseThrow());
            assertSame(javaDef, GunRegistry.getGun(access, id, DefinitionSource.JAVA_API).orElseThrow());
            assertSame(providerDef, GunRegistry.getGun(access, id, DefinitionSource.PROVIDER).orElseThrow());
            assertSame(datapackDef, GunRegistry.getGun(access, id, DefinitionSource.DATAPACK).orElseThrow());
            List<DiagnosticIssue> all = conflictsFor(id);
            assertTrue(all.stream().anyMatch(issue -> issue.message().contains("JAVA_API overrides PROVIDER")),
                    "java-over-provider override must be reported: " + all);
            assertTrue(all.stream().anyMatch(issue -> issue.message().contains("JAVA_API overrides DATAPACK")),
                    "java-over-datapack override must be reported: " + all);
            // While JAVA_API wins, the report describes the effective overrides (Java over
            // provider, Java over datapack); the lower-precedence provider-vs-datapack pair
            // is not listed until the Java registration is withdrawn.
            assertFalse(all.stream().anyMatch(issue -> issue.message().contains("PROVIDER overrides DATAPACK")),
                    "while JAVA_API wins the report lists only the effective overrides: " + all);
            // Enumeration contains the id exactly once regardless of how many sources define it.
            assertEquals(1L, GunRegistry.getAllGunIds(access).stream().filter(id::equals).count());
            assertTrue(GunRegistry.getAllGunIds(access, DefinitionSource.JAVA_API).contains(id));
            assertTrue(GunRegistry.getAllGunIds(access, DefinitionSource.PROVIDER).contains(id));
            assertTrue(GunRegistry.getAllGunIds(access, DefinitionSource.DATAPACK).contains(id));

            // Withdrawing Java API falls back to the provider.
            assertTrue(javaHandle.unregister());
            javaHandle = null;
            assertEquals(DefinitionSource.PROVIDER, GunRegistry.getGunDefinition(access, id).orElseThrow().source());
            assertSame(providerDef, GunRegistry.getGun(access, id).orElseThrow());
            assertFalse(conflictsFor(id).stream().anyMatch(issue -> issue.message().contains("JAVA_API")),
                    "Java API conflicts must be withdrawn with the registration");
            assertTrue(conflictsFor(id).stream().anyMatch(issue ->
                    issue.message().contains("PROVIDER overrides DATAPACK")));
        } finally {
            if (javaHandle != null) {
                javaHandle.unregister();
            }
            providerHandle.unregister();
        }
        // Withdrawing the provider falls back to the datapack, with no conflicts left.
        ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(access, id).orElseThrow();
        assertEquals(DefinitionSource.DATAPACK, resolved.source());
        assertSame(datapackDef, resolved.value());
        assertSame(datapackDef, GunRegistry.getGun(access, id).orElseThrow());
        assertTrue(conflictsFor(id).isEmpty(), "no conflicts remain when only the datapack defines the id");
        assertTrue(GunRegistry.getAllGunIds(access).contains(id));
        assertFalse(GunRegistry.getAllGunIds(access, DefinitionSource.PROVIDER).contains(id));
        assertFalse(GunRegistry.getAllGunIds(access, DefinitionSource.JAVA_API).contains(id));
    }

    @Test
    void pluginPrecedenceAndConflictCleanupMirrorGuns() {
        ResourceLocation id = uniqueId("plugin_precedence");
        PluginDefinition datapackDef = plugin(1);
        PluginDefinition providerDef = plugin(2);
        PluginDefinition javaDef = plugin(3);
        RegistryAccess access = access(ModularShootRegistries.PLUGINS_KEY, Map.of(id, datapackDef));
        SnapshotPluginProvider provider = new SnapshotPluginProvider(Map.of(id, providerDef));
        RegistrationHandle providerHandle = PluginRegistry.registerPluginDefinitionProvider(provider);
        RegistrationHandle javaHandle = null;
        try {
            ResolvedDefinition<PluginDefinition> resolved =
                    PluginRegistry.getPluginDefinition(access, id).orElseThrow();
            assertEquals(DefinitionSource.PROVIDER, resolved.source());
            assertSame(providerDef, resolved.value());
            assertTrue(conflictsFor(id).stream().anyMatch(issue -> issue.message().contains("PROVIDER overrides DATAPACK")));
            javaHandle = PluginRegistry.registerPlugin(id, javaDef);
            resolved = PluginRegistry.getPluginDefinition(access, id).orElseThrow();
            assertEquals(DefinitionSource.JAVA_API, resolved.source());
            assertSame(javaDef, resolved.value());
            assertSame(javaDef, PluginRegistry.getPlugin(access, id).orElseThrow());
            assertTrue(conflictsFor(id).stream().anyMatch(issue -> issue.message().contains("JAVA_API overrides PROVIDER")));
            assertTrue(conflictsFor(id).stream().anyMatch(issue -> issue.message().contains("JAVA_API overrides DATAPACK")));
        } finally {
            if (javaHandle != null) {
                javaHandle.unregister();
            }
            providerHandle.unregister();
        }
        assertEquals(DefinitionSource.DATAPACK,
                PluginRegistry.getPluginDefinition(access, id).orElseThrow().source());
        assertSame(datapackDef, PluginRegistry.getPlugin(access, id).orElseThrow());
        assertTrue(conflictsFor(id).isEmpty());
    }
}
