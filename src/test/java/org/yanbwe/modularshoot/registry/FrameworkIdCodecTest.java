package org.yanbwe.modularshoot.registry;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.state.StateDefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Codec contract tests for framework-semantic identifiers (plan WP-01, §2.2).
 *
 * <p>Bare keys receive the {@code modularshoot} namespace, explicit namespaces
 * (including {@code minecraft}) are preserved verbatim, and malformed ids are
 * codec errors in the strict codecs. Every semantic-id field of the gun,
 * plugin, variant, shooter and state definitions is covered for valid and
 * invalid input.</p>
 *
 * <p>{@code PluginDefinition.CODEC} deliberately treats modifier attributes
 * tolerantly (WP-04): the strict {@code PluginModifier.CODEC} rejects an
 * illegal attribute, while the plugin definition skips only that modifier
 * entry and keeps the plugin and its remaining modifiers.</p>
 */
class FrameworkIdCodecTest {

    private static final ResourceLocation MINECRAFT_LUCK = ResourceLocation.parse("minecraft:luck");
    private static final ResourceLocation MYPACK_POWER = ResourceLocation.parse("mypack:power");

    private static ResourceLocation mod(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static <T> T decode(Codec<T> codec, String json) {
        return codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(message -> new AssertionError("Decode failed: " + message));
    }

    private static <T> DataResult<T> tryDecode(Codec<T> codec, String json) {
        return codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    private static <T> JsonElement encode(Codec<T> codec, T value) {
        return codec.encodeStart(JsonOps.INSTANCE, value)
                .getOrThrow(message -> new AssertionError("Encode failed: " + message));
    }

    // ---- FrameworkIds / FrameworkIdCodec ----------------------------------

    @Test
    void bareKeyGetsModularshootNamespace() {
        assertEquals(mod("auto_fire"), FrameworkIds.parse("auto_fire"));
        assertEquals(mod("auto_fire"), FrameworkIdCodec.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("\"auto_fire\"")).getOrThrow(m -> new AssertionError(m)));
    }

    @Test
    void explicitNamespacesArePreservedVerbatim() {
        assertEquals(mod("auto_fire"), FrameworkIds.parse("modularshoot:auto_fire"));
        assertEquals(ResourceLocation.parse("minecraft:auto_fire"),
                FrameworkIds.parse("minecraft:auto_fire"));
        assertEquals(ResourceLocation.parse("mypack:combat/slot"),
                FrameworkIds.parse("mypack:combat/slot"));
        assertEquals(ResourceLocation.parse("minecraft:luck"),
                FrameworkIds.parse("minecraft:luck"));
    }

    @Test
    void malformedIdsProduceErrors() {
        List<String> invalid = List.of("", ":path", "ns:", "Auto_Fire", "mypack:BadPath",
                "mypack:has space", "mypack:a:b", ":", "UPPER");
        for (String raw : invalid) {
            assertTrue(FrameworkIds.tryParse(raw).error().isPresent(), "must reject: " + raw);
            assertNull(FrameworkIds.tryParseOrNull(raw), "must reject: " + raw);
            assertThrows(IllegalArgumentException.class, () -> FrameworkIds.parse(raw),
                    "parse must throw for: " + raw);
        }
        assertTrue(FrameworkIds.tryParse(null).error().isPresent(), "null must be rejected");
        assertNull(FrameworkIds.tryParseOrNull(null));
        assertThrows(IllegalArgumentException.class, () -> FrameworkIds.parse(null));
    }

    @Test
    void codecRoundTripsCanonicalForm() {
        for (ResourceLocation id : List.of(mod("auto_fire"), ResourceLocation.parse("minecraft:auto_fire"),
                ResourceLocation.parse("mypack:combat"))) {
            JsonElement encoded = encode(FrameworkIdCodec.CODEC, id);
            assertEquals(id.toString(), encoded.getAsString(), "encode writes canonical namespace:path");
            assertEquals(id, FrameworkIdCodec.CODEC.parse(JsonOps.INSTANCE, encoded)
                    .getOrThrow(m -> new AssertionError(m)), "decode(encode(id)) must round-trip");
        }
    }

    @Test
    void codecRejectsMalformedIds() {
        for (String raw : List.of(":path", "ns:", "mypack:Bad", "mypack:a:b", "", "Bad Key")) {
            DataResult<ResourceLocation> result = FrameworkIdCodec.CODEC.parse(JsonOps.INSTANCE,
                    new com.google.gson.JsonPrimitive(raw));
            assertTrue(result.error().isPresent(), "codec must reject: " + raw);
        }
    }

    // ---- Per-definition field coverage ------------------------------------

    @Test
    void gunSemanticIdFieldsUseFrameworkNamespaceRules() {
        String json = """
                {
                  "texture": "modularshoot:textures/gun/base.png",
                  "stats": { "bare_stat": 1.5, "minecraft:luck": 2.5, "mypack:power": 3.5 },
                  "traits": { "bare_trait": true, "minecraft:glowing": false },
                  "slots": { "bare_slot": 1, "minecraft:mainhand": 2 },
                  "variants": { "bare_variant": 1.0, "minecraft:looting": 2.0 },
                  "extra_values": { "bare_extra": 4.0, "minecraft:xp": 5.0 }
                }
                """;
        GunDefinition gun = decode(GunDefinition.CODEC, json);
        assertEquals(3, gun.stats().size());
        assertEquals(1.5, gun.stats().get(mod("bare_stat")), 1e-9);
        assertEquals(2.5, gun.stats().get(MINECRAFT_LUCK), 1e-9);
        assertEquals(3.5, gun.stats().get(MYPACK_POWER), 1e-9);
        assertFalse(gun.stats().containsKey(ResourceLocation.parse("minecraft:bare_stat")));
        assertEquals(2, gun.traits().size());
        assertEquals(Boolean.TRUE, gun.traits().get(mod("bare_trait")));
        assertEquals(Boolean.FALSE, gun.traits().get(ResourceLocation.parse("minecraft:glowing")));
        assertEquals(2, gun.slots().size());
        assertEquals(1, gun.slots().get(mod("bare_slot")));
        assertEquals(2, gun.slots().get(ResourceLocation.parse("minecraft:mainhand")));
        assertEquals(2, gun.variants().size());
        assertEquals(1.0, gun.variants().get(mod("bare_variant")), 1e-9);
        assertEquals(2.0, gun.variants().get(ResourceLocation.parse("minecraft:looting")), 1e-9);
        assertEquals(2, gun.extraValues().size());
        assertEquals(4.0, gun.extraValues().get(mod("bare_extra")), 1e-9);
        assertEquals(5.0, gun.extraValues().get(ResourceLocation.parse("minecraft:xp")), 1e-9);
        assertEquals(gun, decode(GunDefinition.CODEC, encode(GunDefinition.CODEC, gun).toString()),
                "gun semantic ids must survive an encode/decode round-trip");
    }

    @Test
    void pluginSemanticIdFieldsUseFrameworkNamespaceRules() {
        String json = """
                {
                  "item_icon": "m:icon",
                  "traits": { "bare_trait": true, "minecraft:glowing": true },
                  "extra_values": { "bare_extra": 1.0, "mypack:extra": 2.0 },
                  "adds_slots": { "bare_slot": 1, "minecraft:mainhand": -1 },
                  "adds_variants": { "bare_variant": 1.0, "mypack:variant": 2.0 },
                  "modifiers": [
                    { "attribute": "bare_attr", "operation": "add", "value": 1.0 },
                    { "attribute": "minecraft:generic.attack_damage", "operation": "multiply", "value": 0.5 },
                    { "attribute": "mypack:custom", "operation": "multiply_total", "value": 0.25 }
                  ]
                }
                """;
        PluginDefinition plugin = decode(PluginDefinition.CODEC, json);
        assertEquals(2, plugin.traits().size());
        assertEquals(Boolean.TRUE, plugin.traits().get(mod("bare_trait")));
        assertEquals(Boolean.TRUE, plugin.traits().get(ResourceLocation.parse("minecraft:glowing")));
        assertEquals(2, plugin.extraValues().size());
        assertEquals(1.0, plugin.extraValues().get(mod("bare_extra")), 1e-9);
        assertEquals(2.0, plugin.extraValues().get(ResourceLocation.parse("mypack:extra")), 1e-9);
        assertEquals(2, plugin.addsSlots().size());
        assertEquals(1, plugin.addsSlots().get(mod("bare_slot")));
        assertEquals(-1, plugin.addsSlots().get(ResourceLocation.parse("minecraft:mainhand")));
        assertEquals(2, plugin.addsVariants().size());
        assertEquals(1.0, plugin.addsVariants().get(mod("bare_variant")), 1e-9);
        assertEquals(2.0, plugin.addsVariants().get(ResourceLocation.parse("mypack:variant")), 1e-9);
        assertEquals(3, plugin.modifiers().size());
        assertEquals(mod("bare_attr"), plugin.modifiers().get(0).attribute());
        assertEquals(PluginModifier.Operation.ADD, plugin.modifiers().get(0).operation());
        assertEquals(ResourceLocation.parse("minecraft:generic.attack_damage"),
                plugin.modifiers().get(1).attribute());
        assertEquals(PluginModifier.Operation.MULTIPLY, plugin.modifiers().get(1).operation());
        assertEquals(ResourceLocation.parse("mypack:custom"), plugin.modifiers().get(2).attribute());
        assertEquals(PluginModifier.Operation.MULTIPLY_TOTAL, plugin.modifiers().get(2).operation());
        assertEquals(plugin, decode(PluginDefinition.CODEC, encode(PluginDefinition.CODEC, plugin).toString()),
                "plugin semantic ids must survive an encode/decode round-trip");
    }

    @Test
    void variantSemanticIdFieldsUseFrameworkNamespaceRules() {
        String json = """
                {
                  "base_weight": 2.0,
                  "traits": { "bare_trait": true, "minecraft:glowing": false },
                  "stats": { "bare_stat": 1.0, "minecraft:luck": 2.0, "mypack:power": 3.0 },
                  "damage_type": "minecraft:in_fire"
                }
                """;
        VariantDefinition variant = decode(VariantDefinition.CODEC, json);
        assertEquals(2, variant.traits().size());
        assertEquals(Boolean.TRUE, variant.traits().get(mod("bare_trait")));
        assertEquals(Boolean.FALSE, variant.traits().get(ResourceLocation.parse("minecraft:glowing")));
        assertEquals(3, variant.stats().size());
        assertEquals(1.0, variant.stats().get(mod("bare_stat")), 1e-9);
        assertEquals(2.0, variant.stats().get(MINECRAFT_LUCK), 1e-9);
        assertEquals(3.0, variant.stats().get(MYPACK_POWER), 1e-9);
        assertEquals(Optional.of(ResourceLocation.parse("minecraft:in_fire")), variant.damageType());
        assertEquals(variant, decode(VariantDefinition.CODEC,
                encode(VariantDefinition.CODEC, variant).toString()));
    }

    @Test
    void shooterSemanticIdFieldsUseFrameworkNamespaceRules() {
        String json = """
                {
                  "stats": { "bare_stat": 1.0, "minecraft:luck": 2.0, "mypack:power": 3.0 },
                  "traits": { "bare_trait": true, "minecraft:glowing": false },
                  "attribute_binds": [ "bare_attr", "minecraft:generic.attack_damage", "mypack:custom" ]
                }
                """;
        ShooterDefinition shooter = decode(ShooterDefinition.CODEC, json);
        assertEquals(3, shooter.stats().size());
        assertEquals(1.0, shooter.stats().get(mod("bare_stat")), 1e-9);
        assertEquals(2.0, shooter.stats().get(MINECRAFT_LUCK), 1e-9);
        assertEquals(3.0, shooter.stats().get(MYPACK_POWER), 1e-9);
        assertEquals(2, shooter.traits().size());
        assertEquals(Boolean.TRUE, shooter.traits().get(mod("bare_trait")));
        assertEquals(Boolean.FALSE, shooter.traits().get(ResourceLocation.parse("minecraft:glowing")));
        assertEquals(List.of(mod("bare_attr"), ResourceLocation.parse("minecraft:generic.attack_damage"),
                ResourceLocation.parse("mypack:custom")), shooter.attributeBinds());
        assertEquals(shooter, decode(ShooterDefinition.CODEC,
                encode(ShooterDefinition.CODEC, shooter).toString()));
    }

    private static String stateJson(String conditionState) {
        return """
                {
                  "domain": "gun",
                  "value_type": "int",
                  "default_value": 0,
                  "display": {
                    "name": "lang:modularshoot.example.state.visual_killstreak",
                    "color": "#FFAA00",
                    "format": "lang:modularshoot.example.state.visual_killstreak.format",
                    "priority": 10,
                    "hide_default": true
                  },
                  "visual_modifiers": [
                    {
                      "condition": { "state": "%s", "domain": "gun", "op": ">=", "value": 3 },
                      "modifiers": [ { "type": "scale", "value": 1.2 } ]
                    }
                  ]
                }
                """.formatted(conditionState);
    }

    @Test
    void stateConditionStateUsesFrameworkNamespaceRules() {
        StateDefinition bare = decode(StateDefinition.CODEC, stateJson("bare_state"));
        assertEquals(mod("bare_state"), bare.visualModifiers().get(0).condition().state());
        StateDefinition minecraft = decode(StateDefinition.CODEC, stateJson("minecraft:custom_state"));
        assertEquals(ResourceLocation.parse("minecraft:custom_state"),
                minecraft.visualModifiers().get(0).condition().state());
        assertEquals(minecraft, decode(StateDefinition.CODEC,
                encode(StateDefinition.CODEC, minecraft).toString()));
    }

    // ---- Invalid ids in every field ---------------------------------------

    private record InvalidCase(Codec<?> codec, String json, String label) {
    }

    private static void assertAllRejected(List<InvalidCase> cases) {
        for (InvalidCase c : cases) {
            assertTrue(tryDecode(c.codec(), c.json()).error().isPresent(),
                    "must be a codec error: " + c.label() + " -> " + c.json());
        }
    }

    private static void assertIllegalModifierAttributeIsSkipped(String bad) {
        PluginDefinition plugin = decode(PluginDefinition.CODEC, """
                {
                  "item_icon": "m:i",
                  "modifiers": [
                    {"attribute": "%s", "operation": "add", "value": 1.0},
                    {"attribute": "mypack:legal", "operation": "multiply_total", "value": 0.5}
                  ]
                }
                """.formatted(bad));
        assertEquals(1, plugin.modifiers().size(),
                "the illegal modifier must be skipped, not fail the plugin: " + bad);
        PluginModifier survivor = plugin.modifiers().get(0);
        assertEquals(ResourceLocation.parse("mypack:legal"), survivor.attribute());
        assertEquals(PluginModifier.Operation.MULTIPLY_TOTAL, survivor.operation());
        assertEquals(0.5, survivor.value(), 1e-9);
    }

    private static void assertStrictModifierCodecRejects(String bad) {
        DataResult<PluginModifier> result = tryDecode(PluginModifier.CODEC,
                "{\"attribute\":\"" + bad + "\",\"operation\":\"add\",\"value\":1.0}");
        assertTrue(result.error().isPresent(),
                "strict PluginModifier.CODEC must reject attribute: " + bad);
    }

    @Test
    void illegalPathCharactersAreRejectedInEverySemanticField() {
        String bad = "Bad Key";
        assertAllRejected(List.of(
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"stats\":{\"" + bad + "\":1.0}}", "gun.stats"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"traits\":{\"" + bad + "\":true}}", "gun.traits"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"slots\":{\"" + bad + "\":1}}", "gun.slots"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"variants\":{\"" + bad + "\":1.0}}", "gun.variants"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"extra_values\":{\"" + bad + "\":1.0}}", "gun.extra_values"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"traits\":{\"" + bad + "\":true}}", "plugin.traits"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"extra_values\":{\"" + bad + "\":1.0}}", "plugin.extra_values"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"adds_slots\":{\"" + bad + "\":1}}", "plugin.adds_slots"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"adds_variants\":{\"" + bad + "\":1.0}}", "plugin.adds_variants"),
                new InvalidCase(VariantDefinition.CODEC, "{\"traits\":{\"" + bad + "\":true}}", "variant.traits"),
                new InvalidCase(VariantDefinition.CODEC, "{\"stats\":{\"" + bad + "\":1.0}}", "variant.stats"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"" + bad + "\":1.0}}", "shooter.stats"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"m:s\":1.0},\"traits\":{\"" + bad + "\":true}}", "shooter.traits"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"m:s\":1.0},\"attribute_binds\":[\"" + bad + "\"]}", "shooter.attribute_binds"),
                new InvalidCase(StateDefinition.CODEC, stateJson(bad), "state.visual_modifiers.condition.state")
        ));
        assertIllegalModifierAttributeIsSkipped(bad);
        assertStrictModifierCodecRejects(bad);
    }

    @Test
    void emptyNamespacesAreRejectedInEverySemanticField() {
        String bad = ":path";
        assertAllRejected(List.of(
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"stats\":{\"" + bad + "\":1.0}}", "gun.stats"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"traits\":{\"" + bad + "\":true}}", "gun.traits"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"slots\":{\"" + bad + "\":1}}", "gun.slots"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"variants\":{\"" + bad + "\":1.0}}", "gun.variants"),
                new InvalidCase(GunDefinition.CODEC, "{\"texture\":\"m:t\",\"extra_values\":{\"" + bad + "\":1.0}}", "gun.extra_values"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"traits\":{\"" + bad + "\":true}}", "plugin.traits"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"extra_values\":{\"" + bad + "\":1.0}}", "plugin.extra_values"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"adds_slots\":{\"" + bad + "\":1}}", "plugin.adds_slots"),
                new InvalidCase(PluginDefinition.CODEC, "{\"item_icon\":\"m:i\",\"adds_variants\":{\"" + bad + "\":1.0}}", "plugin.adds_variants"),
                new InvalidCase(VariantDefinition.CODEC, "{\"traits\":{\"" + bad + "\":true}}", "variant.traits"),
                new InvalidCase(VariantDefinition.CODEC, "{\"stats\":{\"" + bad + "\":1.0}}", "variant.stats"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"" + bad + "\":1.0}}", "shooter.stats"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"m:s\":1.0},\"traits\":{\"" + bad + "\":true}}", "shooter.traits"),
                new InvalidCase(ShooterDefinition.CODEC, "{\"stats\":{\"m:s\":1.0},\"attribute_binds\":[\"" + bad + "\"]}", "shooter.attribute_binds"),
                new InvalidCase(StateDefinition.CODEC, stateJson(bad), "state.visual_modifiers.condition.state")
        ));
        assertIllegalModifierAttributeIsSkipped(bad);
        assertStrictModifierCodecRejects(bad);
    }
}
