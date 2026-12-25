package org.yanbwe.modularshoot.plugin;

import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the plugin Java registration channels (审查 E1 — 与枪械侧
 * {@code GunRegistry.registerGun}/{@code registerGunDefinitionProvider} 对称):
 * static {@link PluginRegistry#registerPlugin} definitions win over datapack
 * entries with the same id, and snapshot providers expose enumerable
 * definitions through {@link PluginDefinitionProvider#getDefinitions()}.
 */
class PluginRegistryJavaApiTest {

    private static final ResourceLocation CLASH_ID =
            ResourceLocation.parse("e1test:clash_plugin");
    private static final ResourceLocation JAVA_ONLY_ID =
            ResourceLocation.parse("e1test:java_only_plugin");
    private static final ResourceLocation DYNAMIC_ID =
            ResourceLocation.parse("e1test:dynamic_plugin");

    /** A plugin definition carrying the given priority as a marker. */
    private static PluginDefinition pluginDef(int priorityMarker) {
        return new PluginDefinition(
                List.of(),
                priorityMarker,
                ResourceLocation.parse("m:icon"),
                TextureScaleMode.AUTO,
                List.of(),
                Map.of(),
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

    /** A datapack registry view containing the given plugin entries. */
    private static RegistryAccess access(Map<ResourceLocation, PluginDefinition> plugins) {
        MappedRegistry<PluginDefinition> registry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        plugins.forEach((id, def) -> Registry.register(registry, id, def));
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    @Test
    void javaApiDefinitionWinsOverDatapackEntry() {
        PluginDefinition javaDef = pluginDef(111);
        RegistrationHandle handle = PluginRegistry.registerPlugin(CLASH_ID, javaDef);
        try {
            RegistryAccess access = access(Map.of(CLASH_ID, pluginDef(222)));

            assertEquals(javaDef, PluginRegistry.getPlugin(access, CLASH_ID).orElse(null),
                    "Java-API-registered plugins must take priority over datapack entries (审查 E1)");
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void javaApiDefinitionResolvesWithoutDatapackEntryAndIsEnumerated() {
        PluginDefinition javaDef = pluginDef(333);
        RegistrationHandle handle = PluginRegistry.registerPlugin(JAVA_ONLY_ID, javaDef);
        try {
            RegistryAccess empty = access(Map.of());

            assertEquals(javaDef, PluginRegistry.getPlugin(empty, JAVA_ONLY_ID).orElse(null),
                    "Java-API plugins resolve even when the datapack registry lacks the id");
            assertTrue(PluginRegistry.getAllPluginIds(empty).contains(JAVA_ONLY_ID),
                    "getAllPluginIds must include Java-API ids");
        } finally {
            assertTrue(handle.unregister());
        }
    }

    @Test
    void snapshotProviderResolvesAndIsEnumeratedBySource() {
        PluginDefinition providedDef = pluginDef(444);
        RegistrationHandle handle = PluginRegistry.registerPluginDefinitionProvider(
                () -> Map.of(DYNAMIC_ID, providedDef));
        try {
            RegistryAccess empty = access(Map.of());

            assertEquals(providedDef, PluginRegistry.getPlugin(empty, DYNAMIC_ID).orElse(null),
                    "a definitions-only provider resolves its declared ids (审查 E1)");
            assertTrue(PluginRegistry.getAllPluginIds(empty).contains(DYNAMIC_ID),
                    "provider definitions are enumerable");
            assertTrue(PluginRegistry.getAllPluginIds(empty, DefinitionSource.PROVIDER).contains(DYNAMIC_ID),
                    "provider definitions are enumerated under the PROVIDER source");
            assertEquals(providedDef,
                    PluginRegistry.getPlugin(empty, DYNAMIC_ID, DefinitionSource.PROVIDER).orElse(null));
        } finally {
            assertTrue(handle.unregister());
        }
        assertTrue(PluginRegistry.getPlugin(access(Map.of()), DYNAMIC_ID).isEmpty(),
                "unregistering the provider removes its definitions");
    }

    @Test
    void throwingProviderIsRejectedAtRegistration() {
        ResourceLocation faulty = ResourceLocation.parse("e1test:faulty_plugin");
        PluginDefinitionProvider throwing = () -> {
            throw new IllegalStateException("deliberate test failure");
        };
        assertThrows(IllegalArgumentException.class,
                () -> PluginRegistry.registerPluginDefinitionProvider(throwing),
                "a provider that fails to supply its initial snapshot is rejected at registration");

        assertTrue(PluginRegistry.getPlugin(access(Map.of()), faulty).isEmpty(),
                "a rejected provider registers nothing and the id stays unresolved");
    }
}
