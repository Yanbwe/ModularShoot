package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.degradation.PluginTypeDegradationHandler;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeRegistry;

/**
 * Entry point for injecting tooltip sections into plugin item
 * ({@code modularshoot:plugin}) tooltips via NeoForge's
 * {@link ItemTooltipEvent}.
 *
 * <p>Registered on the NeoForge game event bus with
 * {@code value = Dist.CLIENT} so the class is only loaded on the physical
 * client. This prevents {@code ClassNotFoundException} for client-only
 * classes on a dedicated server.</p>
 *
 * <p><b>Tooltip layout injected:</b>
 * <ul>
 *   <li>{@code 可安装至: <categories>} — grey line listing every category
 *       whose tags intersect with the plugin's tags, sorted by category
 *       priority. When the plugin has no tags or every matching category
 *       definition is missing, the line degrades to
 *       {@code 可安装至: 未知} via
 *       {@link PluginTypeDegradationHandler#getDegradedInstallTarget()}.</li>
 *   <li>{@code <brief>} — grey one-line summary when present.</li>
 *   <li>{@code 互斥: <names>} — grey line listing every other registered plugin
 *       in the same {@code exclusive_group}, shown before installation so
 *       conflicts are visible in advance. A group without any other
 *       registered peer produces no line at all: raw group ids are an
 *       implementation detail and are never shown to players.</li>
 *   <li>{@code <description>} — the shared {@link PluginDescriptionRenderer}
 *       paragraph: a short description is shown in full, a long one is
 *       collapsed to a summary with a "hold Shift" hint and expanded by
 *       Shift.</li>
 *   <li>{@code 标签:} — Shift expands the tag list; the Shift hint line is
 *       emitted once even when the description already carries one.</li>
 * </ul>
 *
 * <p><b>Main-menu safety:</b> the handler skips injection when the viewing
 * player is {@code null} (e.g. search-tree population on startup), since the
 * plugin type registry is empty on the main menu and per-player registry
 * access requires a live player context.</p>
 *
 * @see TooltipBuilder
 * @see PluginTypeDegradationHandler
 */
@EventBusSubscriber(modid = ModularShoot.MODID, value = Dist.CLIENT)
public final class PluginTooltipBuilder {
    private PluginTooltipBuilder() {
    }

    /**
     * Reverse index over the plugin / plugin-type registries: {@code exclusiveGroup -> plugin ids} and
     * {@code tag -> plugin-type ids}, rebuilt lazily when the registry
     * version changes (i.e. after a datapack reload). Avoids the per-frame
     * O(N) full-registry scans for the mutual-exclusion and install-target
     * lookups.
     */
    private static final PluginTooltipIndex INDEX = new PluginTooltipIndex();

    /**
     * Injects the "可安装至" line, brief summary, and Shift-expanded tag
     * list into a plugin item's tooltip.
     *
     * <p>Guard clauses short-circuit in order of increasing cost:
     * <ol>
     *   <li>Item type check — is the stack a plugin item? (binding-aware:
     *       uses the viewing player's {@code RegistryAccess} when a player
     *       is available; on the main menu, where the player is
     *       {@code null}, falls back to the legacy overload)</li>
     *   <li>Player check — is a viewing player available (non-null)?</li>
     *   <li>Plugin id check — does the stack carry a {@code plugin_data}
     *       component?</li>
     * </ol>
     *
     * <p>After the guards, a binding-channel plugin that has not been attached
     * yet (no {@code plugin_data} component) gets a grey identity line
     * {@code 插件: <path>} inserted right below the item name. Native plugin items that already carry the component
     * skip this line so the display stays non-redundant.</p>
     *
     * <p>When the plugin definition is missing the tooltip degrades: a grey
     * {@code [失效插件] <path>} name line is added followed by the grey
     * {@code 可安装至: 未知} placeholder, and no brief or tag list is
     * rendered. When the definition is present the "可安装至" line is built
     * by reverse-looking-up every category whose tags intersect the plugin's
     * tags, filtering out missing category definitions via
     * {@link PluginTypeDegradationHandler#filterValidTypes}.</p>
     *
     * @param event the item tooltip event
     */
    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();

        @Nullable Player player = event.getEntity();
        // 绑定感知 isPlugin 判定：有玩家上下文时携带其 registryAccess（插件类型绑定）；
        // 主菜单预览（player 为 null，如搜索树填充）时退化到旧签名（组件 + Java API 绑定）。
        boolean isPlugin = player != null
                ? ModularShootAPI.isPlugin(stack, player.registryAccess())
                : ModularShootAPI.isPlugin(stack);
        if (!isPlugin) {
            return;
        }

        if (player == null) {
            return; // 主菜单预览场景：无玩家上下文，不注入 tooltip 段
        }

        // 身份标识行：绑定通道识别的插件在尚未
        // 附加 PLUGIN_DATA 组件时，在物品名之下插入灰色 "插件: <path>" 行，
        // 便于区分多把绑定插件。已附加组件的原生插件不显示该行，避免冗余。
        // 注意该行必须在插件 id 解析守卫之前注入——绑定插件尚无组件时
        // getPluginId 返回 empty 会提前 return。
        if (!stack.has(ModularShootDataComponents.PLUGIN_DATA.get())) {
            ModularShootAPI.resolvePluginId(stack, player.registryAccess()).ifPresent(pluginId ->
                    event.getToolTip().add(1,
                            Component.translatable("modularshoot.tooltip.bound_plugin")
                                    .withStyle(ChatFormatting.GRAY)
                                    .append(Component.literal(pluginId.getPath()))));
        }

        // 解析插件 id：组件优先（原生插件），绑定表兜底（绑定插件不附加组件，
        // getPluginId 恒空，必须经 resolvePluginId 才能继续
        // 渲染完整的"可安装至"/tag/brief 内容）。
        Optional<ResourceLocation> pluginIdOpt =
                ModularShootAPI.resolvePluginId(stack, player.registryAccess());
        if (pluginIdOpt.isEmpty()) {
            return;
        }

        RegistryAccess registryAccess = player.registryAccess();
        event.getToolTip().addAll(buildPluginLines(registryAccess, pluginIdOpt.get(), TooltipView.current()));
    }

    /**
     * Builds the description block appended to a plugin item's tooltip. The
     * caller owns the item-tooltip event; this method only resolves the
     * definition and renders it for the given modifier state so that both the
     * event path and the layer tests exercise the same code.
     *
     * @param registryAccess runtime registry view used to resolve the plugin
     *                       definition and its install-target types
     * @param pluginId       logical plugin id (component or binding channel)
     * @param view           modifier state deciding the description layer
     * @return ordered tooltip lines (never {@code null}, possibly empty)
     */
    static List<Component> buildPluginLines(RegistryAccess registryAccess, ResourceLocation pluginId, TooltipView view) {
        Optional<PluginDefinition> defOpt =
                ModularShootAPI.getPluginDefinition(registryAccess, pluginId)
                        .map(org.yanbwe.modularshoot.api.PluginView::definition);

        List<Component> lines = new ArrayList<>();
        if (defOpt.isEmpty()) {
            // Plugin definition missing: degrade to [失效插件] + 未知 install target.
            lines.add(Component.translatable("modularshoot.tooltip.degraded_plugin", pluginId.getPath())
                    .withStyle(ChatFormatting.GRAY));
            lines.add(PluginTypeDegradationHandler.getDegradedInstallTarget());
            return lines;
        }
        PluginDefinition def = defOpt.get();
        lines.add(buildInstallTargetLine(def, registryAccess));
        // One-line grey install guide so players know how to
        // actually attach the plugin (right-click inside a container).
        lines.add(Component.translatable("modularshoot.tooltip.install_hint")
                .withStyle(ChatFormatting.GRAY));
        // Surface the exclusive group before installation so a
        // later "mutually exclusive" failure never comes as a surprise.
        buildExclusiveGroupLine(lines, pluginId, def, registryAccess);
        addBriefLine(lines, def);
        // Shared description paragraph: identical components to the gun's
        // plugin bar once this plugin is installed.
        boolean descriptionCollapsible =
                PluginDescriptionRenderer.isLongDescription(def.description().orElse(null));
        lines.addAll(PluginDescriptionRenderer.render(def, view.shift()));
        addTagSection(lines, def, view, descriptionCollapsible);
        return lines;
    }

    // ------------------------------------------------------------------
    // 可安装至 line
    // ------------------------------------------------------------------

    /**
     * Builds the grey "可安装至: <categories>" line, or the degraded
     * "可安装至: 未知" placeholder when the plugin has no tags or every
     * matching category definition is missing.
     *
     * @param def            the plugin definition
     * @param registryAccess the runtime registry view
     * @return a grey {@link Component} line
     */
    private static Component buildInstallTargetLine(PluginDefinition def, RegistryAccess registryAccess) {
        List<ResourceLocation> pluginTags = def.tags();
        if (pluginTags.isEmpty()) {
            return PluginTypeDegradationHandler.getDegradedInstallTarget();
        }

        List<MatchedType> matched = findMatchingTypes(pluginTags, registryAccess);
        // filterValidTypes keeps only categories whose definitions still exist.
        // Matched types come from the registry so this is normally a no-op,
        // but the guard documents the degradation contract and protects
        // against future refactors that might source type ids from stored NBT
        
        List<ResourceLocation> validIds = PluginTypeDegradationHandler.filterValidTypes(
                matched.stream().map(MatchedType::id).toList(), registryAccess);
        if (validIds.isEmpty()) {
            return PluginTypeDegradationHandler.getDegradedInstallTarget();
        }

        matched.sort(PluginTooltipBuilder::compareTypes);
        Set<ResourceLocation> validSet = Set.copyOf(validIds);
        MutableComponent line = Component.translatable("modularshoot.tooltip.installable_to");
        boolean first = true;
        for (MatchedType entry : matched) {
            if (validSet.contains(entry.id())) {
                if (!first) {
                    line.append(Component.translatable("modularshoot.tooltip.list_separator"));
                }
                first = false;
                line.append(TooltipUtils.resolveText(resolveTypeName(entry.id(), entry.definition())));
            }
        }
        if (first) {
            return PluginTypeDegradationHandler.getDegradedInstallTarget();
        }
        return line.withStyle(ChatFormatting.GRAY);
    }

    /**
     * Reverse-looks-up every plugin category whose tag set intersects with
     * the given plugin tags.
     *
     * @param pluginTags     the plugin's tag ids
     * @param registryAccess the runtime registry view
     * @return a list of {@link MatchedType} entries; empty when no category
     *         matches or the registry is absent
     */
    private static List<MatchedType> findMatchingTypes(
            List<ResourceLocation> pluginTags, RegistryAccess registryAccess) {
        // Reverse index (tag -> plugin-type ids) avoids a full O(N) scan of the
        // plugin-type registry on every frame; the index is built once per
        // registry version and rebuilt after a datapack reload.
        Set<ResourceLocation> matchedIds = new LinkedHashSet<>();
        for (ResourceLocation tag : pluginTags) {
            matchedIds.addAll(INDEX.pluginTypeIdsByTag(registryAccess, tag));
        }
        List<MatchedType> matched = new ArrayList<>();
        for (ResourceLocation typeId : matchedIds) {
            PluginTypeRegistry.getPluginType(registryAccess, typeId).ifPresent(typeDef ->
                    matched.add(new MatchedType(typeId, typeDef)));
        }
        return matched;
    }

    /**
     * Resolves the display name of a plugin category, falling back to the
     * id path when the definition carries no name.
     *
     * @param typeId the category id
     * @param def    the category definition
     * @return the display name string
     */
    private static String resolveTypeName(ResourceLocation typeId, PluginTypeDefinition def) {
        return def.name().filter(s -> !s.isEmpty()).orElse(typeId.getPath());
    }

    /**
     * Compares two matched categories for "可安装至" ordering.
     *
     * <p>Primary sort key: category {@code priority} descending. Secondary
     * sort key: category id ascending.</p>
     *
     * @param a the first entry
     * @param b the second entry
     * @return a negative integer if {@code a} should appear before
     *         {@code b}
     */
    private static int compareTypes(MatchedType a, MatchedType b) {
        int byPriority = Integer.compare(b.definition().priority(), a.definition().priority());
        if (byPriority != 0) {
            return byPriority;
        }
        return a.id().compareTo(b.id());
    }

    // ------------------------------------------------------------------
    // Brief & tag section
    // ------------------------------------------------------------------

    /**
     * Adds the exclusive-group line when the plugin belongs to a mutual
     * exclusion group.
     *
     * <p>Collects the readable names of every other registered plugin sharing
     * the same {@code exclusiveGroup} (name via {@link TooltipUtils#resolveText},
     * falling back to the plugin id path) and shows them joined by "、" so
     * conflicts are visible before installation. When the group
     * contains no other registered plugin, no line is emitted at all. Plugins
     * without an exclusive group produce no line.</p>
     *
     * @param lines          the tooltip line accumulator
     * @param pluginId       this plugin's own definition id (excluded from the
     *                       peer list)
     * @param def            the plugin definition
     * @param registryAccess the runtime registry view
     */
    private static void buildExclusiveGroupLine(
            List<Component> lines, ResourceLocation pluginId, PluginDefinition def,
            RegistryAccess registryAccess) {
        Optional<String> groupOpt = def.exclusiveGroup();
        if (groupOpt.isEmpty()) {
            return;
        }
        String group = groupOpt.get();
        List<String> names = new ArrayList<>();
        // Reverse index (exclusiveGroup -> plugin ids) avoids a full O(N) scan
        // of the plugin registry on every frame.
        for (ResourceLocation otherId : INDEX.pluginIdsByExclusiveGroup(registryAccess, group)) {
            if (otherId.equals(pluginId)) {
                continue;
            }
            PluginRegistry.getPlugin(registryAccess, otherId).ifPresent(otherDef -> {
                if (otherDef.exclusiveGroup().map(group::equals).orElse(false)) {
                    String raw = otherDef.name().filter(s -> !s.isEmpty()).orElse(otherId.getPath());
                    names.add(raw);
                }
            });
        }
        if (names.isEmpty()) {
            // No other registered plugin shares the group: omit the line
            // entirely instead of exposing the raw group id.
            return;
        }
        // Join the peer names with the list separator, resolving lang: prefixes per name.
        MutableComponent arg = Component.empty();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                arg.append(Component.translatable("modularshoot.tooltip.list_separator"));
            }
            arg.append(TooltipUtils.resolveText(names.get(i)));
        }
        lines.add(Component.translatable("modularshoot.tooltip.exclusive_group", arg)
                .withStyle(ChatFormatting.GRAY));
    }

    /**
     * Adds the grey brief summary line when the plugin definition carries a
     * non-empty brief.
     *
     * @param lines the tooltip line accumulator
     * @param def   the plugin definition
     */
    private static void addBriefLine(List<Component> lines, PluginDefinition def) {
        def.brief().filter(s -> !s.isEmpty()).ifPresent(brief ->
                lines.add(TooltipUtils.resolveText(brief).withStyle(ChatFormatting.GRAY)));
    }

    /**
     * Adds the Shift-expanded tag list or the collapsed Shift-hint line.
     *
     * @param lines              the tooltip line accumulator
     * @param def                the plugin definition
     * @param view               the modifier-key snapshot deciding the layer
     * @param hintAlreadyShown   {@code true} when the description paragraph
     *                           already emitted a Shift hint, so the same
     *                           instruction is not repeated twice
     */
    private static void addTagSection(
            List<Component> lines, PluginDefinition def, TooltipView view, boolean hintAlreadyShown) {
        if (view.shift()) {
            lines.add(Component.translatable("modularshoot.tooltip.tags_header").withStyle(ChatFormatting.GRAY));
            for (ResourceLocation tag : def.tags()) {
                lines.add(Component.literal("  " + tag).withStyle(ChatFormatting.GRAY));
            }
            if (!hintAlreadyShown) {
                lines.add(Component.translatable("modularshoot.tooltip.hint_shift_collapse_details")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
        } else if (!hintAlreadyShown) {
            lines.add(Component.translatable("modularshoot.tooltip.hint_shift_expand_details")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    // ------------------------------------------------------------------
    // Internal data carrier
    // ------------------------------------------------------------------

    /**
     * Immutable carrier for a category id and its definition during the
     * "可安装至" reverse-lookup.
     *
     * @param id         the category id (registry key)
     * @param definition the category definition
     */
    private record MatchedType(
            ResourceLocation id,
            PluginTypeDefinition definition
    ) {
    }
}
