package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.plugin.TraitMergeService;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;

/**
 * Builds the trait-bar section of a gun's tooltip.
 *
 * <p>Only traits the gun actually declares take part: the merged map from
 * {@link TraitMergeService} holds the gun's inherent traits and the traits
 * contributed by installed plugins, while the {@code modularshoot:traits}
 * registry only supplies display metadata. A registered trait definition that
 * is absent from the merged map is not part of this gun and never shows up,
 * even when its definition has {@code force_show = true}. Visible traits are
 * sorted by {@code priority} descending then by id ascending and rendered as
 * coloured {@link Component} lines.</p>
 *
 * <h2>Display layers</h2>
 * <ul>
 *   <li><b>Default (no modifier key)</b> — the trait list is hidden.</li>
 *   <li><b>Shift held</b> — lists every visible trait: declared traits whose
 *       value is {@code true}, plus declared traits with
 *       {@code force_show = true}.</li>
 *   <li><b>Alt held</b> — same filtering as Shift, and each trait line is
 *       followed by a grey {@code |description} (or {@code |brief} when no
 *       description is set) detail line.</li>
 * </ul>
 *
 * <h2>Rendering rules</h2>
 * <ul>
 *   <li>The symbol {@code [♦]} (green) marks a {@code true} trait;
 *       {@code [×]} (red) marks a {@code false} trait.</li>
 *   <li>The trait name uses the metadata {@code color}; however, when
 *       {@code force_show = true} and the value is {@code false}, the name
 *       is rendered grey to signal "this trait exists but is not active".</li>
 *   <li>When the trait definition carries no {@code name}, the trait id
 *       path is used as a fallback.</li>
 *   <li>Display text ({@code name}, {@code description}, {@code brief})
 *       supports the {@code lang:} translation-key prefix via
 *       {@link TooltipUtils#resolveText}.</li>
 * </ul>
 *
 * @see TooltipBuilder
 * @see TraitMergeService
 */
public final class TraitTooltipBuilder {
    private TraitTooltipBuilder() {
    }

    /**
     * Builds the trait-bar tooltip lines for a gun stack.
     *
     * <p>Algorithm:
     * <ol>
     *   <li>Compute the final trait map via
     *       {@link TraitMergeService#computeTraits}.</li>
     *   <li>Iterate the {@code traits} registry; for each definition look up
     *       its value in the merged map. A trait the gun does not declare is
     *       skipped (the definition alone is global metadata, not part of
     *       this gun).</li>
     *   <li>Filter: keep declared traits whose value is {@code true} or
     *       whose {@code force_show} is {@code true}.</li>
     *   <li>Sort by {@code priority} descending, then by trait id
     *       ascending.</li>
     *   <li>Render a grey {@code "特性:"} header followed by one or two
     *       lines per trait (two when Alt is held and a description/brief
     *       exists).</li>
     * </ol>
     *
     * @param gunStack       the gun item stack to read traits from
     * @param viewingPlayer  the player viewing the tooltip (unused, reserved
     *                       for future per-player filtering); may be
     *                       {@code null}
     * @param registryAccess the runtime registry view
     * @return an ordered list of trait-bar components (including the
     *         {@code "特性:"} header); empty when no trait is displayable
     *         or the registry is absent
     */
    public static List<Component> buildTraitBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess) {
        return buildTraitBar(gunStack, viewingPlayer, registryAccess, TooltipView.current());
    }

    /**
     * Builds the trait-bar lines for an explicit tooltip layer.
     *
     * <p>The default layer hides the trait list entirely; Shift shows the
     * list and Alt shows the list with descriptions. The bar is omitted when
     * the gun has no visible trait at all, whatever the layer.</p>
     *
     * @param gunStack       the gun item stack to read traits from
     * @param viewingPlayer  the player viewing the tooltip (unused, reserved
     *                       for future per-player filtering); may be
     *                       {@code null}
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     * @return an ordered list of trait-bar components (including the
     *         {@code "特性:"} header); empty when no trait is displayable,
     *         the registry is absent or the layer hides traits
     */
    public static List<Component> buildTraitBar(
            ItemStack gunStack,
            @Nullable Player viewingPlayer,
            RegistryAccess registryAccess,
            TooltipView view) {
        Objects.requireNonNull(view, "view");
        List<TraitEntry> entries = visibleTraits(gunStack, registryAccess);
        if (entries.isEmpty() || !view.showsTraits()) {
            return List.of();
        }
        entries.sort(TraitTooltipBuilder::compareEntries);

        boolean alt = view.alt();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("modularshoot.tooltip.trait_header")
                .withStyle(ChatFormatting.GRAY));
        for (TraitEntry entry : entries) {
            lines.addAll(buildLines(entry, alt));
        }
        return lines;
    }

    /**
     * Reports whether the gun has at least one declared trait that the trait
     * bar would list (value {@code true} or {@code force_show}). Traits the
     * gun does not declare never count, so an empty trait map yields no trait
     * bar and no Alt hint.
     *
     * @param gunStack       the gun item stack
     * @param registryAccess the runtime registry view
     * @return {@code true} when the traits registry is present and the gun
     *         declares at least one visible trait
     */
    static boolean hasVisibleTraits(ItemStack gunStack, RegistryAccess registryAccess) {
        return !visibleTraits(gunStack, registryAccess).isEmpty();
    }

    /**
     * Collects the visible traits of a gun in registry order.
     *
     * @param gunStack       the gun item stack
     * @param registryAccess the runtime registry view
     * @return the visible entries; empty when the registry is absent or the
     *         gun declares no visible trait
     */
    private static List<TraitEntry> visibleTraits(ItemStack gunStack, RegistryAccess registryAccess) {
        Optional<Registry<Trait>> registryOpt =
                registryAccess.registry(ModularShootRegistries.TRAITS_KEY);
        if (registryOpt.isEmpty()) {
            return List.of();
        }
        Map<ResourceLocation, Boolean> traitValues =
                TraitMergeService.computeTraits(gunStack, registryAccess);
        return collectEntries(registryOpt.get(), traitValues);
    }

    // ------------------------------------------------------------------
    // Collection & filtering
    // ------------------------------------------------------------------

    /**
     * Collects visible trait entries from the registry.
     *
     * <p>Only trait ids present in the merged trait map are considered: that
     * map lists the traits the gun declares (inherent or via installed
     * plugins), and the registry only supplies their display metadata. A
     * declared trait is kept when its value is {@code true}, or when
     * {@code force_show} is {@code true}. A registered
     * trait the gun does not declare is skipped, so a global
     * {@code force_show} definition never leaks onto unrelated guns and an
     * empty trait map produces no trait bar and no Alt hint.</p>
     *
     * @param registry    the traits registry
     * @param traitValues the merged trait map from {@link TraitMergeService}
     * @return a list of visible {@link TraitEntry}
     */
    private static List<TraitEntry> collectEntries(
            Registry<Trait> registry,
            Map<ResourceLocation, Boolean> traitValues) {
        List<TraitEntry> entries = new ArrayList<>();
        for (Map.Entry<ResourceKey<Trait>, Trait> regEntry : registry.entrySet()) {
            ResourceLocation traitId = regEntry.getKey().location();
            Trait def = regEntry.getValue();
            Boolean declared = traitValues.get(traitId);
            if (declared == null) {
                // 枪未声明该 trait：注册表定义只是全局元数据，不能凭空出现在这把枪上。
                continue;
            }
            boolean value = declared;

            // Filter: show declared true traits, or declared force_show traits regardless of value.
            if (!value && !def.forceShow()) {
                continue;
            }
            entries.add(new TraitEntry(traitId, def, value));
        }
        return entries;
    }

    // ------------------------------------------------------------------
    // Sorting
    // ------------------------------------------------------------------

    /**
     * Compares two trait entries for tooltip ordering.
     *
     * <p>Primary sort key: {@code priority} descending. Secondary sort key:
     * trait id ascending.</p>
     *
     * @param a the first entry
     * @param b the second entry
     * @return a negative integer if {@code a} should appear before {@code b}
     */
    private static int compareEntries(TraitEntry a, TraitEntry b) {
        int byPriority = Integer.compare(b.def().priority(), a.def().priority());
        if (byPriority != 0) {
            return byPriority;
        }
        return a.id().compareTo(b.id());
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    /**
     * Builds the tooltip line(s) for a single trait entry.
     *
     * <p>Always produces one main line: {@code "  [symbol]name"}. When Alt
     * is held and a description or brief exists, a second grey detail line
     * {@code "   |detail"} is appended.</p>
     *
     * @param entry the trait entry to render
     * @param alt   whether Alt is held (expand description)
     * @return a list of 1 or 2 {@link Component} lines
     */
    private static List<Component> buildLines(TraitEntry entry, boolean alt) {
        List<Component> lines = new ArrayList<>(2);
        Trait def = entry.def();
        boolean value = entry.value();

        // Symbol: ♦ green for true, × red for false.
        Component symbol = value
                ? Component.literal("[♦]").withStyle(ChatFormatting.GREEN)
                : Component.literal("[×]").withStyle(ChatFormatting.RED);

        // Name: use definition name or fall back to id path.
        String nameText = def.name().filter(s -> !s.isEmpty()).orElse(entry.id().getPath());
        MutableComponent nameComp = TooltipUtils.resolveText(nameText);

        // Colour: grey when force_show && !value; otherwise use definition colour.
        if (def.forceShow() && !value) {
            nameComp = nameComp.withStyle(ChatFormatting.GRAY);
        } else {
            Optional<String> color = def.color();
            if (color.isPresent()) {
                nameComp = nameComp.withColor(TooltipUtils.parseHexColor(color.get()));
            }
        }

        lines.add(Component.empty()
                .append(Component.literal("  "))
                .append(symbol)
                .append(nameComp));

        // Alt: append description (or brief) detail line.
        if (alt) {
            Optional<String> detail = resolveDetail(def);
            detail.ifPresent(d -> lines.add(Component.empty()
                    .append(Component.literal("   |").withStyle(ChatFormatting.GRAY))
                    .append(TooltipUtils.resolveText(d).withStyle(ChatFormatting.GRAY))));
        }
        return lines;
    }

    /**
     * Resolves the detail text for the Alt-expanded view.
     *
     * <p>Returns the description when non-empty; otherwise falls back to the
     * brief when non-empty; otherwise empty.</p>
     *
     * @param def the trait definition
     * @return the detail text, or empty when neither is set
     */
    private static Optional<String> resolveDetail(Trait def) {
        String desc = def.description();
        if (desc != null && !desc.isEmpty()) {
            return Optional.of(desc);
        }
        return def.brief().filter(s -> !s.isEmpty());
    }

    // ------------------------------------------------------------------
    // Internal data carrier
    // ------------------------------------------------------------------

    /**
     * Immutable carrier for a collected trait entry's id, definition, and
     * current boolean value.
     *
     * @param id    the trait definition id (registry key)
     * @param def   the trait definition (display metadata, default value)
     * @param value the current merged boolean value
     */
    private record TraitEntry(
            ResourceLocation id,
            Trait def,
            boolean value
    ) {
    }
}
