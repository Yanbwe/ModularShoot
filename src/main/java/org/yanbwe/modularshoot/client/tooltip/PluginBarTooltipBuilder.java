package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.degradation.PluginDegradationHandler;
import org.yanbwe.modularshoot.degradation.PluginTypeDegradationHandler;
import org.yanbwe.modularshoot.plugin.EffectiveSlotService;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeRegistry;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;

/**
 * Builds the plugin-bar section of a gun's tooltip.
 *
 * <h2>Display layers</h2>
 * <ul>
 *   <li><b>Default</b> — a compact install status: the grey {@code 插件:}
 *       header followed by each installed plugin's name line (with its lock
 *       anchor and colour) and its grey brief line, or {@code 未安装} when
 *       nothing is installed. Category headers, slot counts, full descriptions
 *       and slot details stay collapsed until Shift.</li>
 *   <li><b>Shift held</b> — the expanded layout: one
 *       {@code [类型名]（已安装数/插槽数）} header per configured category
 *       (sorted by {@code priority} descending, always shown even when
 *       empty), followed by each installed plugin's name line, its brief and
 *       its description paragraphs from the shared
 *       {@link PluginDescriptionRenderer}. The description and brief lines are
 *       the exact components the plugin item tooltip shows before
 *       installation.</li>
 * </ul>
 *
 * <p><b>Degradation handling:</b>
 * <ul>
 *   <li><b>Missing category definition:</b> installed plugins whose
 *       {@code installedTypeId} points to a removed category definition are
 *       grouped into a trailing grey {@code [未知种类]} section via
 *       {@link PluginTypeDegradationHandler#groupPluginsByType}. The section is
 *       always last and uses
 *       {@link PluginTypeDegradationHandler#getDegradedTypeName()} as its
 *       header. The compact status keeps those plugin names visible, so the
 *       warning is never hidden by the default layer.</li>
 *   <li><b>Missing plugin definition:</b> an installed plugin whose
 *       {@code pluginId} no longer resolves is rendered as a grey
 *       {@code [失效插件] <path>} name with no brief or description, via
 *       {@link PluginDegradationHandler#getDegradedPluginName}.</li>
 * </ul>
 *
 * @see TooltipBuilder
 * @see PluginDescriptionRenderer
 */
public final class PluginBarTooltipBuilder {
    private PluginBarTooltipBuilder() {
    }

    /**
     * Builds the plugin-bar lines for the modifier keys currently held.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the viewing player (reserved for per-player filtering); may be {@code null}
     * @param registryAccess the runtime registry view
     * @return the plugin-bar lines; empty when the gun has no slot
     *         configuration or its definition is missing
     */
    public static List<Component> buildPluginBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess) {
        return buildPluginBar(gunStack, viewingPlayer, registryAccess, TooltipView.current());
    }

    /**
     * Builds the plugin-bar lines for an explicit tooltip layer.
     *
     * @param gunStack       the gun item stack
     * @param viewingPlayer  the viewing player (reserved for per-player filtering); may be {@code null}
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     * @return the plugin-bar lines; empty when the gun has no slot
     *         configuration or its definition is missing
     */
    public static List<Component> buildPluginBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess,
            TooltipView view) {
        Objects.requireNonNull(view, "view");
        Optional<GunDefinition> gunDefOpt = ModularShootAPI.getGunId(gunStack)
                .flatMap(gunId -> ModularShootAPI.getGunDefinition(registryAccess, gunId))
                .map(org.yanbwe.modularshoot.api.GunView::definition);
        if (gunDefOpt.isEmpty()) {
            // Gun definition missing: TooltipBuilder already replaced the
            // tooltip with the degraded name; no plugin bar is rendered.
            return List.of();
        }

        // Effective slot configuration: gun base slots ∪ every installed
        // plugin's adds_slots, so slot-adding plugins and their created slot
        // types show up in the bar.
        Map<ResourceLocation, Integer> slots = EffectiveSlotService.effectiveSlots(gunStack, registryAccess);
        if (slots.isEmpty()) {
            return List.of();
        }

        List<PluginInstance> installed = ModularShootAPI.getInstalledPlugins(gunStack);
        if (!view.shift()) {
            return buildInstallStatus(installed, registryAccess);
        }
        return buildExpandedBar(installed, slots, registryAccess);
    }

    /**
     * Reports whether the gun's plugin bar has an expanded layout to reveal:
     * the gun has at least one effective slot. Used to decide the Shift hint.
     *
     * @param gunStack       the gun item stack
     * @param registryAccess the runtime registry view
     * @return {@code true} when the effective slot configuration is non-empty
     */
    static boolean hasExpandablePluginBar(ItemStack gunStack, RegistryAccess registryAccess) {
        return !EffectiveSlotService.effectiveSlots(gunStack, registryAccess).isEmpty();
    }

    // ------------------------------------------------------------------
    // Default layer: compact install status
    // ------------------------------------------------------------------

    /**
     * Builds the compact install status: the grey header, then each installed
     * plugin's name line and brief line, or {@code 未安装} when nothing is
     * installed. Full descriptions, category headers and slot counts are not
     * part of this layer.
     *
     * @param installed      the installed plugin instances in gun order
     * @param registryAccess the runtime registry view
     * @return the status lines
     */
    private static List<Component> buildInstallStatus(
            List<PluginInstance> installed, RegistryAccess registryAccess) {
        List<Component> lines = new ArrayList<>(1 + installed.size() * 2);
        lines.add(Component.translatable("modularshoot.tooltip.plugin_header")
                .withStyle(ChatFormatting.GRAY));
        if (installed.isEmpty()) {
            lines.add(Component.literal("  ").append(Component.translatable("modularshoot.tooltip.plugins_none")
                    .withStyle(ChatFormatting.GRAY)));
            return lines;
        }
        for (PluginInstance plugin : installed) {
            lines.addAll(buildCompactPluginLines(plugin, registryAccess));
        }
        return lines;
    }

    /**
     * Builds the lines shared by the default and the expanded layer for one
     * installed plugin: the name line ({@code ⚓} when locked, coloured
     * display name) and the grey brief line when the definition carries a
     * brief. A degraded plugin yields only its grey {@code [失效插件] <path>}
     * name line, never a brief.
     *
     * @param plugin         the installed plugin instance
     * @param registryAccess the runtime registry view
     * @return the name line and, when present, the brief line
     */
    private static List<Component> buildCompactPluginLines(
            PluginInstance plugin, RegistryAccess registryAccess) {
        List<Component> lines = new ArrayList<>(2);
        Component anchor = plugin.locked()
                ? Component.translatable("modularshoot.tooltip.locked_anchor") : Component.literal("");
        if (PluginDegradationHandler.isPluginDefinitionMissing(plugin, registryAccess)) {
            lines.add(Component.literal("  ").append(anchor)
                    .append(PluginDegradationHandler.getDegradedPluginName(plugin)));
            return lines;
        }
        Optional<PluginDefinition> defOpt = ModularShootAPI.getPluginDefinition(registryAccess, plugin.pluginId())
                .map(org.yanbwe.modularshoot.api.PluginView::definition);
        if (defOpt.isEmpty()) {
            // Defensive: isPluginDefinitionMissing should have caught this.
            lines.add(Component.literal("  " + plugin.pluginId().getPath())
                    .withStyle(ChatFormatting.GRAY));
            return lines;
        }
        PluginDefinition def = defOpt.get();
        String name = def.name().filter(s -> !s.isEmpty()).orElse(plugin.pluginId().getPath());
        MutableComponent nameComp = TooltipUtils.resolveText(name);
        Optional<String> color = def.color();
        if (color.isPresent()) {
            nameComp = nameComp.withColor(TooltipUtils.parseHexColor(color.get()));
        }
        lines.add(Component.literal("  ").append(anchor).append(nameComp));
        // The brief line is exactly the component the expanded layer and the
        // plugin item tooltip emit before installation.
        def.brief().filter(s -> !s.isEmpty()).ifPresent(brief ->
                lines.add(TooltipUtils.resolveText(brief).withStyle(ChatFormatting.GRAY)));
        return lines;
    }

    // ------------------------------------------------------------------
    // Shift layer: expanded slots, briefs and descriptions
    // ------------------------------------------------------------------

    /**
     * Builds the expanded bar: category headers with installed/slot counts
     * followed by every installed plugin's name, brief and description
     * paragraphs.
     *
     * @param installed      the installed plugin instances in gun order
     * @param slots          the effective slot configuration
     * @param registryAccess the runtime registry view
     * @return the expanded lines
     */
    private static List<Component> buildExpandedBar(
            List<PluginInstance> installed,
            Map<ResourceLocation, Integer> slots,
            RegistryAccess registryAccess) {
        // Group installed plugins by category; missing-category
        // instances are placed in the trailing UNKNOWN_TYPE_ID group.
        Map<ResourceLocation, List<PluginInstance>> grouped =
                PluginTypeDegradationHandler.groupPluginsByType(installed, registryAccess);

        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("modularshoot.tooltip.plugin_header")
                .withStyle(ChatFormatting.GRAY));

        List<SlotEntry> slotEntries = collectSlotEntries(slots, registryAccess);
        for (SlotEntry entry : slotEntries) {
            // 口径统一：已装计数按 installedTypeId 全量统计，与 EffectiveSlotService 超编判定同口径。
            int installedCount = (int) installed.stream()
                    .filter(p -> p.installedTypeId().equals(entry.typeId()))
                    .count();
            lines.add(buildTypeHeader(entry, installedCount));
            List<PluginInstance> plugins = grouped.getOrDefault(entry.typeId(), List.of());
            for (PluginInstance plugin : plugins) {
                lines.addAll(buildExpandedPluginLines(plugin, registryAccess));
            }
        }

        List<PluginInstance> unknownPlugins = grouped.get(PluginTypeDegradationHandler.UNKNOWN_TYPE_ID);
        if (unknownPlugins != null && !unknownPlugins.isEmpty()) {
            lines.add(PluginTypeDegradationHandler.getDegradedTypeName());
            for (PluginInstance plugin : unknownPlugins) {
                lines.addAll(buildExpandedPluginLines(plugin, registryAccess));
            }
        }
        return lines;
    }

    // ------------------------------------------------------------------
    // Slot entries
    // ------------------------------------------------------------------

    /**
     * Collects the gun's slot configuration entries, sorted by category
     * priority descending then by category id ascending.
     *
     * @param slots          the gun's slot configuration (category id → count)
     * @param registryAccess the runtime registry view
     * @return a sorted list of {@link SlotEntry}
     */
    private static List<SlotEntry> collectSlotEntries(
            Map<ResourceLocation, Integer> slots, RegistryAccess registryAccess) {
        List<SlotEntry> entries = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Integer> e : slots.entrySet()) {
            ResourceLocation typeId = e.getKey();
            Optional<PluginTypeDefinition> defOpt =
                    PluginTypeRegistry.getPluginType(registryAccess, typeId);
            entries.add(new SlotEntry(typeId, defOpt.orElse(null), e.getValue()));
        }
        entries.sort(PluginBarTooltipBuilder::compareSlots);
        return entries;
    }

    /**
     * Compares two slot entries for tooltip ordering: category priority
     * descending, then category id ascending. Missing definitions use priority
     * {@code 0}.
     *
     * @param a the first entry
     * @param b the second entry
     * @return a negative integer if {@code a} should appear before {@code b}
     */
    private static int compareSlots(SlotEntry a, SlotEntry b) {
        int pa = a.definition() != null ? a.definition().priority() : 0;
        int pb = b.definition() != null ? b.definition().priority() : 0;
        int byPriority = Integer.compare(pb, pa);
        if (byPriority != 0) {
            return byPriority;
        }
        return a.typeId().compareTo(b.typeId());
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    /**
     * Builds the category header line {@code [类型名]（已安装数/插槽数）}; the
     * category name is coloured with its definition {@code color} when present
     * and the count suffix is grey.
     *
     * @param entry          the slot entry
     * @param installedCount the number of plugins installed in this category
     * @return a {@link Component} header line
     */
    private static Component buildTypeHeader(SlotEntry entry, int installedCount) {
        String name = entry.definition() != null
                ? entry.definition().name().filter(s -> !s.isEmpty()).orElse(entry.typeId().getPath())
                : entry.typeId().getPath();
        MutableComponent nameComp = Component.literal("[")
                .append(TooltipUtils.resolveText(name))
                .append(Component.literal("]"));
        if (entry.definition() != null) {
            Optional<String> color = entry.definition().color();
            if (color.isPresent()) {
                nameComp = nameComp.withColor(TooltipUtils.parseHexColor(color.get()));
            }
        }
        return nameComp.append(Component.translatable("modularshoot.tooltip.slot_count",
                installedCount, entry.slotCount()).withStyle(ChatFormatting.GRAY));
    }

    /**
     * Builds the expanded lines for a single installed plugin: the name line
     * ({@code ⚓} when locked), the grey brief line and the description
     * paragraphs produced by {@link PluginDescriptionRenderer} in expanded
     * mode. A degraded plugin yields only its grey
     * {@code [失效插件] <path>} name line.
     *
     * @param plugin         the installed plugin instance
     * @param registryAccess the runtime registry view
     * @return the rendered lines
     */
    private static List<Component> buildExpandedPluginLines(
            PluginInstance plugin, RegistryAccess registryAccess) {
        // Name and brief come from the same helper as the default layer, so
        // both layers resolve them identically.
        List<Component> lines = new ArrayList<>(buildCompactPluginLines(plugin, registryAccess));
        if (!PluginDegradationHandler.isPluginDefinitionMissing(plugin, registryAccess)) {
            ModularShootAPI.getPluginDefinition(registryAccess, plugin.pluginId())
                    .map(org.yanbwe.modularshoot.api.PluginView::definition)
                    .ifPresent(def -> lines.addAll(PluginDescriptionRenderer.render(def, true)));
        }
        return lines;
    }

    // ------------------------------------------------------------------
    // Internal data carrier
    // ------------------------------------------------------------------

    /**
     * Immutable carrier for a configured slot entry: category id, definition
     * (nullable when missing), and slot count.
     *
     * @param typeId     the category id
     * @param definition the category definition, or {@code null} when missing
     * @param slotCount  the number of slots configured for this category
     */
    private record SlotEntry(
            ResourceLocation typeId,
            @Nullable PluginTypeDefinition definition,
            int slotCount
    ) {
    }
}
