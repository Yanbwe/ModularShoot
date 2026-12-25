package org.yanbwe.modularshoot.datapack;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginDefinitionProvider;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Binding validation must accept targets supplied by any of the three
 * definition sources (plan WP-01: binding validation is an enumeration
 * consumer and reads the resolver union, not only the datapack registry).
 */
class ItemBindingValidatorSourceTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static ResourceLocation uniqueId(String discriminator) {
        return ResourceLocation.parse("wptest:" + discriminator + "_" + UUID.randomUUID());
    }

    private static GunDefinition gun(String path) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", path),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(), Map.of(),
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    private static PluginDefinition plugin() {
        return new PluginDefinition(
                List.of(), 0, ResourceLocation.parse("modularshoot:textures/plugin/icon.png"),
                TextureScaleMode.AUTO, List.of(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    private static <T> RegistryAccess access(net.minecraft.resources.ResourceKey<? extends Registry<T>> key,
            Map<ResourceLocation, T> entries) {
        MappedRegistry<T> registry = new MappedRegistry<>(key, Lifecycle.stable());
        entries.forEach((id, value) -> Registry.register(registry, id, value));
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    private static final class SnapshotGunProvider implements GunDefinitionProvider {
        private final Map<ResourceLocation, GunDefinition> definitions;

        SnapshotGunProvider(Map<ResourceLocation, GunDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Optional<GunDefinition> get(ResourceLocation gunId) {
            return Optional.ofNullable(definitions.get(gunId));
        }

        @Override
        public Map<ResourceLocation, GunDefinition> getDefinitions() {
            return definitions;
        }
    }

    private static final class SnapshotPluginProvider implements PluginDefinitionProvider {
        private final Map<ResourceLocation, PluginDefinition> definitions;

        SnapshotPluginProvider(Map<ResourceLocation, PluginDefinition> definitions) {
            this.definitions = definitions;
        }

        @Override
        public Optional<PluginDefinition> get(ResourceLocation pluginId) {
            return Optional.ofNullable(definitions.get(pluginId));
        }

        @Override
        public Map<ResourceLocation, PluginDefinition> getDefinitions() {
            return definitions;
        }
    }

    private static List<DiagnosticIssue> referenceWarningsFor(ResourceLocation bindingKey) {
        return ValidationReport.global().issuesWithCode(DiagnosticIssue.CODE_REFERENCE_WARNING).stream()
                .filter(issue -> bindingKey.equals(issue.id()))
                .toList();
    }

    @Test
    void gunBindingsAcceptDatapackJavaApiAndSnapshotProviderTargets() {
        ResourceLocation dpGun = uniqueId("dp_gun");
        ResourceLocation javaGun = uniqueId("java_gun");
        ResourceLocation providerGun = uniqueId("provider_gun");
        ResourceLocation dpBinding = uniqueId("dp_bind");
        ResourceLocation javaBinding = uniqueId("java_bind");
        ResourceLocation providerBinding = uniqueId("provider_bind");
        List<ResourceLocation> keys = List.of(dpBinding, javaBinding, providerBinding);
        ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        RegistryAccess access = access(ModularShootRegistries.GUNS_KEY, Map.of(dpGun, gun("dp")));
        RegistrationHandle javaHandle = GunRegistry.registerGun(javaGun, gun("java"));
        RegistrationHandle providerHandle = GunRegistry.registerGunDefinitionProvider(
                new SnapshotGunProvider(Map.of(providerGun, gun("provider"))));
        try {
            ItemBindingValidator.validateGunBindings(access, Map.of(
                    dpBinding, new GunItemBinding(ResourceLocation.parse("minecraft:apple"), dpGun),
                    javaBinding, new GunItemBinding(ResourceLocation.parse("minecraft:stone"), javaGun),
                    providerBinding, new GunItemBinding(ResourceLocation.parse("minecraft:dirt"), providerGun)));
            for (ResourceLocation key : keys) {
                List<DiagnosticIssue> warnings = referenceWarningsFor(key);
                assertFalse(warnings.stream().anyMatch(issue -> issue.message().contains("Bound gun not found")),
                        "known gun target must not be reported as missing for " + key + ": " + warnings);
            }
        } finally {
            javaHandle.unregister();
            providerHandle.unregister();
            ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        }
    }

    @Test
    void pluginBindingsAcceptDatapackJavaApiAndSnapshotProviderTargets() {
        ResourceLocation dpPlugin = uniqueId("dp_plugin");
        ResourceLocation javaPlugin = uniqueId("java_plugin");
        ResourceLocation providerPlugin = uniqueId("provider_plugin");
        ResourceLocation dpBinding = uniqueId("dp_pbind");
        ResourceLocation javaBinding = uniqueId("java_pbind");
        ResourceLocation providerBinding = uniqueId("provider_pbind");
        List<ResourceLocation> keys = List.of(dpBinding, javaBinding, providerBinding);
        ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        RegistryAccess access = access(ModularShootRegistries.PLUGINS_KEY, Map.of(dpPlugin, plugin()));
        RegistrationHandle javaHandle = PluginRegistry.registerPlugin(javaPlugin, plugin());
        RegistrationHandle providerHandle = PluginRegistry.registerPluginDefinitionProvider(
                new SnapshotPluginProvider(Map.of(providerPlugin, plugin())));
        try {
            ItemBindingValidator.validatePluginBindings(access, Map.of(
                    dpBinding, new PluginItemBinding(ResourceLocation.parse("minecraft:apple"), dpPlugin),
                    javaBinding, new PluginItemBinding(ResourceLocation.parse("minecraft:stone"), javaPlugin),
                    providerBinding, new PluginItemBinding(ResourceLocation.parse("minecraft:dirt"), providerPlugin)));
            for (ResourceLocation key : keys) {
                List<DiagnosticIssue> warnings = referenceWarningsFor(key);
                assertFalse(warnings.stream().anyMatch(issue -> issue.message().contains("Bound plugin not found")),
                        "known plugin target must not be reported as missing for " + key + ": " + warnings);
            }
        } finally {
            javaHandle.unregister();
            providerHandle.unregister();
            ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        }
    }

    @Test
    void unknownBindingTargetsStillProduceReferenceWarnings() {
        ResourceLocation unknownGun = uniqueId("unknown_gun");
        ResourceLocation unknownPlugin = uniqueId("unknown_plugin");
        ResourceLocation gunBinding = uniqueId("unknown_gun_bind");
        ResourceLocation pluginBinding = uniqueId("unknown_plugin_bind");
        List<ResourceLocation> keys = List.of(gunBinding, pluginBinding);
        ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        try {
            ItemBindingValidator.validateGunBindings(RegistryAccess.EMPTY, Map.of(
                    gunBinding, new GunItemBinding(ResourceLocation.parse("minecraft:apple"), unknownGun)));
            ItemBindingValidator.validatePluginBindings(RegistryAccess.EMPTY, Map.of(
                    pluginBinding, new PluginItemBinding(ResourceLocation.parse("minecraft:stone"), unknownPlugin)));
            assertTrue(referenceWarningsFor(gunBinding).stream().anyMatch(issue ->
                    issue.message().equals("Bound gun not found: " + unknownGun)),
                    "unregistered gun target must still warn");
            assertTrue(referenceWarningsFor(pluginBinding).stream().anyMatch(issue ->
                    issue.message().equals("Bound plugin not found: " + unknownPlugin)),
                    "unregistered plugin target must still warn");
        } finally {
            ValidationReport.global().removeIf(issue -> keys.contains(issue.id()));
        }
    }
}
