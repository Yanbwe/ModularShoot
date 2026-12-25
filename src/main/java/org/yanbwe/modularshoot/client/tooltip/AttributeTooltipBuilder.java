package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.GunView;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.attribute.AttributeValueCalculator;
import org.yanbwe.modularshoot.degradation.AttributeBindsDegradationHandler;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;

/**
 * Builds the attribute-bar section of a gun's tooltip.
 *
 * <p>Every registered {@code attribute_meta} entry whose {@code binds} target
 * is still registered is considered, sorted by {@code priority} descending
 * then by logical id ascending, and rendered as
 * {@code "  <name>: <value> [unit]"}.</p>
 *
 * <h2>One display path for both attribute mounts</h2>
 * <ul>
 *   <li><b>Player context present</b> — the value of every displayed attribute
 *       is {@link AttributeResolver#readFinalValue readFinalValue(player, logicalId, access)},
 *       the exact value the shooting pipeline reads. Equipment, potions and
 *       accessories on the holder are therefore reflected immediately. The bar
 *       ends with the "values based on holder" note. ITEM- and PLAYER-mounted
 *       guns share this path.</li>
 *   <li><b>No player context</b> (inventory previews, creative tabs, command
 *       previews without a player) — the value is a base value computed by
 *       {@link AttributeValueCalculator}. ITEM-mounted guns evaluate the
 *       stack's {@code ATTRIBUTE_MODIFIERS} component with vanilla stacking
 *       order on top of the bound attribute's default value; PLAYER-mounted
 *       guns use the definition's declared {@code stats} (falling back to
 *       {@code AttributeMeta.defaultValue()}). The bar ends with the
 *       "base values" note.</li>
 * </ul>
 *
 * <h2>Display layers</h2>
 * <ul>
 *   <li><b>Default</b> — only attributes whose value differs from the
 *       metadata default, plus any attribute with {@code force_show = true}:
 *       the gun's core numbers.</li>
 *   <li><b>Shift or Ctrl held</b> — every registered attribute is listed.</li>
 * </ul>
 *
 * <h2>Degradation</h2>
 * <p>Attributes whose {@code binds} target is unregistered in the vanilla
 * {@code ATTRIBUTE} registry are silently skipped via
 * {@link AttributeBindsDegradationHandler#isAttributeRegistered}.</p>
 *
 * @see TooltipBuilder
 * @see AttributeValueCalculator
 */
public final class AttributeTooltipBuilder {
    private AttributeTooltipBuilder() {
    }

    /**
     * Builds the attribute-bar lines for the modifier keys currently held.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the viewing player; {@code null} selects the base-value layer
     * @param registryAccess the runtime registry view
     * @return the attribute-bar lines (header, rows, value note); empty when
     *         nothing is displayable
     */
    public static List<Component> buildAttributeBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess) {
        return buildAttributeBar(gunStack, viewingPlayer, registryAccess, TooltipView.current());
    }

    /**
     * Builds the attribute-bar lines for an explicit tooltip layer.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the viewing player; {@code null} selects the base-value layer
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     * @return the attribute-bar lines (header, rows, value note); empty when
     *         nothing is displayable
     */
    public static List<Component> buildAttributeBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess,
            TooltipView view) {
        Objects.requireNonNull(view, "view");
        Optional<Registry<AttributeMeta>> registryOpt =
                registryAccess.registry(ModularShootRegistries.ATTRIBUTE_META_KEY);
        if (registryOpt.isEmpty()) {
            return List.of();
        }
        Registry<AttributeMeta> registry = registryOpt.get();

        AttributeBarValues computed =
                computeAttributeBarValues(gunStack, viewingPlayer, registryAccess);
        List<AttributeEntry> entries =
                collectEntries(registry, computed.values(), view.showsAllAttributes());
        if (entries.isEmpty()) {
            return List.of();
        }
        entries.sort(AttributeTooltipBuilder::compareEntries);

        List<Component> lines = new ArrayList<>(entries.size() + 2);
        lines.add(Component.translatable("modularshoot.tooltip.attribute_header")
                .withStyle(ChatFormatting.GRAY));
        for (AttributeEntry entry : entries) {
            lines.add(buildLine(entry));
        }
        lines.add(Component.translatable(computed.playerContext()
                        ? "modularshoot.tooltip.attribute_holder_note"
                        : "modularshoot.tooltip.attribute_base_note")
                .withStyle(ChatFormatting.GRAY));
        return lines;
    }

    /**
     * Reports whether the default layer hides at least one attribute of this
     * gun, i.e. whether expanding (Ctrl or Shift) would reveal more rows.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the viewing player; may be {@code null}
     * @param registryAccess the runtime registry view
     * @return {@code true} when the unfiltered list is longer than the default one
     */
    static boolean hasHiddenAttributes(
            ItemStack gunStack, @Nullable Player viewingPlayer, RegistryAccess registryAccess) {
        Optional<Registry<AttributeMeta>> registryOpt =
                registryAccess.registry(ModularShootRegistries.ATTRIBUTE_META_KEY);
        if (registryOpt.isEmpty()) {
            return false;
        }
        Registry<AttributeMeta> registry = registryOpt.get();
        AttributeBarValues computed =
                computeAttributeBarValues(gunStack, viewingPlayer, registryAccess);
        return collectEntries(registry, computed.values(), false).size()
                < collectEntries(registry, computed.values(), true).size();
    }

    // ------------------------------------------------------------------
    // Value computation
    // ------------------------------------------------------------------

    /**
     * Computes the attribute values shown on a gun's tooltip.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the player viewing the tooltip, or {@code null}
     * @param registryAccess the runtime registry view
     * @return a map of bound vanilla attribute id → value; empty when the gun
     *         or the metadata registry cannot be resolved
     */
    static Map<ResourceLocation, Double> computeAttributeValues(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess) {
        return computeAttributeBarValues(gunStack, viewingPlayer, registryAccess).values();
    }

    /**
     * Computes the displayed values and which layer they belong to.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the player viewing the tooltip, or {@code null}
     * @param registryAccess the runtime registry view
     * @return the computed values keyed by bound vanilla attribute id, plus
     *         whether they are the holder's final values ({@code true}) or
     *         base values ({@code false})
     */
    private static AttributeBarValues computeAttributeBarValues(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess) {
        Registry<AttributeMeta> registry = registryAccess
                .registry(ModularShootRegistries.ATTRIBUTE_META_KEY)
                .orElse(null);
        if (registry == null) {
            return new AttributeBarValues(Map.of(), false);
        }
        if (viewingPlayer != null) {
            return new AttributeBarValues(computeHolderFinalValues(viewingPlayer, registry, registryAccess), true);
        }
        Optional<GunDefinition> gunDefOpt = ModularShootAPI.resolveGunId(gunStack, registryAccess)
                .flatMap(gunId -> ModularShootAPI.getGunDefinition(registryAccess, gunId))
                .map(GunView::definition);
        if (gunDefOpt.isEmpty()) {
            return new AttributeBarValues(Map.of(), false);
        }
        GunDefinition gunDef = gunDefOpt.get();
        if (gunDef.attributeMount() == AttributeMount.ITEM) {
            return new AttributeBarValues(computeItemSideBaseValues(gunStack, registry), false);
        }
        return new AttributeBarValues(computeDeclaredBaseValues(gunDef, registry), false);
    }

    /**
     * Reads the holder's final value for every registered, non-degraded
     * logical attribute through {@link AttributeResolver#readFinalValue}.
     *
     * @param player         the attribute holder
     * @param registry       the attribute metadata registry
     * @param registryAccess the runtime registry view
     * @return a map of bound vanilla attribute id → final value
     */
    private static Map<ResourceLocation, Double> computeHolderFinalValues(
            Player player, Registry<AttributeMeta> registry, RegistryAccess registryAccess) {
        Map<ResourceLocation, Double> result = new HashMap<>();
        for (Map.Entry<ResourceKey<AttributeMeta>, AttributeMeta> regEntry : registry.entrySet()) {
            ResourceLocation logicalId = regEntry.getKey().location();
            AttributeMeta meta = regEntry.getValue();
            if (!AttributeBindsDegradationHandler.isAttributeRegistered(meta.binds())) {
                continue;
            }
            result.put(meta.binds(), AttributeResolver.readFinalValue(player, logicalId, registryAccess));
        }
        return result;
    }

    /**
     * Computes the item-side base values of an ITEM-mounted gun: the stack's
     * {@code ATTRIBUTE_MODIFIERS} component evaluated by
     * {@link AttributeValueCalculator} for every registered, non-degraded
     * attribute. The base is the bound attribute's vanilla default value, so
     * the result matches what the holder's attribute instance would compute
     * from the same modifiers alone.
     *
     * @param gunStack the gun stack carrying the modifiers
     * @param registry the attribute metadata registry
     * @return a map of bound vanilla attribute id → base value
     */
    private static Map<ResourceLocation, Double> computeItemSideBaseValues(
            ItemStack gunStack, Registry<AttributeMeta> registry) {
        ItemAttributeModifiers itemModifiers = gunStack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        Map<ResourceLocation, Double> result = new HashMap<>();
        for (Map.Entry<ResourceKey<AttributeMeta>, AttributeMeta> regEntry : registry.entrySet()) {
            AttributeMeta meta = regEntry.getValue();
            if (!AttributeBindsDegradationHandler.isAttributeRegistered(meta.binds())) {
                continue;
            }
            Holder<Attribute> holder = BuiltInRegistries.ATTRIBUTE.getHolder(meta.binds()).orElse(null);
            if (holder == null) {
                continue;
            }
            result.put(meta.binds(), AttributeValueCalculator.calculateItemValue(itemModifiers, holder));
        }
        return result;
    }

    /**
     * Computes the declared base values of a PLAYER-mounted gun without a
     * player context: declared {@code stats} first, then the metadata default.
     *
     * @param gunDef   the resolved gun definition
     * @param registry the attribute metadata registry
     * @return a map of bound vanilla attribute id → base value
     */
    private static Map<ResourceLocation, Double> computeDeclaredBaseValues(
            GunDefinition gunDef, Registry<AttributeMeta> registry) {
        Map<ResourceLocation, Double> result = new HashMap<>();
        for (Map.Entry<ResourceKey<AttributeMeta>, AttributeMeta> regEntry : registry.entrySet()) {
            ResourceLocation logicalId = regEntry.getKey().location();
            AttributeMeta meta = regEntry.getValue();
            if (!AttributeBindsDegradationHandler.isAttributeRegistered(meta.binds())) {
                continue;
            }
            result.put(meta.binds(), baseValue(gunDef, logicalId, meta));
        }
        return result;
    }

    /**
     * Resolves a declared base value for a logical attribute: the gun
     * definition's {@code stats} value takes priority, otherwise the
     * metadata's default value is used.
     *
     * @param gunDef    the resolved gun definition
     * @param logicalId the logical attribute id
     * @param meta      the attribute metadata
     * @return the base value
     */
    private static double baseValue(GunDefinition gunDef, ResourceLocation logicalId, AttributeMeta meta) {
        return gunDef.stats().getOrDefault(logicalId, meta.defaultValue());
    }

    // ------------------------------------------------------------------
    // Collection & filtering
    // ------------------------------------------------------------------

    /**
     * Collects visible attribute entries from the registry.
     *
     * @param registry  the attribute metadata registry
     * @param computed  the pre-computed attribute values keyed by bound id
     * @param showAll   {@code true} lists every attribute, {@code false} keeps
     *                  only non-default values and {@code force_show} entries
     * @return the visible entries in registry order
     */
    private static List<AttributeEntry> collectEntries(
            Registry<AttributeMeta> registry,
            Map<ResourceLocation, Double> computed,
            boolean showAll) {
        List<AttributeEntry> entries = new ArrayList<>();
        for (Map.Entry<ResourceKey<AttributeMeta>, AttributeMeta> regEntry : registry.entrySet()) {
            ResourceLocation attrId = regEntry.getKey().location();
            AttributeMeta meta = regEntry.getValue();

            if (!AttributeBindsDegradationHandler.isAttributeRegistered(meta.binds())) {
                continue;
            }

            double currentValue = computed.getOrDefault(meta.binds(), 0.0);
            boolean show = showAll || meta.forceShow() || currentValue != meta.defaultValue();
            if (!show) {
                continue;
            }
            entries.add(new AttributeEntry(attrId, meta, currentValue));
        }
        return entries;
    }

    // ------------------------------------------------------------------
    // Sorting
    // ------------------------------------------------------------------

    /**
     * Compares two attribute entries for tooltip ordering: priority
     * descending, then logical attribute id ascending.
     *
     * @param a the first entry
     * @param b the second entry
     * @return a negative integer if {@code a} should appear before {@code b}
     */
    private static int compareEntries(AttributeEntry a, AttributeEntry b) {
        int byPriority = Integer.compare(b.meta().priority(), a.meta().priority());
        if (byPriority != 0) {
            return byPriority;
        }
        return a.id().compareTo(b.id());
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    /**
     * Builds a single tooltip line: {@code "  <name>: <value> [unit]"} with the
     * name coloured by the metadata {@code color} and the value grey.
     *
     * @param entry the attribute entry to render
     * @return a {@link Component} line
     */
    private static Component buildLine(AttributeEntry entry) {
        AttributeMeta meta = entry.meta();
        int nameColor = meta.color().map(TooltipUtils::parseHexColor).orElse(0xFFFFFF);
        String valueText = TooltipUtils.formatValue(entry.value());

        MutableComponent nameComp = resolveAttributeName(meta.binds()).withColor(nameColor);
        MutableComponent line = Component.empty()
                .append(Component.literal("  "))
                .append(nameComp)
                .append(Component.literal(": "))
                .append(Component.literal(valueText).withStyle(ChatFormatting.GRAY));
        // 单位是翻译键（如 modularshoot.unit.per_second），渲染在数值之后，样式与数值一致。
        meta.unit().ifPresent(unit ->
                line.append(Component.literal(" ").withStyle(ChatFormatting.GRAY))
                        .append(Component.translatable(unit).withStyle(ChatFormatting.GRAY)));
        return line;
    }

    /**
     * Resolves the display-name component for an attribute by looking up
     * its vanilla {@code descriptionId} translation key.
     *
     * <p>Falls back to the binds id path when the attribute holder cannot
     * be resolved (should not happen after the degradation guard, but is
     * defensive).</p>
     *
     * @param bindsId the vanilla attribute id
     * @return a {@link MutableComponent} for the attribute name
     */
    static MutableComponent resolveAttributeName(ResourceLocation bindsId) {
        Optional<Holder.Reference<Attribute>> holderOpt =
                BuiltInRegistries.ATTRIBUTE.getHolder(bindsId);
        if (holderOpt.isPresent()) {
            String descriptionId = holderOpt.get().value().getDescriptionId();
            return Component.translatable(descriptionId);
        }
        return Component.literal(bindsId.getPath());
    }

    /**
     * Computed attribute values plus the layer they belong to.
     *
     * @param values        bound vanilla attribute id → displayed value
     * @param playerContext {@code true} when the values are the holder's final
     *                      values, {@code false} when they are base values
     */
    private record AttributeBarValues(Map<ResourceLocation, Double> values, boolean playerContext) {
    }

    /**
     * One visible attribute row.
     *
     * @param id    the logical attribute id (sorting tie-breaker)
     * @param meta  the attribute metadata
     * @param value the value to display
     */
    private record AttributeEntry(ResourceLocation id, AttributeMeta meta, double value) {
    }
}
