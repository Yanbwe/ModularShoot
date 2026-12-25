package org.yanbwe.modularshoot.client.tooltip;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Attribute-bar value semantics: a player context always shows the holder's
 * final value (the value shooting reads), while the no-player layer shows a
 * base value computed by {@link org.yanbwe.modularshoot.attribute.AttributeValueCalculator}
 * and says so explicitly.
 */
class AttributeTooltipPlayerSideTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:tooltip_player_gun");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation RANGE = ResourceLocation.parse("modularshoot:range");
    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation MOVEMENT_SPEED = ResourceLocation.parse("minecraft:generic.movement_speed");
    private static final ResourceLocation MAX_HEALTH = ResourceLocation.parse("minecraft:generic.max_health");
    private static final ResourceLocation ARMOR = ResourceLocation.parse("minecraft:generic.armor");

    private static final String HEADER_KEY = "modularshoot.tooltip.attribute_header";
    private static final String HOLDER_NOTE_KEY = "modularshoot.tooltip.attribute_holder_note";
    private static final String BASE_NOTE_KEY = "modularshoot.tooltip.attribute_base_note";

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Holder<Attribute> holder(ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE.getHolder(id).orElseThrow();
    }

    private static AttributeModifier mod(String path, double amount, AttributeModifier.Operation op) {
        return new AttributeModifier(ResourceLocation.fromNamespaceAndPath("modularshoot_test", path), amount, op);
    }

    private static GunDefinition playerMounted(Map<ResourceLocation, Double> stats) {
        return new GunDefinition(Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"),
                Optional.empty(),
                org.yanbwe.modularshoot.registry.gun.ShootTextureMode.PER_SHOT,
                org.yanbwe.modularshoot.registry.gun.TextureScaleMode.AUTO,
                stats, Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty(),
                AttributeMount.PLAYER);
    }

    private static TestGun gun(TestRegistryAccess access, GunDefinition def) {
        return TestGun.create(GUN_ID, def).register(access);
    }

    /** Renders literal text and translatable keys as {@code <key>} without needing a loaded language. */
    static String plain(Component component) {
        StringBuilder sb = new StringBuilder();
        appendPlain(component, sb);
        return sb.toString();
    }

    private static void appendPlain(Component component, StringBuilder sb) {
        if (component.getContents() instanceof net.minecraft.network.chat.contents.PlainTextContents text) {
            sb.append(text.text());
        } else if (component.getContents() instanceof TranslatableContents translatable) {
            sb.append('<').append(translatable.getKey()).append('>');
        }
        for (Component sibling : component.getSiblings()) {
            appendPlain(sibling, sb);
        }
    }

    static boolean hasTranslation(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents translatable
                && key.equals(translatable.getKey())) {
            return true;
        }
        for (Component sibling : component.getSiblings()) {
            if (hasTranslation(sibling, key)) {
                return true;
            }
        }
        return false;
    }

    static String rootKey(Component component) {
        return component.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey() : null;
    }

    private static List<String> rows(List<Component> bar) {
        return bar.subList(1, bar.size() - 1).stream().map(AttributeTooltipPlayerSideTest::plain).toList();
    }

    // ------------------------------------------------------------------
    // Player context: always the holder's final value
    // ------------------------------------------------------------------

    @Test
    void playerContextReadsHolderFinalValueForPlayerMountedGun() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0)));
        ItemStack stack = gun.stack();
        Player player = TestPlayer.create(access);
        AttributeInstance attack = player.getAttribute(holder(ATTACK_DAMAGE));
        assertNotNull(attack, "test player must carry the vanilla attack damage attribute");
        attack.setBaseValue(1.0);
        attack.addTransientModifier(mod("flat", 5.0, AttributeModifier.Operation.ADD_VALUE));
        attack.addTransientModifier(mod("pct", 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));

        Map<ResourceLocation, Double> values = AttributeTooltipBuilder.computeAttributeValues(stack, player, access);

        // (1 + 5) * 1.5 = 9 — the declared stats value 7 is not used when a holder exists.
        assertEquals(9.0, values.get(ATTACK_DAMAGE), 1.0E-9);
        assertEquals(1, values.size());
        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, player, access, TooltipView.DEFAULT);
        assertEquals(3, bar.size());
        assertEquals(HEADER_KEY, rootKey(bar.get(0)));
        assertTrue(plain(bar.get(1)).contains(": 9"), plain(bar.get(1)));
        assertEquals(HOLDER_NOTE_KEY, rootKey(bar.get(2)));
        assertFalse(hasTranslation(bar.get(2), BASE_NOTE_KEY));
    }

    @Test
    void playerContextReadsHolderFinalValueForItemMountedGunToo() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, TestGun.definition(Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of()));
        ItemStack stack = gun.stack();
        Player player = TestPlayer.create(access);
        AttributeInstance attack = player.getAttribute(holder(ATTACK_DAMAGE));
        attack.setBaseValue(2.0);
        attack.addTransientModifier(mod("potion", 4.0, AttributeModifier.Operation.ADD_VALUE));

        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, player, access, TooltipView.DEFAULT);

        assertTrue(plain(bar.get(1)).contains(": 6"), plain(bar.get(1)));
        assertEquals(HOLDER_NOTE_KEY, rootKey(bar.get(bar.size() - 1)));
    }

    @Test
    void playerSideGunWithPlayerUsesHolderValueNotDeclaredStats() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0)));
        ItemStack stack = gun.stack();
        Player player = TestPlayer.create(access);
        AttributeInstance attack = player.getAttribute(holder(ATTACK_DAMAGE));
        attack.setBaseValue(1.0);

        Map<ResourceLocation, Double> values = AttributeTooltipBuilder.computeAttributeValues(stack, player, access);

        assertEquals(1.0, values.get(ATTACK_DAMAGE), 1.0E-9,
                "with a holder the bar must show the holder's value, never the declared base stats");
    }

    // ------------------------------------------------------------------
    // No player context: labelled base values
    // ------------------------------------------------------------------

    @Test
    void withoutPlayerItemMountedGunEvaluatesItemModifiersWithVanillaOrder() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, TestGun.definition(Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of()));
        ItemStack stack = gun.stack();
        Holder<Attribute> attack = holder(ATTACK_DAMAGE);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(attack, mod("flat", 3.0, AttributeModifier.Operation.ADD_VALUE),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(attack, mod("pct1", 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(attack, mod("pct2", 0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .build());

        Map<ResourceLocation, Double> values = AttributeTooltipBuilder.computeAttributeValues(stack, null, access);

        // (attribute default + 3) * 1.5 * 1.5 — the two +50% totals compound.
        double base = attack.value().getDefaultValue();
        double expected = (base + 3.0) * 1.5 * 1.5;
        assertEquals(expected, values.get(ATTACK_DAMAGE), 1.0E-9);
        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);
        assertEquals(3, bar.size());
        assertTrue(plain(bar.get(1)).contains(": " + org.yanbwe.modularshoot.client.tooltip.TooltipUtils.formatValue(expected)),
                plain(bar.get(1)));
        assertEquals(BASE_NOTE_KEY, rootKey(bar.get(2)));
        assertFalse(hasTranslation(bar.get(2), HOLDER_NOTE_KEY));
    }

    @Test
    void withoutPlayerPlayerMountedGunUsesDeclaredStats() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0)));
        ItemStack stack = gun.stack();

        Map<ResourceLocation, Double> values = AttributeTooltipBuilder.computeAttributeValues(stack, null, access);

        assertEquals(7.0, values.get(ATTACK_DAMAGE), 1.0E-9);
        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);
        assertEquals(3, bar.size());
        assertTrue(plain(bar.get(1)).contains(": 7"), plain(bar.get(1)));
        assertEquals(BASE_NOTE_KEY, rootKey(bar.get(2)));
    }

    @Test
    void withoutPlayerPlayerMountedGunFallsBackToMetaDefaultAndIsHiddenInDefaultLayer() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, playerMounted(Map.of()));
        ItemStack stack = gun.stack();

        assertEquals(5.0, AttributeTooltipBuilder.computeAttributeValues(stack, null, access).get(ATTACK_DAMAGE), 1.0E-9);
        assertTrue(AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT).isEmpty(),
                "a value equal to the metadata default is not a core number");
        List<Component> expanded = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT.withShift(true));
        assertEquals(3, expanded.size());
        assertTrue(plain(expanded.get(1)).contains(": 5"), plain(expanded.get(1)));
        assertEquals(BASE_NOTE_KEY, rootKey(expanded.get(2)));
    }

    // ------------------------------------------------------------------
    // Layers and filtering
    // ------------------------------------------------------------------

    @Test
    void defaultLayerKeepsCoreNumbersAndShiftOrCtrlRevealAll() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE,
                new AttributeMeta(ATTACK_DAMAGE, 5.0, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 0, false, Optional.empty()));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, RANGE,
                new AttributeMeta(MOVEMENT_SPEED, 0.1, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 5, false, Optional.empty()));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0)));
        ItemStack stack = gun.stack();

        List<Component> defaultBar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);
        assertEquals(3, defaultBar.size(), "header + the one non-default attribute + note");
        assertTrue(plain(defaultBar.get(1)).contains(": 7"));

        List<Component> shiftBar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT.withShift(true));
        List<Component> ctrlBar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT.withCtrl(true));
        assertEquals(4, shiftBar.size());
        assertEquals(shiftBar, ctrlBar, "Shift and Ctrl both expand every attribute");
        List<String> shiftRows = rows(shiftBar);
        assertTrue(shiftRows.get(0).contains(": 0.1"), "priority 5 row sorts first: " + shiftRows);
        assertTrue(shiftRows.get(1).contains(": 7"), shiftRows.toString());

        assertTrue(AttributeTooltipBuilder.hasHiddenAttributes(stack, null, access));
    }

    @Test
    void hasHiddenAttributesIsFalseWhenEveryAttributeIsAlreadyVisible() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, RANGE, AttributeMeta.of(MOVEMENT_SPEED, 0.1));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0, RANGE, 0.5)));
        ItemStack stack = gun.stack();

        assertFalse(AttributeTooltipBuilder.hasHiddenAttributes(stack, null, access));
        List<Component> defaultBar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);
        List<Component> shiftBar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT.withShift(true));
        assertEquals(defaultBar, shiftBar, "nothing is hidden, so expanding attributes changes nothing");
        assertEquals(4, defaultBar.size());
    }

    @Test
    void forceShowAttributeIsAlwaysListed() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE,
                new AttributeMeta(ATTACK_DAMAGE, 5.0, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 0, true, Optional.empty()));
        TestGun gun = gun(access, playerMounted(Map.of()));
        ItemStack stack = gun.stack();

        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);

        assertEquals(3, bar.size());
        assertTrue(plain(bar.get(1)).contains(": 5"), plain(bar.get(1)));
    }

    @Test
    void degradedBindsAreSkippedWithoutBreakingOtherRows() {
        ResourceLocation missing = ResourceLocation.parse("modularshoot_test:missing_attribute");
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, RANGE, AttributeMeta.of(missing, 3.0));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0, RANGE, 20.0)));
        ItemStack stack = gun.stack();

        Map<ResourceLocation, Double> values = AttributeTooltipBuilder.computeAttributeValues(stack, null, access);

        assertFalse(values.containsKey(missing));
        assertEquals(7.0, values.get(ATTACK_DAMAGE), 1.0E-9);
        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT.withShift(true));
        assertEquals(3, bar.size(), "header + one surviving row + note");
        assertTrue(plain(bar.get(1)).contains(": 7"));
    }

    @Test
    void rowsSortByPriorityDescendingThenLogicalIdAscending() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, ResourceLocation.parse("modularshoot:zeta"),
                AttributeMeta.of(ATTACK_DAMAGE, 0.0));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, ResourceLocation.parse("modularshoot:beta"),
                new AttributeMeta(MOVEMENT_SPEED, 0.0, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 10, false, Optional.empty()));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, ResourceLocation.parse("modularshoot:alpha"),
                new AttributeMeta(MAX_HEALTH, 0.0, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 10, false, Optional.empty()));
        TestGun gun = gun(access, playerMounted(Map.of(
                ResourceLocation.parse("modularshoot:zeta"), 7.0,
                ResourceLocation.parse("modularshoot:beta"), 0.5,
                ResourceLocation.parse("modularshoot:alpha"), 30.0)));
        ItemStack stack = gun.stack();

        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);

        List<String> rows = rows(bar);
        assertEquals(3, rows.size(), rows.toString());
        assertTrue(rows.get(0).contains(": 30"), "alpha (priority 10) first: " + rows);
        assertTrue(rows.get(1).contains(": 0.5"), "beta (priority 10) second: " + rows);
        assertTrue(rows.get(2).contains(": 7"), "zeta (priority 0) last: " + rows);
    }

    @Test
    void unitIsRenderedAfterTheValue() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE,
                new AttributeMeta(ATTACK_DAMAGE, 5.0, List.of(net.minecraft.world.entity.EntityType.PLAYER), "",
                        Optional.empty(), 0, false, Optional.of("modularshoot.unit.per_second")));
        TestGun gun = gun(access, playerMounted(Map.of(HIT_DAMAGE, 7.0)));
        ItemStack stack = gun.stack();

        List<Component> bar = AttributeTooltipBuilder.buildAttributeBar(stack, null, access, TooltipView.DEFAULT);

        assertTrue(plain(bar.get(1)).endsWith(": 7 <modularshoot.unit.per_second>"), plain(bar.get(1)));
        assertTrue(hasTranslation(bar.get(1), "modularshoot.unit.per_second"));
    }

    @Test
    void itemPreviewMatchesRuntimeValueReadThroughAttributeResolver() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        TestGun gun = gun(access, TestGun.definition(Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of()));
        ItemStack stack = gun.stack();
        Holder<Attribute> attack = holder(ATTACK_DAMAGE);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(attack, mod("flat", 3.0, AttributeModifier.Operation.ADD_VALUE),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(attack, mod("pct", 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),
                        net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .build());
        Player player = TestPlayer.create(access);
        AttributeInstance attackInstance = player.getAttribute(attack);
        // Start from the vanilla attribute default so both sides share the same base.
        attackInstance.setBaseValue(attack.value().getDefaultValue());
        attackInstance.addTransientModifier(mod("flat", 3.0, AttributeModifier.Operation.ADD_VALUE));
        attackInstance.addTransientModifier(mod("pct", 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));

        double itemPreview = AttributeTooltipBuilder.computeAttributeValues(stack, null, access).get(ATTACK_DAMAGE);
        double runtimeRead = org.yanbwe.modularshoot.attribute.AttributeResolver.readFinalValue(player, HIT_DAMAGE, access);

        assertEquals(runtimeRead, itemPreview, 1.0E-9,
                "the item-side preview and the player-context read must agree for the same modifier set");
        assertEquals((attack.value().getDefaultValue() + 3.0) * 1.25, itemPreview, 1.0E-9);
        assertNotNull(ModularShoot.MODID);
    }
}
