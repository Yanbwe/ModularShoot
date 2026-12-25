package org.yanbwe.modularshoot.client.tooltip;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.hasTranslation;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.plain;

/**
 * Localisation contract of the tooltip layer: both languages carry the same
 * keys, the keys referenced by the new code exist, removed hint keys stay
 * removed, and definition previews never leak raw {@code lang:} prefixes.
 */
class TooltipPreviewLocalizationTest {

    private static final Path LANG_DIR = Path.of("src/main/resources/assets/modularshoot/lang");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation TYPE_ID = ResourceLocation.parse("modularshoot:preview_barrel");

    private static Map<String, String> lang(String file) throws IOException {
        Path path = LANG_DIR.resolve(file);
        assertTrue(Files.isRegularFile(path), "missing language file " + path.toAbsolutePath());
        JsonObject obj = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        Map<String, String> out = new TreeMap<>();
        obj.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
        return out;
    }

    @Test
    void zhAndEnDefineTheSameKeysWithNonBlankValues() throws IOException {
        Map<String, String> zh = lang("zh_cn.json");
        Map<String, String> en = lang("en_us.json");

        assertEquals(new TreeSet<>(zh.keySet()), new TreeSet<>(en.keySet()),
                "zh_cn and en_us must stay key-for-key in sync");
        for (Map.Entry<String, String> e : zh.entrySet()) {
            assertFalse(e.getValue().isBlank(), "blank zh_cn value for " + e.getKey());
            assertFalse(en.get(e.getKey()).isBlank(), "blank en_us value for " + e.getKey());
        }
    }

    @Test
    void keysReferencedByTheTooltipLayersExistInBothLanguages() throws IOException {
        List<String> required = List.of(
                "modularshoot.tooltip.attribute_header",
                "modularshoot.tooltip.attribute_holder_note",
                "modularshoot.tooltip.attribute_base_note",
                "modularshoot.tooltip.trait_header",
                "modularshoot.tooltip.plugin_header",
                "modularshoot.tooltip.plugins_none",
                "modularshoot.tooltip.hint_ctrl_attributes",
                "modularshoot.tooltip.hint_alt_traits",
                "modularshoot.tooltip.hint_shift_expand_details",
                "modularshoot.tooltip.hint_shift_details",
                "modularshoot.tooltip.hint_shift_collapse_details",
                "modularshoot.tooltip.slot_count",
                "modularshoot.tooltip.locked_anchor",
                "modularshoot.tooltip.list_separator",
                "modularshoot.tooltip.tags_header",
                "modularshoot.tooltip.exclusive_group",
                "modularshoot.tooltip.install_hint",
                "modularshoot.tooltip.installable_to",
                "modularshoot.tooltip.unknown_type",
                "modularshoot.tooltip.degraded_plugin");
        for (String file : List.of("zh_cn.json", "en_us.json")) {
            Map<String, String> values = lang(file);
            for (String key : required) {
                assertTrue(values.containsKey(key), file + " is missing " + key);
            }
        }
    }

    @Test
    void removedHintKeysAreGoneFromBothLanguages() throws IOException {
        List<String> removed = List.of(
                "modularshoot.tooltip.hint_shift_plugins",
                "modularshoot.tooltip.hint_shift_collapse_tags",
                "modularshoot.tooltip.hint_shift_expand_tags");
        for (String file : List.of("zh_cn.json", "en_us.json")) {
            Map<String, String> values = lang(file);
            for (String key : removed) {
                assertFalse(values.containsKey(key), file + " still carries the retired key " + key);
            }
        }
    }

    @Test
    void deathMessageKeysExistWithTheirPlaceholders() throws IOException {
        for (String file : List.of("zh_cn.json", "en_us.json")) {
            Map<String, String> values = lang(file);
            String base = values.get("death.attack.bullet");
            String player = values.get("death.attack.bullet.player");
            String item = values.get("death.attack.bullet.item");
            assertTrue(base != null && base.contains("%1$s") && base.contains("%2$s"), file + " death.attack.bullet: " + base);
            assertTrue(player != null && player.contains("%1$s") && player.contains("%2$s"), file + " death.attack.bullet.player: " + player);
            assertTrue(item != null && item.contains("%1$s") && item.contains("%2$s") && item.contains("%3$s"),
                    file + " death.attack.bullet.item: " + item);
        }
    }

    @Test
    void exampleFragmentDescriptionsMatchTheirActualEffects() throws IOException {
        for (String file : List.of("zh_cn.json", "en_us.json")) {
            Map<String, String> values = lang(file);
            String guard = values.get("modularshoot.example.plugin.fragment_guard.desc");
            String hunting = values.get("modularshoot.example.plugin.fragment_hunting.desc");
            assertTrue(guard != null && !guard.isBlank(), file + " guard description");
            assertTrue(hunting != null && !hunting.isBlank(), file + " hunting description");
            assertFalse(guard.toLowerCase().contains("exclusive") || guard.contains("互斥"),
                    file + " guard description must not claim mutual exclusion: " + guard);
            assertTrue(hunting.contains("4"), file + " hunting description should state the 4-degree spread reduction: " + hunting);
        }
    }

    @Test
    void definitionPreviewRendersLangCategoryNamesAsTranslatableComponents() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, TYPE_ID, new PluginTypeDefinition(
                List.of(), 0, Optional.of("lang:modularshoot.example.plugin_type.barrel"), Optional.empty()));
        GunDefinition def = TestGun.definition(Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of(TYPE_ID, 2));

        List<Component> lines = TooltipBuilder.buildDefinitionPreview(def, access);

        assertEquals(2, lines.size());
        assertEquals("  <attribute.name.generic.attack_damage>: 7", plain(lines.get(0)));
        assertEquals("  <modularshoot.example.plugin_type.barrel> ×2", plain(lines.get(1)));
        assertTrue(hasTranslation(lines.get(1), "modularshoot.example.plugin_type.barrel"),
                "lang: category names must resolve through the translation key, not print the raw prefix");
        assertFalse(plain(lines.get(1)).contains("lang:"), plain(lines.get(1)));
        assertFalse(plain(lines.get(0)).contains("lang:"));
    }

    @Test
    void definitionPreviewShowsPlainCategoryNamesAndFallsBackToTheTypePath() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation named = ResourceLocation.parse("modularshoot:preview_named");
        ResourceLocation unnamed = ResourceLocation.parse("modularshoot:preview_unnamed");
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, named,
                new PluginTypeDefinition(List.of(), 0, Optional.of("Barrel"), Optional.empty()));
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, unnamed,
                new PluginTypeDefinition(List.of(), 0, Optional.empty(), Optional.empty()));
        GunDefinition namedDef = TestGun.definition(Map.of(), Map.of(), Map.of(named, 2));
        GunDefinition unnamedDef = TestGun.definition(Map.of(), Map.of(), Map.of(unnamed, 1));

        assertEquals(List.of("  Barrel ×2"),
                TooltipBuilder.buildDefinitionPreview(namedDef, access).stream().map(AttributeTooltipPlayerSideTest::plain).toList());
        assertEquals(List.of("  preview_unnamed ×1"),
                TooltipBuilder.buildDefinitionPreview(unnamedDef, access).stream().map(AttributeTooltipPlayerSideTest::plain).toList());
    }

    @Test
    void definitionPreviewIsEmptyWhenNothingIsDeclared() {
        TestRegistryAccess access = TestRegistryAccess.create();
        GunDefinition def = TestGun.defaultDefinition();
        assertTrue(TooltipBuilder.buildDefinitionPreview(def, access).isEmpty());
    }

    @Test
    void tooltipHintsDoNotShareKeysWithRemovedOnes() throws IOException {
        Map<String, String> en = lang("en_us.json");
        assertFalse(en.get("modularshoot.tooltip.hint_shift_expand_details").equals(en.get("modularshoot.tooltip.hint_shift_details")),
                "the bar-level Shift hint and the inline description hint carry different wording");
        assertTrue(en.get("modularshoot.tooltip.hint_shift_details").contains("Shift"));
        assertTrue(en.get("modularshoot.tooltip.hint_shift_collapse_details").contains("Shift"));
    }
}
