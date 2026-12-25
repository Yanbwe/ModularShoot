package org.yanbwe.modularshoot.registry;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginDefinitionProvider;
import org.yanbwe.modularshoot.plugin.PluginExtraValueService;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.plugin.TraitMergeService;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Definition generation contract for the three derived caches (plan WP-01,
 * §2.1): merged traits, aggregated extra values and computed attribute
 * modifiers must reflect Java API registration / re-registration /
 * unregistration and provider refresh even when the datapack registry
 * instance (the cache weak key) never changes.
 */
class DefinitionGenerationInvalidationTest {

    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation AUTO_FIRE = ResourceLocation.parse("modularshoot:auto_fire");
    private static final ResourceLocation RARITY = ResourceLocation.parse("modularshoot:rarity");
    private static final ResourceLocation TYPE = ResourceLocation.parse("modularshoot:type");

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    private static ResourceLocation uniqueId(String discriminator) {
        return ResourceLocation.parse("wptest:" + discriminator + "_" + UUID.randomUUID());
    }

    private static GunDefinition gunDef(Map<ResourceLocation, Boolean> traits,
            Map<ResourceLocation, Double> extraValues) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(),
                traits,
                Map.of(),
                Map.of(),
                Optional.empty(),
                Map.of(),
                extraValues,
                Optional.empty());
    }

    private static PluginDefinition pluginDef(boolean autoFire, double rarity, double modifierAmount) {
        return new PluginDefinition(
                List.of(),
                0,
                ResourceLocation.parse("modularshoot:textures/plugin/icon.png"),
                TextureScaleMode.AUTO,
                List.of(new PluginModifier(ATTACK_DAMAGE, PluginModifier.Operation.ADD, modifierAmount)),
                Map.of(AUTO_FIRE, autoFire),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(RARITY, rarity),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    private static final class MutableSnapshotPluginProvider implements PluginDefinitionProvider {
        private Map<ResourceLocation, PluginDefinition> definitions;

        MutableSnapshotPluginProvider(Map<ResourceLocation, PluginDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Map<ResourceLocation, PluginDefinition> getDefinitions() {
            return definitions;
        }
    }

    private static MappedRegistry<AttributeMeta> metas() {
        MappedRegistry<AttributeMeta> metas = new MappedRegistry<>(
                ModularShootRegistries.ATTRIBUTE_META_KEY, Lifecycle.stable());
        Registry.register(metas, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        return metas;
    }

    private static RegistryAccess access(MappedRegistry<PluginDefinition> plugins, MappedRegistry<AttributeMeta> metas) {
        return new RegistryAccess.ImmutableRegistryAccess(List.of(plugins, metas));
    }

    private static ItemStack gunStack(ResourceLocation gunId, List<ResourceLocation> pluginIds) {
        List<PluginInstance> instances = pluginIds.stream()
                .map(id -> new PluginInstance(id, UUID.randomUUID(), TYPE, false))
                .toList();
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                new GunData(gunId, UUID.randomUUID(), instances, 0, new CompoundTag()));
        return stack;
    }

    private static List<Double> pluginModifierAmounts(ItemStack stack) {
        ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) {
            return List.of();
        }
        return modifiers.modifiers().stream()
                .filter(entry -> entry.modifier().id().getPath().startsWith("plugin_"))
                .map(entry -> entry.modifier().amount())
                .toList();
    }

    private static void assertCacheDelta(String label, RegistryKeyedCache.Stats before,
            RegistryKeyedCache.Stats after, long expectedHits, long expectedMisses) {
        assertEquals(expectedHits, after.hits() - before.hits(), label + ": unexpected hits");
        assertEquals(expectedMisses, after.misses() - before.misses(), label + ": unexpected misses");
    }

    @Test
    void traitCacheReflectsJavaApiPluginRegistrationAndUnregistration() {
        ResourceLocation gunId = uniqueId("trait_gun");
        ResourceLocation pluginId = uniqueId("trait_plugin");
        RegistrationHandle gunHandle = GunRegistry.registerGun(gunId, gunDef(Map.of(), Map.of()));
        RegistrationHandle pluginHandle = null;
        try {
            MappedRegistry<PluginDefinition> plugins = new MappedRegistry<>(
                    ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
            RegistryAccess access = access(plugins, metas());
            ItemStack stack = gunStack(gunId, List.of(pluginId));
            RegistryKeyedCache.Stats beforeFirstRead = TraitMergeService.traitCacheStats();
            assertTrue(TraitMergeService.computeTraits(stack, access).isEmpty(),
                    "unregistered plugin contributes no traits");
            RegistryKeyedCache.Stats afterFirstRead = TraitMergeService.traitCacheStats();
            assertCacheDelta("first trait read computes the empty result", beforeFirstRead, afterFirstRead, 0, 1);
            assertTrue(TraitMergeService.computeTraits(stack, access).isEmpty());
            RegistryKeyedCache.Stats afterWarmRead = TraitMergeService.traitCacheStats();
            assertCacheDelta("repeated trait read hits the same generation entry", afterFirstRead, afterWarmRead, 1, 0);

            long before = DefinitionGeneration.current();
            pluginHandle = PluginRegistry.registerPlugin(pluginId, pluginDef(true, 0.0, 0.0));
            long afterRegister = DefinitionGeneration.current();
            assertTrue(afterRegister > before, "Java API registration must advance the generation");
            RegistryKeyedCache.Stats beforeRegisteredRead = TraitMergeService.traitCacheStats();
            assertEquals(Map.of(AUTO_FIRE, true), TraitMergeService.computeTraits(stack, access),
                    "cache must reflect the newly registered plugin without a registry swap");
            RegistryKeyedCache.Stats afterRegisteredRead = TraitMergeService.traitCacheStats();
            assertCacheDelta("old-generation trait entry is not hit after registration",
                    beforeRegisteredRead, afterRegisteredRead, 0, 1);
            assertEquals(Map.of(AUTO_FIRE, true), TraitMergeService.computeTraits(stack, access));
            RegistryKeyedCache.Stats afterRegisteredWarm = TraitMergeService.traitCacheStats();
            assertCacheDelta("repeated read of the new trait generation hits",
                    afterRegisteredRead, afterRegisteredWarm, 1, 0);

            assertTrue(pluginHandle.unregister());
            pluginHandle = null;
            long afterUnregister = DefinitionGeneration.current();
            assertTrue(afterUnregister > afterRegister, "unregistration must advance the generation");
            RegistryKeyedCache.Stats beforeUnregisteredRead = TraitMergeService.traitCacheStats();
            assertTrue(TraitMergeService.computeTraits(stack, access).isEmpty(),
                    "cache must drop traits of the unregistered plugin without a registry swap");
            RegistryKeyedCache.Stats afterUnregisteredRead = TraitMergeService.traitCacheStats();
            assertCacheDelta("old-generation trait entry is not hit after unregistration",
                    beforeUnregisteredRead, afterUnregisteredRead, 0, 1);
            assertTrue(TraitMergeService.computeTraits(stack, access).isEmpty());
            RegistryKeyedCache.Stats afterUnregisteredWarm = TraitMergeService.traitCacheStats();
            assertCacheDelta("repeated read after unregistration hits the new generation entry",
                    afterUnregisteredRead, afterUnregisteredWarm, 1, 0);
        } finally {
            if (pluginHandle != null) {
                pluginHandle.unregister();
            }
            gunHandle.unregister();
        }
    }

    @Test
    void extraValueCacheReflectsJavaApiReRegistrationAndUnregistration() {
        ResourceLocation gunId = uniqueId("extra_gun");
        ResourceLocation pluginId = uniqueId("extra_plugin");
        RegistrationHandle gunHandle = GunRegistry.registerGun(gunId,
                gunDef(Map.of(), Map.of(RARITY, 10.0)));
        RegistrationHandle firstHandle = null;
        RegistrationHandle secondHandle = null;
        try {
            MappedRegistry<PluginDefinition> plugins = new MappedRegistry<>(
                    ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
            RegistryAccess access = access(plugins, metas());
            ItemStack stack = gunStack(gunId, List.of(pluginId));
            RegistryKeyedCache.Stats beforeFirstRead = PluginExtraValueService.extraValueCacheStats();
            assertEquals(10.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9,
                    "without a plugin only the gun base extra value applies");
            RegistryKeyedCache.Stats afterFirstRead = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("first extra-value read computes the base result", beforeFirstRead, afterFirstRead, 0, 1);
            assertEquals(10.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9);
            RegistryKeyedCache.Stats afterWarmRead = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("repeated extra-value read hits the same generation entry",
                    afterFirstRead, afterWarmRead, 1, 0);

            long before = DefinitionGeneration.current();
            firstHandle = PluginRegistry.registerPlugin(pluginId, pluginDef(false, 5.0, 0.0));
            long afterFirst = DefinitionGeneration.current();
            assertTrue(afterFirst > before);
            RegistryKeyedCache.Stats beforeRegisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertEquals(15.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9);
            RegistryKeyedCache.Stats afterRegisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("old-generation extra-value entry is not hit after registration",
                    beforeRegisteredRead, afterRegisteredRead, 0, 1);
            assertEquals(15.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9);
            RegistryKeyedCache.Stats afterRegisteredWarm = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("repeated read of the new extra-value generation hits",
                    afterRegisteredRead, afterRegisteredWarm, 1, 0);

            secondHandle = PluginRegistry.registerPlugin(pluginId, pluginDef(false, 50.0, 0.0));
            long afterSecond = DefinitionGeneration.current();
            assertTrue(afterSecond > afterFirst, "re-registration must advance the generation");
            assertFalse(firstHandle.isActive(), "the superseded Java API handle becomes inert");
            RegistryKeyedCache.Stats beforeReregisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertEquals(60.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9,
                    "cache must reflect the newer definition of the same plugin id");
            RegistryKeyedCache.Stats afterReregisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("old-generation extra-value entry is not hit after re-registration",
                    beforeReregisteredRead, afterReregisteredRead, 0, 1);
            assertEquals(60.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9);
            RegistryKeyedCache.Stats afterReregisteredWarm = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("repeated read of the re-registered extra-value generation hits",
                    afterReregisteredRead, afterReregisteredWarm, 1, 0);

            assertTrue(secondHandle.unregister());
            secondHandle = null;
            RegistryKeyedCache.Stats beforeUnregisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertEquals(10.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9,
                    "unregistering the winner falls back to the gun base value");
            RegistryKeyedCache.Stats afterUnregisteredRead = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("old-generation extra-value entry is not hit after unregistration",
                    beforeUnregisteredRead, afterUnregisteredRead, 0, 1);
            assertEquals(10.0, PluginExtraValueService.get(stack, RARITY, access), 1e-9);
            RegistryKeyedCache.Stats afterUnregisteredWarm = PluginExtraValueService.extraValueCacheStats();
            assertCacheDelta("repeated read after unregistration hits the new extra-value generation entry",
                    afterUnregisteredRead, afterUnregisteredWarm, 1, 0);
        } finally {
            if (firstHandle != null) {
                firstHandle.unregister();
            }
            if (secondHandle != null) {
                secondHandle.unregister();
            }
            gunHandle.unregister();
        }
    }

    @Test
    void attributeModifierCacheReflectsProviderRefreshAndUnregistration() {
        ResourceLocation gunId = uniqueId("attr_gun");
        ResourceLocation pluginId = uniqueId("attr_plugin");
        RegistrationHandle gunHandle = GunRegistry.registerGun(gunId, gunDef(Map.of(), Map.of()));
        MutableSnapshotPluginProvider provider = new MutableSnapshotPluginProvider(
                Map.of(pluginId, pluginDef(false, 0.0, 1.0)));
        RegistrationHandle providerHandle = PluginRegistry.registerPluginDefinitionProvider(provider);
        try {
            // The datapack plugins registry instance stays the same for every call;
            // only the definition generation and the provider snapshot change.
            MappedRegistry<PluginDefinition> plugins = new MappedRegistry<>(
                    ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
            RegistryAccess access = access(plugins, metas());
            ItemStack stack = gunStack(gunId, List.of(pluginId));
            RegistryKeyedCache.Stats beforeFirstRead = AttributeModifierService.modifierCacheStats();
            AttributeModifierService.refreshModifiers(stack, access);
            assertEquals(List.of(1.0), pluginModifierAmounts(stack));
            RegistryKeyedCache.Stats afterFirstRead = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("first modifier read computes the provider value", beforeFirstRead, afterFirstRead, 0, 1);
            AttributeModifierService.refreshModifiers(stack, access);
            assertEquals(List.of(1.0), pluginModifierAmounts(stack));
            RegistryKeyedCache.Stats afterWarmRead = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("repeated modifier read hits the same generation entry",
                    afterFirstRead, afterWarmRead, 1, 0);

            long beforeRefresh = DefinitionGeneration.current();
            provider.definitions = Map.of(pluginId, pluginDef(false, 0.0, 2.5));
            assertTrue(providerHandle.refresh(), "refresh re-snapshots the provider");
            long afterRefresh = DefinitionGeneration.current();
            assertTrue(afterRefresh > beforeRefresh, "refresh must advance the generation");
            RegistryKeyedCache.Stats beforeRefreshedRead = AttributeModifierService.modifierCacheStats();
            AttributeModifierService.refreshModifiers(stack, access);
            assertEquals(List.of(2.5), pluginModifierAmounts(stack),
                    "cache must reflect the refreshed provider snapshot without a registry swap");
            RegistryKeyedCache.Stats afterRefreshedRead = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("old-generation modifier entry is not hit after provider refresh",
                    beforeRefreshedRead, afterRefreshedRead, 0, 1);
            AttributeModifierService.refreshModifiers(stack, access);
            assertEquals(List.of(2.5), pluginModifierAmounts(stack));
            RegistryKeyedCache.Stats afterRefreshedWarm = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("repeated read of the refreshed modifier generation hits",
                    afterRefreshedRead, afterRefreshedWarm, 1, 0);

            assertTrue(providerHandle.unregister());
            RegistryKeyedCache.Stats beforeUnregisteredRead = AttributeModifierService.modifierCacheStats();
            AttributeModifierService.refreshModifiers(stack, access);
            assertTrue(pluginModifierAmounts(stack).isEmpty(),
                    "plugin modifier must disappear after the provider is unregistered");
            RegistryKeyedCache.Stats afterUnregisteredRead = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("old-generation modifier entry is not hit after provider unregistration",
                    beforeUnregisteredRead, afterUnregisteredRead, 0, 1);
            AttributeModifierService.refreshModifiers(stack, access);
            assertTrue(pluginModifierAmounts(stack).isEmpty());
            RegistryKeyedCache.Stats afterUnregisteredWarm = AttributeModifierService.modifierCacheStats();
            assertCacheDelta("repeated read after provider unregistration hits the new modifier generation entry",
                    afterUnregisteredRead, afterUnregisteredWarm, 1, 0);
        } finally {
            providerHandle.unregister();
            gunHandle.unregister();
        }
    }
}
