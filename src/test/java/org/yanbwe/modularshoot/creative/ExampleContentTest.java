package org.yanbwe.modularshoot.creative;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the shipped example datapack against drifting back into demo-only
 * or dangling content.
 *
 * <p>These checks read the real JSON and PNG resources from the test
 * classpath: the example pack must contain only content that is actually
 * usable (3 guns, 17 plugins, 4 slot types, no unused states or shooters),
 * every plugin must fit at least one slot of an example gun, every icon must
 * exist, every example name/description must resolve in both languages, and
 * no demo-only extra value or single-member exclusive group may remain.</p>
 */
class ExampleContentTest {

    private static final String ROOT = "data/modularshoot/modularshoot/";

    // ---- resource helpers ------------------------------------------------

    private static List<String> tableFiles(String table) throws Exception {
        List<String> names = new ArrayList<>();
        Enumeration<URL> roots = ExampleContentTest.class.getClassLoader().getResources(ROOT + table);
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
        return names;
    }

    private static Map<String, JsonObject> table(String table) throws Exception {
        Map<String, JsonObject> out = new TreeMap<>();
        for (String name : tableFiles(table)) {
            String id = name.substring(0, name.length() - ".json".length());
            out.put(id, load(ROOT + table + "/" + name));
        }
        return out;
    }

    private static JsonObject load(String path) throws Exception {
        InputStream in = ExampleContentTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, "missing resource: " + path);
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static boolean assetExists(String resourceLocation) throws Exception {
        int colon = resourceLocation.indexOf(':');
        assertTrue(colon > 0, "not a namespaced id: " + resourceLocation);
        String namespace = resourceLocation.substring(0, colon);
        String path = resourceLocation.substring(colon + 1);
        try (InputStream in = ExampleContentTest.class.getClassLoader()
                .getResourceAsStream("assets/" + namespace + "/" + path)) {
            return in != null;
        }
    }

    private static String stripNamespace(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(colon + 1);
    }

    private static Set<String> strings(JsonArray array) {
        Set<String> out = new LinkedHashSet<>();
        for (JsonElement element : array) {
            out.add(element.getAsString());
        }
        return out;
    }

    private static Set<String> keys(JsonObject object) {
        return object == null ? Set.of() : new LinkedHashSet<>(object.keySet());
    }

    private static String langKey(String field) {
        assertTrue(field.startsWith("lang:"), "example text must be a lang key, got: " + field);
        return field.substring("lang:".length());
    }

    private static JsonObject modifier(JsonObject plugin, String attribute) {
        for (JsonElement element : plugin.getAsJsonArray("modifiers")) {
            JsonObject modifier = element.getAsJsonObject();
            if (attribute.equals(modifier.get("attribute").getAsString())) {
                return modifier;
            }
        }
        throw new AssertionError("plugin does not declare a modifier for " + attribute);
    }

    private static void assertMultiply(JsonObject plugin, String attribute, double value) {
        JsonObject modifier = modifier(plugin, attribute);
        assertEquals("multiply", modifier.get("operation").getAsString(), attribute + " operation");
        assertEquals(value, modifier.get("value").getAsDouble(), 1.0E-9, attribute + " value");
    }

    // ---- content ---------------------------------------------------------

    @Test
    void examplePackMatchesTheDocumentedCounts() throws Exception {
        Map<String, JsonObject> guns = table("guns");
        Map<String, JsonObject> plugins = table("plugins");
        Map<String, JsonObject> types = table("plugin_types");
        assertEquals(Set.of("blood_sword", "composite_cane", "peachwood_sword"), guns.keySet(),
                "three example guns are shipped");
        assertEquals(17, plugins.size(), "seventeen example plugins are shipped (incl. mod_icon)");
        assertEquals(Set.of("barrel", "example_magic", "example_melee", "example_support"), types.keySet(),
                "only slot types used by an example gun are shipped");
        assertTrue(table("states").isEmpty(), "no example gun uses a state, so no state definition is shipped");
        assertTrue(table("shooters").isEmpty(), "no example gun references a shooter, so none is shipped");
        assertFalse(table("traits").isEmpty(), "example plugins still reference the shipped traits");
        assertFalse(table("variants").isEmpty(), "example guns still reference the shipped variants");
    }

    @Test
    void everyPluginMatchesASlotOnAtLeastOneExampleGun() throws Exception {
        Map<String, JsonObject> types = table("plugin_types");
        Map<String, JsonObject> guns = table("guns");
        Set<String> reachableTags = new LinkedHashSet<>();
        for (JsonObject gun : guns.values()) {
            for (String slot : keys(gun.getAsJsonObject("slots"))) {
                JsonObject type = types.get(stripNamespace(slot));
                assertNotNull(type, "gun slot references a missing plugin type: " + slot);
                reachableTags.addAll(strings(type.getAsJsonArray("tags")));
            }
        }
        assertFalse(reachableTags.isEmpty(), "example guns expose at least one tagged slot");
        for (Map.Entry<String, JsonObject> entry : table("plugins").entrySet()) {
            Set<String> pluginTags = strings(entry.getValue().getAsJsonArray("tags"));
            assertTrue(pluginTags.stream().anyMatch(reachableTags::contains),
                    "plugin " + entry.getKey() + " cannot be installed on any example gun; tags=" + pluginTags
                            + " reachable=" + reachableTags);
        }
    }

    @Test
    void everyExampleTextureExists() throws Exception {
        for (Map.Entry<String, JsonObject> entry : table("plugins").entrySet()) {
            JsonObject plugin = entry.getValue();
            String icon = plugin.get("item_icon").getAsString();
            assertTrue(assetExists(icon), "missing icon for plugin " + entry.getKey() + ": " + icon);
            if (plugin.has("texture_overlay")) {
                String overlay = plugin.getAsJsonObject("texture_overlay").get("texture").getAsString();
                assertTrue(assetExists(overlay), "missing overlay texture for " + entry.getKey() + ": " + overlay);
            }
        }
        for (Map.Entry<String, JsonObject> entry : table("guns").entrySet()) {
            String texture = entry.getValue().get("texture").getAsString();
            assertTrue(assetExists(texture), "missing gun texture for " + entry.getKey() + ": " + texture);
        }
    }

    @Test
    void exampleNamesAndDescriptionsAreLocalisedInBothLanguages() throws Exception {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        assertEquals(zh.keySet(), en.keySet(), "zh_cn and en_us must define exactly the same keys");
        Map<String, JsonObject> plugins = table("plugins");
        Set<String> pluginNameKeys = new LinkedHashSet<>();
        Set<String> pluginBriefKeys = new LinkedHashSet<>();
        Set<String> pluginDescKeys = new LinkedHashSet<>();
        for (Map.Entry<String, JsonObject> entry : plugins.entrySet()) {
            JsonObject plugin = entry.getValue();
            String base = "modularshoot.example.plugin." + entry.getKey();
            String nameKey = langKey(plugin.get("name").getAsString());
            String briefKey = langKey(plugin.get("brief").getAsString());
            String descKey = langKey(plugin.get("description").getAsString());
            assertEquals(base, nameKey);
            assertEquals(base + ".brief", briefKey);
            assertEquals(base + ".desc", descKey);
            pluginNameKeys.add(nameKey);
            pluginBriefKeys.add(briefKey);
            pluginDescKeys.add(descKey);
        }
        Set<String> zhNameKeys = new TreeSet<>();
        Set<String> zhBriefKeys = new TreeSet<>();
        Set<String> zhDescKeys = new TreeSet<>();
        for (String key : zh.keySet()) {
            if (!key.startsWith("modularshoot.example.plugin.")) {
                continue;
            }
            if (key.endsWith(".brief")) {
                zhBriefKeys.add(key);
            } else if (key.endsWith(".desc")) {
                zhDescKeys.add(key);
            } else {
                zhNameKeys.add(key);
            }
        }
        assertEquals(new TreeSet<>(pluginNameKeys), zhNameKeys, "every shipped plugin name key belongs to a shipped plugin");
        assertEquals(new TreeSet<>(pluginBriefKeys), zhBriefKeys);
        assertEquals(new TreeSet<>(pluginDescKeys), zhDescKeys);
        for (String key : zh.keySet()) {
            if (key.startsWith("modularshoot.example.")) {
                assertFalse(key.contains("fragment_healing") || key.contains("fragment_shining"),
                        "renamed plugins must not leave old language keys behind: " + key);
            }
            assertTrue(!key.equals("modularshoot.example.plugin_type.accessory")
                    && !key.equals("modularshoot.example.plugin_type.example_gun")
                    && !key.startsWith("modularshoot.example.state.visual_killstreak"),
                    "removed example content must not leave language keys behind: " + key);
        }
        for (Map.Entry<String, JsonObject> entry : table("guns").entrySet()) {
            String key = langKey(entry.getValue().get("name").getAsString());
            assertTrue(zh.containsKey(key), "gun name key missing: " + key);
        }
        for (Map.Entry<String, JsonObject> entry : table("plugin_types").entrySet()) {
            String key = langKey(entry.getValue().get("name").getAsString());
            assertTrue(zh.containsKey(key), "plugin type name key missing: " + key);
        }
        for (Map.Entry<String, JsonObject> entry : table("traits").entrySet()) {
            JsonObject trait = entry.getValue();
            for (String field : List.of("name", "brief", "description")) {
                String key = langKey(trait.get(field).getAsString());
                assertTrue(zh.containsKey(key), "trait " + field + " key missing: " + key);
            }
        }
    }

    @Test
    void exampleDescriptionsStateTheirRealNumericEffects() throws Exception {
        Map<String, JsonObject> plugins = table("plugins");
        JsonObject guard = plugins.get("fragment_guard");
        for (String attribute : List.of("modularshoot:accuracy_yaw", "modularshoot:accuracy_pitch")) {
            // "multiply" adds value * base to the base, so halving spread needs -0.5, not +0.5.
            assertMultiply(guard, attribute, -0.5);
        }
        assertMultiply(plugins.get("fragment_gilded"), "modularshoot:bullet_size", 0.2);
        assertMultiply(plugins.get("fragment_fire"), "modularshoot:hit_damage", 0.2);
        assertMultiply(plugins.get("fragment_ice"), "modularshoot:bullet_speed", 0.3);
        assertMultiply(plugins.get("fragment_special"), "modularshoot:fire_rate", 0.2);
        assertMultiply(plugins.get("fragment_special"), "modularshoot:hit_damage", 0.2);
        assertEquals(4.0, plugins.get("fragment_special").getAsJsonObject("extra_values")
                .get("modularrarity:rarity").getAsDouble(), 1.0E-9, "the special shard contributes 4 rarity");

        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (Map.Entry<String, Map<String, String>> language : Map.of("zh_cn", zh, "en_us", en).entrySet()) {
            String file = language.getKey();
            Map<String, String> values = language.getValue();
            String guardText = values.get("modularshoot.example.plugin.fragment_guard.desc");
            assertTrue(guardText.contains("减半") || guardText.toLowerCase().contains("halved"),
                    file + " guard must still describe the real halving effect: " + guardText);
            String specialText = values.get("modularshoot.example.plugin.fragment_special.desc");
            assertTrue(specialText.contains("20%"), file + " special percentages: " + specialText);
            assertTrue(specialText.contains("稀有度 +4") || specialText.contains("rarity +4"),
                    file + " special rarity must match extra_values: " + specialText);
            assertFalse(specialText.contains("+5"), file + " special must not claim the retired demo rarity: " + specialText);
            String gildedText = values.get("modularshoot.example.plugin.fragment_gilded.desc");
            assertTrue(gildedText.contains("20%"), file + " gilded bullet size percentage: " + gildedText);
            assertFalse(gildedText.contains("更亮") || gildedText.toLowerCase().contains("brighter"),
                    file + " gilded has no brightness modifier: " + gildedText);
            String fireText = values.get("modularshoot.example.plugin.fragment_fire.desc");
            assertTrue(fireText.contains("20%") && fireText.contains("33%"), file + " fire numbers: " + fireText);
            assertTrue(fireText.contains("复合手杖") || fireText.contains("Composite Cane"),
                    file + " fire must explain the native fireball gun: " + fireText);
            String iceText = values.get("modularshoot.example.plugin.fragment_ice.desc");
            assertTrue(iceText.contains("30%") && iceText.contains("33%") && iceText.contains("50%"),
                    file + " ice numbers: " + iceText);
            assertTrue(iceText.contains("复合手杖") || iceText.contains("Composite Cane"),
                    file + " ice must explain the native fireball gun: " + iceText);
        }
    }

    @Test
    void demoOnlyValuesAndDanglingExclusiveGroupsAreGone() throws Exception {
        for (String table : List.of("guns", "plugins", "plugin_types", "traits", "variants")) {
            for (String name : tableFiles(table)) {
                String text = new String(ExampleContentTest.class.getClassLoader()
                        .getResourceAsStream(ROOT + table + "/" + name).readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(text.contains("demo_rarity"), table + "/" + name + " still carries the demo-only rarity");
            }
        }
        Map<String, JsonObject> plugins = table("plugins");
        Map<String, List<String>> groups = new TreeMap<>();
        for (Map.Entry<String, JsonObject> entry : plugins.entrySet()) {
            JsonObject plugin = entry.getValue();
            if (plugin.has("exclusive_group")) {
                groups.computeIfAbsent(plugin.get("exclusive_group").getAsString(), k -> new ArrayList<>()).add(entry.getKey());
            }
        }
        assertEquals(Set.of("group:blade", "group:element"), groups.keySet(),
                "only exclusive groups with at least two members are declared");
        groups.forEach((group, members) -> assertTrue(members.size() >= 2,
                "exclusive group " + group + " has a single member: " + members));
        assertFalse(plugins.get("fragment_guard").has("exclusive_group"),
                "the guard shard has no partner in its group, so it must not declare exclusivity");
        assertEquals(Set.of("modularrarity:rarity"), plugins.get("fragment_special").getAsJsonObject("extra_values").keySet(),
                "the special shard only contributes the shared rarity extra value");
        assertEquals(Set.of("modularrarity:rarity"), table("guns").get("blood_sword").getAsJsonObject("extra_values").keySet(),
                "the blood sword only contributes the shared rarity extra value");
    }

    @Test
    void exampleCrossReferencesResolve() throws Exception {
        Map<String, JsonObject> guns = table("guns");
        Map<String, JsonObject> plugins = table("plugins");
        Map<String, JsonObject> types = table("plugin_types");
        Map<String, JsonObject> traits = table("traits");
        Map<String, JsonObject> variants = table("variants");
        for (Map.Entry<String, JsonObject> entry : guns.entrySet()) {
            JsonObject gun = entry.getValue();
            for (String slot : keys(gun.getAsJsonObject("slots"))) {
                assertTrue(types.containsKey(stripNamespace(slot)), entry.getKey() + " slot type missing: " + slot);
            }
            if (gun.has("variants")) {
                for (String variant : keys(gun.getAsJsonObject("variants"))) {
                    assertTrue(variants.containsKey(stripNamespace(variant)), entry.getKey() + " variant missing: " + variant);
                }
            }
            if (gun.has("traits")) {
                for (String trait : keys(gun.getAsJsonObject("traits"))) {
                    assertTrue(traits.containsKey(stripNamespace(trait)), entry.getKey() + " trait missing: " + trait);
                }
            }
        }
        for (Map.Entry<String, JsonObject> entry : plugins.entrySet()) {
            JsonObject plugin = entry.getValue();
            if (plugin.has("traits")) {
                for (String trait : keys(plugin.getAsJsonObject("traits"))) {
                    assertTrue(traits.containsKey(stripNamespace(trait)), entry.getKey() + " trait missing: " + trait);
                }
            }
            if (plugin.has("adds_variants")) {
                for (String variant : keys(plugin.getAsJsonObject("adds_variants"))) {
                    assertTrue(variants.containsKey(stripNamespace(variant)), entry.getKey() + " added variant missing: " + variant);
                }
            }
            if (plugin.has("adds_slots")) {
                for (String slot : keys(plugin.getAsJsonObject("adds_slots"))) {
                    assertTrue(types.containsKey(stripNamespace(slot)), entry.getKey() + " added slot type missing: " + slot);
                }
            }
        }
    }
}
