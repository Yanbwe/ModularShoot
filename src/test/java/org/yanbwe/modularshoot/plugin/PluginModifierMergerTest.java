package org.yanbwe.modularshoot.plugin;

import org.yanbwe.modularshoot.datapack.PluginModifierMerger;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Duplicate modifier resolution keyed by normalized (attribute, modifier id). */
class PluginModifierMergerTest {

    private static final ResourceLocation INSTANCE = ResourceLocation.parse("mypack:plugin");
    private static final ResourceLocation FIRE_RATE = ResourceLocation.parse("modularshoot:fire_rate");
    private static final ResourceLocation RANGE = ResourceLocation.parse("modularshoot:range");

    private static PluginModifier mod(ResourceLocation attribute, double value) {
        return new PluginModifier(attribute, PluginModifier.Operation.ADD, value);
    }

    @Test
    void laterAliasDeclarationWinsOverEarlier() {
        PluginModifier first = mod(FIRE_RATE, 1.0);
        PluginModifier second = mod(FIRE_RATE, 2.0);
        PluginModifierMerger.Result result = PluginModifierMerger.mergeForInstance(
                INSTANCE, List.of(first, second));
        assertEquals(1, result.effective().size());
        assertEquals(second, result.effective().get(0).modifier());
        assertEquals(1, result.superseded().size());
        assertEquals(first, result.superseded().get(0).modifier());
        assertEquals(FIRE_RATE, result.superseded().get(0).attribute());
    }

    @Test
    void sameAttributeWithDifferentIdsAllSurvive() {
        PluginModifier a = mod(FIRE_RATE, 1.0);
        PluginModifier b = mod(FIRE_RATE, 2.0);
        PluginModifierMerger.Result result = PluginModifierMerger.merge(List.of(
                new PluginModifierMerger.Keyed(FIRE_RATE, ResourceLocation.parse("mypack:a"), a),
                new PluginModifierMerger.Keyed(FIRE_RATE, ResourceLocation.parse("mypack:b"), b)));
        assertEquals(2, result.effective().size());
        assertEquals(0, result.superseded().size());
    }

    @Test
    void sameIdDifferentAttributesBothSurvive() {
        PluginModifier a = mod(FIRE_RATE, 1.0);
        PluginModifier b = mod(RANGE, 2.0);
        PluginModifierMerger.Result result = PluginModifierMerger.mergeForInstance(
                INSTANCE, List.of(a, b));
        assertEquals(2, result.effective().size());
        assertEquals(0, result.superseded().size());
    }

    @Test
    void thirdDeclarationSupersedesBothEarlier() {
        PluginModifier first = mod(FIRE_RATE, 1.0);
        PluginModifier second = mod(FIRE_RATE, 2.0);
        PluginModifier third = mod(FIRE_RATE, 3.0);
        PluginModifierMerger.Result result = PluginModifierMerger.mergeForInstance(
                INSTANCE, List.of(first, second, third));
        assertEquals(1, result.effective().size());
        assertEquals(third, result.effective().get(0).modifier());
        assertEquals(2, result.superseded().size());
        assertEquals(first, result.superseded().get(0).modifier());
        assertEquals(second, result.superseded().get(1).modifier());
    }

    @Test
    void repeatedSameInstanceIsSupersededNotDuplicated() {
        PluginModifier shared = mod(FIRE_RATE, 1.0);
        PluginModifier other = mod(RANGE, 2.0);
        PluginModifierMerger.Result result = PluginModifierMerger.mergeForInstance(
                INSTANCE, List.of(shared, other, shared));
        assertEquals(2, result.effective().size(), "one entry per (attribute, modifier id)");
        assertEquals(other, result.effective().get(0).modifier());
        assertEquals(shared, result.effective().get(1).modifier(), "later position wins");
        assertEquals(1, result.superseded().size());
        assertEquals(shared, result.superseded().get(0).modifier());
    }

}
