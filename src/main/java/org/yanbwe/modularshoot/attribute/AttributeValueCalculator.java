package org.yanbwe.modularshoot.attribute;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.jetbrains.annotations.Nullable;

/**
 * Single source of truth for turning a base value and a set of attribute
 * modifiers into the final attribute value shown on tooltips.
 *
 * <p>The evaluation order mirrors vanilla {@code AttributeInstance#calculateValue}
 * exactly: all {@code ADD_VALUE} modifiers are summed first ({@code d});
 * {@code e} starts at {@code d}; each {@code ADD_MULTIPLIED_BASE} modifier adds
 * {@code d * amount} to {@code e}; each {@code ADD_MULTIPLIED_TOTAL} modifier
 * multiplies {@code e} by {@code 1 + amount} on its own; finally the bound
 * attribute's {@code sanitizeValue} clamps the result. Multiple
 * {@code ADD_MULTIPLIED_TOTAL} modifiers therefore compound instead of being
 * summed (two +50% modifiers give a 2.25x factor).</p>
 *
 * <p>The calculator only performs arithmetic; it never reads or mutates an
 * entity. Callers with a player context read the holder's final value through
 * {@link AttributeResolver#readFinalValue}; callers without one (item previews,
 * creative tabs, command previews) use this class to evaluate the item's own
 * modifiers and label the result as a base value.</p>
 */
public final class AttributeValueCalculator {

    private AttributeValueCalculator() {
    }

    /**
     * Evaluates a base value plus modifiers with vanilla semantics.
     *
     * @param baseValue the attribute's base value (before modifiers)
     * @param modifiers the modifiers to apply, in iteration order
     * @param attribute the bound vanilla attribute whose {@code sanitizeValue}
     *                  is applied to the result; {@code null} skips clamping
     * @return the final (sanitized) value
     */
    public static double calculateValue(
            double baseValue,
            Iterable<AttributeModifier> modifiers,
            @Nullable Attribute attribute) {
        double addValueSum = 0.0;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.operation() == AttributeModifier.Operation.ADD_VALUE) {
                addValueSum += modifier.amount();
            }
        }
        double d = baseValue + addValueSum;
        double e = d;
        for (AttributeModifier modifier : modifiers) {
            if (modifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_BASE) {
                e += d * modifier.amount();
            }
        }
        for (AttributeModifier modifier : modifiers) {
            if (modifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) {
                e *= 1.0 + modifier.amount();
            }
        }
        return attribute == null ? e : attribute.sanitizeValue(e);
    }

    /**
     * Evaluates the item-side value of one bound attribute: the attribute's
     * vanilla default value (the same base an entity's attribute instance
     * starts from) plus every modifier the item stack carries for that
     * attribute, then sanitized by the attribute itself.
     *
     * @param itemModifiers the stack's {@code ATTRIBUTE_MODIFIERS} component;
     *                      may be {@code null} when the stack carries none
     * @param attribute     the bound vanilla attribute
     * @return the final item-side value for the attribute
     */
    public static double calculateItemValue(
            @Nullable ItemAttributeModifiers itemModifiers,
            Holder<Attribute> attribute) {
        Attribute attr = attribute.value();
        return calculateValue(attr.getDefaultValue(), modifiersFor(itemModifiers, attribute), attr);
    }

    /**
     * Extracts the modifiers an {@code ATTRIBUTE_MODIFIERS} component carries
     * for one attribute, preserving the component's iteration order.
     *
     * @param itemModifiers the stack's component; may be {@code null}
     * @param attribute     the attribute to filter for
     * @return an immutable list of matching modifiers; empty when none match
     */
    public static List<AttributeModifier> modifiersFor(
            @Nullable ItemAttributeModifiers itemModifiers, Holder<Attribute> attribute) {
        if (itemModifiers == null) {
            return List.of();
        }
        List<AttributeModifier> result = new ArrayList<>();
        for (ItemAttributeModifiers.Entry entry : itemModifiers.modifiers()) {
            if (entry.attribute().equals(attribute)) {
                result.add(entry.modifier());
            }
        }
        return List.copyOf(result);
    }
}
