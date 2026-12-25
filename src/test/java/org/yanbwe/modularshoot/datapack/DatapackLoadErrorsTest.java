package org.yanbwe.modularshoot.datapack;

import com.mojang.serialization.Lifecycle;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Narrow filtering of registry loader errors: only framework entries are absorbed. */
class DatapackLoadErrorsTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void clearPending() {
        DatapackLoadErrors.clear();
    }

    @Test
    void filterRemovesOnlyFrameworkElementErrors() {
        ResourceKey<?> brokenGun = ResourceKey.create(ModularShootRegistries.GUNS_KEY,
                ResourceLocation.parse("mypack:broken_gun"));
        ResourceKey<?> vanillaItem = ResourceKey.create(Registries.ITEM,
                ResourceLocation.parse("mypack:broken_item"));
        ResourceKey<?> otherModRegistry = ResourceKey.create(
                ResourceKey.createRegistryKey(ResourceLocation.parse("othermod:custom")),
                ResourceLocation.parse("mypack:broken_custom"));
        ResourceKey<?> registryLevel = ResourceKey.createRegistryKey(
                ResourceLocation.parse("modularshoot:guns"));
        Map<ResourceKey<?>, Exception> errors = new LinkedHashMap<>();
        errors.put(brokenGun, new IllegalStateException("bad gun", new IllegalArgumentException("root cause")));
        errors.put(vanillaItem, new IllegalStateException("bad item"));
        errors.put(otherModRegistry, new IllegalStateException("bad custom"));
        errors.put(registryLevel, new IllegalStateException("registry level"));

        List<DatapackLoadErrors.LoadError> removed = DatapackLoadErrors.filter(errors);

        assertEquals(1, removed.size());
        assertEquals(ModularShootRegistries.GUNS_KEY.location(), removed.get(0).registry());
        assertEquals(ResourceLocation.parse("mypack:broken_gun"), removed.get(0).id());
        assertTrue(removed.get(0).message().contains("bad gun"));
        assertTrue(removed.get(0).message().contains("root cause"));
        assertEquals("data/mypack/modularshoot/guns/broken_gun.json", removed.get(0).filePath());
        assertEquals(3, errors.size(), "all non-framework errors stay in the loader map");
        assertTrue(errors.containsKey(vanillaItem));
        assertTrue(errors.containsKey(otherModRegistry));
        assertTrue(errors.containsKey(registryLevel));
        assertEquals(removed, DatapackLoadErrors.peek());
    }

    @Test
    void frameworkEntryKeyClassificationCoversAllTenRegistries() {
        for (ResourceLocation registryId : DatapackLoadErrors.frameworkRegistryIds()) {
            ResourceKey<?> key = ResourceKey.create(ResourceKey.createRegistryKey(registryId),
                    ResourceLocation.parse("mypack:entry"));
            assertTrue(DatapackLoadErrors.isFrameworkEntryKey(key), "expected framework key for " + registryId);
        }
        ResourceKey<?> vanilla = ResourceKey.create(Registries.ITEM,
                ResourceLocation.parse("minecraft:apple"));
        assertFalse(DatapackLoadErrors.isFrameworkEntryKey(vanilla));
        assertFalse(DatapackLoadErrors.isFrameworkEntryKey(null));
    }

    @Test
    void drainConsumesPendingErrorsOnce() {
        Map<ResourceKey<?>, Exception> errors = new LinkedHashMap<>();
        errors.put(ResourceKey.create(ModularShootRegistries.PLUGINS_KEY,
                ResourceLocation.parse("mypack:bad_plugin")), new RuntimeException("boom"));
        DatapackLoadErrors.filter(errors);
        assertTrue(errors.isEmpty());
        List<DatapackLoadErrors.LoadError> drained = DatapackLoadErrors.drain();
        assertEquals(1, drained.size());
        assertTrue(DatapackLoadErrors.peek().isEmpty());
        assertTrue(DatapackLoadErrors.drain().isEmpty());
    }

    @Test
    void eachLoaderInvocationReplacesThePreviousErrorBatch() {
        Map<ResourceKey<?>, Exception> first = new LinkedHashMap<>();
        first.put(ResourceKey.create(ModularShootRegistries.GUNS_KEY,
                ResourceLocation.parse("mypack:first_broken")), new RuntimeException("first"));
        DatapackLoadErrors.filter(first);
        assertEquals(1, DatapackLoadErrors.peek().size());

        Map<ResourceKey<?>, Exception> second = new LinkedHashMap<>();
        second.put(ResourceKey.create(Registries.ITEM,
                ResourceLocation.parse("mypack:vanilla_broken")), new RuntimeException("vanilla"));
        List<DatapackLoadErrors.LoadError> removed = DatapackLoadErrors.filter(second);
        assertTrue(removed.isEmpty());
        assertTrue(DatapackLoadErrors.peek().isEmpty(),
                "a later loader invocation must not inherit stale framework errors");
        assertEquals(1, second.size(), "vanilla errors stay fatal in the loader map");
    }
}
