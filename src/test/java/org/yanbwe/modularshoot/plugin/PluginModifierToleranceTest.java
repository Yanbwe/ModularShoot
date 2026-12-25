package org.yanbwe.modularshoot.plugin;

import org.yanbwe.modularshoot.datapack.PluginModifierMerger;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tolerant plugin modifier decoding: a malformed attribute skips only that
 * modifier while the plugin definition and its remaining modifiers stay valid.
 */
class PluginModifierToleranceTest {

    private static PluginDefinition parse(String json) {
        return PluginDefinition.CODEC.decode(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(msg -> new AssertionError("Decode failed: " + msg))
                .getFirst();
    }

    @Test
    void invalidAttributesAreSkippedIndividually() {
        PluginDefinition definition = parse("""
                {
                  "item_icon": "m:icon",
                  "modifiers": [
                    {"attribute": "bad id", "operation": "add", "value": 1.0},
                    {"attribute": "fire_rate", "operation": "add", "value": 0.25},
                    {"attribute": "", "operation": "add", "value": 2.0},
                    {"attribute": "minecraft:generic.attack_damage", "operation": "multiply", "value": 0.5},
                    {"attribute": "no_namespace_here:", "operation": "add", "value": 3.0}
                  ]
                }
                """);
        List<PluginModifier> modifiers = definition.modifiers();
        assertEquals(2, modifiers.size(), "only the two legal modifiers survive");
        assertEquals(ResourceLocation.parse("modularshoot:fire_rate"), modifiers.get(0).attribute());
        assertEquals(0.25, modifiers.get(0).value());
        assertEquals(ResourceLocation.parse("minecraft:generic.attack_damage"),
                modifiers.get(1).attribute());
        assertEquals(PluginModifier.Operation.MULTIPLY, modifiers.get(1).operation());
    }

    @Test
    void pluginWithOnlyInvalidModifiersStillDecodes() {
        PluginDefinition definition = parse("""
                {"item_icon": "m:icon", "modifiers": [
                  {"attribute": "bad id", "operation": "add", "value": 1.0}
                ]}
                """);
        assertTrue(definition.modifiers().isEmpty());
    }

    @Test
    void wellFormedModifiersStillDecodeNormally() {
        PluginDefinition definition = parse("""
                {"item_icon": "m:icon", "modifiers": [
                  {"attribute": "modularshoot:range", "operation": "multiply_total", "value": 0.1}
                ]}
                """);
        assertEquals(1, definition.modifiers().size());
        assertEquals(ResourceLocation.parse("modularshoot:range"),
                definition.modifiers().get(0).attribute());
        assertEquals(PluginModifier.Operation.MULTIPLY_TOTAL,
                definition.modifiers().get(0).operation());
    }

    @Test
    void aliasesNormalizeBeforeDedupAndLaterDeclarationWins() {
        PluginDefinition definition = parse("""
                {"item_icon":"m:icon","modifiers":[
                  {"attribute":"fire_rate","operation":"add","value":0.1},
                  {"attribute":"modularshoot:fire_rate","operation":"multiply_total","value":0.2}
                ]}
                """);
        List<PluginModifier> decoded = definition.modifiers();
        assertEquals(2, decoded.size());
        assertEquals(ResourceLocation.parse("modularshoot:fire_rate"), decoded.get(0).attribute());
        assertEquals(ResourceLocation.parse("modularshoot:fire_rate"), decoded.get(1).attribute());
        assertEquals(PluginModifier.Operation.ADD, decoded.get(0).operation());
        assertEquals(PluginModifier.Operation.MULTIPLY_TOTAL, decoded.get(1).operation());

        PluginModifierMerger.Result merged = PluginModifierMerger.mergeForInstance(
                ResourceLocation.parse("mypack:icon"), decoded);
        assertEquals(1, merged.effective().size(), "the bare alias and the namespaced key are one target");
        assertEquals(decoded.get(1), merged.effective().get(0).modifier(), "the later declaration wins");
        assertEquals(1, merged.superseded().size());
        assertEquals(decoded.get(0), merged.superseded().get(0).modifier());
    }
}
