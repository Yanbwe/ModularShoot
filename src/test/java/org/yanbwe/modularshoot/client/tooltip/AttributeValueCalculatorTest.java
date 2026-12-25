package org.yanbwe.modularshoot.client.tooltip;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.attribute.AttributeValueCalculator;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttributeValueCalculatorTest {

    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation MOVEMENT_SPEED = ResourceLocation.parse("minecraft:generic.movement_speed");

    @BeforeAll
    static void bootstrap() {
        TestRegistryAccess.create();
    }

    private static Holder<Attribute> attackDamage() {
        return net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.getHolder(ATTACK_DAMAGE).orElseThrow();
    }

    private static Holder<Attribute> movementSpeed() {
        return net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.getHolder(MOVEMENT_SPEED).orElseThrow();
    }

    private static AttributeModifier mod(String path, double amount, AttributeModifier.Operation op) {
        return new AttributeModifier(ResourceLocation.fromNamespaceAndPath("modularshoot_test", path), amount, op);
    }

    private static AttributeModifier add(String path, double amount) {
        return mod(path, amount, AttributeModifier.Operation.ADD_VALUE);
    }

    private static AttributeModifier mulBase(String path, double amount) {
        return mod(path, amount, AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
    }

    private static AttributeModifier mulTotal(String path, double amount) {
        return mod(path, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static double vanillaValue(Attribute attribute, double base, List<AttributeModifier> modifiers) {
        AttributeInstance instance = new AttributeInstance(Holder.direct(attribute), i -> { });
        instance.setBaseValue(base);
        for (AttributeModifier modifier : modifiers) {
            instance.addTransientModifier(modifier);
        }
        return instance.getValue();
    }

    @Test
    void emptyModifiersReturnBaseValue() {
        assertEquals(10.0, AttributeValueCalculator.calculateValue(10.0, List.of(), null), 1.0E-9);
    }

    @Test
    void addValueModifiersAreSummed() {
        List<AttributeModifier> mods = List.of(add("a", 5.0), add("b", 3.0));
        assertEquals(18.0, AttributeValueCalculator.calculateValue(10.0, mods, null), 1.0E-9);
    }

    @Test
    void multipliedBaseUsesBasePlusAddValueForEveryModifier() {
        List<AttributeModifier> mods = List.of(add("a", 5.0), mulBase("b", 0.5), mulBase("c", 0.5));
        // d = 10 + 5 = 15; e = 15 + 15*0.5 + 15*0.5 = 30.
        assertEquals(30.0, AttributeValueCalculator.calculateValue(10.0, mods, null), 1.0E-9);
    }

    @Test
    void multipliedTotalCompoundsInsteadOfSumming() {
        List<AttributeModifier> mods = List.of(mulTotal("a", 0.5), mulTotal("b", 0.5));
        // 10 * 1.5 * 1.5 = 22.5, not 10 * (1 + 0.5 + 0.5) = 20.
        assertEquals(22.5, AttributeValueCalculator.calculateValue(10.0, mods, null), 1.0E-9);
    }

    @Test
    void mixedOperationsFollowVanillaOrder() {
        List<AttributeModifier> mods = List.of(
                mulTotal("t2", 0.25),
                mulBase("mb2", 0.1),
                add("a2", 2.0),
                mulTotal("t1", 0.5),
                mulBase("mb1", 0.5),
                add("a1", 0.0));
        // d = 12; e = 12 + 6 + 1.2 = 19.2; * 1.5 = 28.8; * 1.25 = 36.0.
        assertEquals(36.0, AttributeValueCalculator.calculateValue(10.0, mods, null), 1.0E-9);
    }

    @Test
    void matchesVanillaAttributeInstanceForEveryOperationMix() {
        RangedAttribute attribute = new RangedAttribute("test.value_calculator", 10.0, 0.0, 1000.0);
        List<List<AttributeModifier>> cases = List.of(
                List.of(),
                List.of(add("v1", 2.5)),
                List.of(add("v1", 2.5), mulBase("v2", 0.25), mulBase("v3", -0.1)),
                List.of(mulTotal("v1", 0.5), mulTotal("v2", 0.5), mulTotal("v3", -0.2)),
                List.of(add("v1", 3.0), mulBase("v2", 0.5), mulTotal("v3", 0.5), mulTotal("v4", 0.25), add("v5", -1.0)));
        for (List<AttributeModifier> mods : cases) {
            double expected = vanillaValue(attribute, 10.0, mods);
            double actual = AttributeValueCalculator.calculateValue(10.0, mods, attribute);
            assertEquals(expected, actual, 1.0E-9, "mix " + mods);
        }
    }

    @Test
    void sanitizesThroughBoundAttribute() {
        RangedAttribute attribute = new RangedAttribute("test.clamped", 0.0, 0.0, 100.0);
        assertEquals(100.0, AttributeValueCalculator.calculateValue(150.0, List.of(), attribute), 1.0E-9);
        assertEquals(0.0, AttributeValueCalculator.calculateValue(-5.0, List.of(), attribute), 1.0E-9);
        assertEquals(100.0, AttributeValueCalculator.calculateValue(40.0,
                List.of(mulTotal("over", 2.0)), attribute), 1.0E-9);
    }

    @Test
    void calculateItemValueEvaluatesOnlyTheRequestedAttribute() {
        Holder<Attribute> attack = attackDamage();
        Holder<Attribute> speed = movementSpeed();
        double attackBase = attack.value().getDefaultValue();
        ItemAttributeModifiers component = ItemAttributeModifiers.builder()
                .add(attack, add("flat", 3.0), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(attack, mulTotal("pct1", 0.5), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(attack, mulTotal("pct2", 0.5), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .add(speed, mulBase("speed", 0.2), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .build();

        assertEquals((attackBase + 3.0) * 1.5 * 1.5,
                AttributeValueCalculator.calculateItemValue(component, attack), 1.0E-9);
        assertEquals(speed.value().getDefaultValue() * 1.2,
                AttributeValueCalculator.calculateItemValue(component, speed), 1.0E-9);
        assertEquals(3, AttributeValueCalculator.modifiersFor(component, attack).size());
        assertTrue(AttributeValueCalculator.modifiersFor(component, speed).stream()
                .allMatch(m -> m.amount() == 0.2));
    }

    @Test
    void calculateItemValueWithoutComponentReturnsAttributeDefault() {
        Holder<Attribute> attack = attackDamage();
        assertEquals(attack.value().getDefaultValue(),
                AttributeValueCalculator.calculateItemValue(null, attack), 1.0E-9);
        assertEquals(List.of(), AttributeValueCalculator.modifiersFor(null, attack));
        assertEquals(attack.value().getDefaultValue(),
                AttributeValueCalculator.calculateItemValue(ItemAttributeModifiers.EMPTY, attack), 1.0E-9);
    }

    @Test
    void modifiersForReturnsImmutableSnapshot() {
        Holder<Attribute> attack = attackDamage();
        ItemAttributeModifiers component = ItemAttributeModifiers.builder()
                .add(attack, add("only", 1.0), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
                .build();
        List<AttributeModifier> snapshot = AttributeValueCalculator.modifiersFor(component, attack);
        assertThrowsUnsupported(() -> snapshot.clear());
    }

    private static void assertThrowsUnsupported(Runnable action) {
        try {
            action.run();
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new AssertionError("expected UnsupportedOperationException");
    }
}
