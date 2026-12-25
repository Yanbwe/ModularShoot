package org.yanbwe.modularshoot.creative;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.neoforged.neoforge.common.util.InsertableLinkedOpenCustomHashSet;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the contents of the framework creative tab. The real example JSON is
 * decoded with the runtime codecs and registered in an isolated test registry,
 * then the production tab listener populates a real contents event: three guns
 * and seventeen plugins must produce exactly twenty distinct stacks, including
 * the mod-icon plugin and no extra bare showcase stack.
 */
class CreativeTabContentsTest {

    private static final String ROOT = "data/modularshoot/modularshoot/";
    private static final ResourceLocation MOD_ICON = id("mod_icon");

    private record Fixture(TestRegistryAccess access,
                           Map<ResourceLocation, GunDefinition> guns,
                           Map<ResourceLocation, PluginDefinition> plugins) {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static <T> Map<ResourceLocation, T> loadTable(String table, Codec<T> codec) throws Exception {
        List<String> names = new ArrayList<>();
        Enumeration<URL> roots = CreativeTabContentsTest.class.getClassLoader().getResources(ROOT + table);
        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            if (!"file".equals(root.getProtocol())) {
                continue;
            }
            File[] files = new File(root.toURI()).listFiles((dir, name) -> name.endsWith(".json"));
            if (files != null) {
                for (File file : files) {
                    names.add(file.getName());
                }
            }
        }
        names.sort(String::compareTo);
        Map<ResourceLocation, T> result = new TreeMap<>();
        for (String name : names) {
            String path = ROOT + table + "/" + name;
            try (InputStream in = CreativeTabContentsTest.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(in, "missing resource: " + path);
                var json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                T value = codec.decode(JsonOps.INSTANCE, json)
                        .getOrThrow(message -> new AssertionError("failed to decode " + path + ": " + message))
                        .getFirst();
                String fileName = name.substring(0, name.length() - ".json".length());
                result.put(id(fileName), value);
            }
        }
        return result;
    }


    private static Fixture fixture() throws Exception {
        Map<ResourceLocation, GunDefinition> guns = loadTable("guns", GunDefinition.CODEC);
        Map<ResourceLocation, PluginDefinition> plugins = loadTable("plugins", PluginDefinition.CODEC);
        TestRegistryAccess access = TestRegistryAccess.create();
        // Creating one component-bearing stack registers gun_data and plugin_data.
        TestRegistryAccess.ensureFrameworkItemsRegistered();
        guns.forEach((gunId, definition) -> access.register(ModularShootRegistries.GUNS_KEY, gunId, definition));
        plugins.forEach((pluginId, definition) -> access.register(ModularShootRegistries.PLUGINS_KEY, pluginId, definition));
        return new Fixture(access, guns, plugins);
    }

    private static BuildCreativeModeTabContentsEvent eventFor(ResourceKey<CreativeModeTab> key,
                                                               TestRegistryAccess access) {
        CreativeModeTab tab = CreativeModeTab.builder()
                .title(Component.translatable("modularshoot.creative_tab"))
                .icon(() -> new ItemStack(Items.STICK))
                .build();
        CreativeModeTab.ItemDisplayParameters parameters = new CreativeModeTab.ItemDisplayParameters(
                FeatureFlags.DEFAULT_FLAGS, true, access);
        // Mirror EventHooks: both collections compare stacks by item and components.
        var parent = new InsertableLinkedOpenCustomHashSet<ItemStack>(ItemStackLinkedSet.TYPE_AND_TAG);
        var search = new InsertableLinkedOpenCustomHashSet<ItemStack>(ItemStackLinkedSet.TYPE_AND_TAG);
        return new BuildCreativeModeTabContentsEvent(tab, key, parameters, parent, search);
    }

    @Test
    void exampleDatapackPopulatesOneDistinctStackPerGunAndPlugin() throws Exception {
        Fixture fixture = fixture();
        Set<ResourceLocation> expectedGuns = Set.of(id("blood_sword"), id("composite_cane"), id("peachwood_sword"));
        assertEquals(expectedGuns, fixture.guns().keySet());
        assertEquals(17, fixture.plugins().size(), "seventeen example plugins are registered");
        assertTrue(fixture.plugins().containsKey(MOD_ICON), "the mod-icon plugin is part of the example pack");
        assertEquals(expectedGuns, GunRegistry.getAllGunIds(fixture.access()),
                "the creative tab sees only the three example guns in a clean registry");
        assertEquals(fixture.plugins().keySet(), PluginRegistry.getAllPluginIds(fixture.access()),
                "the creative tab sees exactly the seventeen example plugins");

        BuildCreativeModeTabContentsEvent event = eventFor(ModularShootCreativeTabs.TAB_KEY, fixture.access());
        ModularShootCreativeTabs.onBuildCreativeTab(event);

        List<ItemStack> stacks = List.copyOf(event.getParentEntries());
        assertEquals(20, stacks.size(), "3 guns + 17 plugins = 20 stacks");
        assertEquals(20, event.getSearchEntries().size(), "every entry is visible in the search tab as well");
        Set<ResourceLocation> gunIds = new HashSet<>();
        Set<ResourceLocation> pluginIds = new HashSet<>();
        for (ItemStack stack : stacks) {
            assertEquals(1, stack.getCount(), "creative entries are single items");
            GunData gun = stack.get(ModularShootDataComponents.GUN_DATA.get());
            PluginData plugin = stack.get(ModularShootDataComponents.PLUGIN_DATA.get());
            assertTrue(gun != null ^ plugin != null,
                    "every stack is either a gun or a plugin; no bare showcase stack is added: " + stack);
            if (gun != null) {
                assertTrue(gunIds.add(gun.gunId()), "duplicate gun stack for " + gun.gunId());
                assertTrue(stack.has(DataComponents.ATTRIBUTE_MODIFIERS),
                        "the tab refreshes the attribute modifiers of " + gun.gunId());
            } else {
                assertTrue(pluginIds.add(plugin.pluginId()), "duplicate plugin stack for " + plugin.pluginId());
            }
        }
        assertEquals(expectedGuns, gunIds);
        assertEquals(fixture.plugins().keySet(), pluginIds);
        assertTrue(pluginIds.contains(MOD_ICON), "mod_icon appears exactly once, as a plugin stack");
    }

    @Test
    void otherCreativeTabsAreLeftUntouched() throws Exception {
        Fixture fixture = fixture();
        ResourceKey<CreativeModeTab> otherTab = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                ResourceLocation.withDefaultNamespace("ingredients"));
        BuildCreativeModeTabContentsEvent event = eventFor(otherTab, fixture.access());

        ModularShootCreativeTabs.onBuildCreativeTab(event);

        assertTrue(event.getParentEntries().isEmpty(), "another tab must not receive framework guns or plugins");
        assertTrue(event.getSearchEntries().isEmpty());
    }
}
