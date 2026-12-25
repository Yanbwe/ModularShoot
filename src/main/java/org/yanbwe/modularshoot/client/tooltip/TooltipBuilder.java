package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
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
import org.yanbwe.modularshoot.api.TooltipAnchor;
import org.yanbwe.modularshoot.api.TooltipSectionContext;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.component.GunModifierFreshness;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.degradation.GunDegradationHandler;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeRegistry;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;

/**
 * Entry point for injecting ModularShoot tooltip sections into gun item
 * tooltips via NeoForge's {@link ItemTooltipEvent}.
 *
 * <p>Registered on the NeoForge game event bus with
 * {@code value = Dist.CLIENT} so the class is only loaded on the physical
 * client. This prevents {@code ClassNotFoundException} for client-only
 * classes on a dedicated server.</p>
 *
 * <p><b>Scope:</b> this builder injects the built-in gun-tooltip sections and
 * the public extension sections in a fixed anchor order:</p>
 * <ol>
 *   <li>{@link TooltipAnchor#HEADER} — extension sections only (the vanilla
 *       item name is owned by the client).</li>
 *   <li>{@link TooltipAnchor#SUMMARY} — extension sections only.</li>
 *   <li>{@link TooltipAnchor#ATTRIBUTES} — attribute bar via
 *       {@link AttributeTooltipBuilder}, trait bar via
 *       {@link TraitTooltipBuilder}, state bar via
 *       {@link StateTooltipBuilder}, then extension sections.</li>
 *   <li>{@link TooltipAnchor#PLUGINS} — plugin bar via
 *       {@link PluginBarTooltipBuilder}, then extension sections.</li>
 *   <li>{@link TooltipAnchor#FOOTER} — modifier-key hint lines, then
 *       extension sections.</li>
 * </ol>
 * <p>Extension sections come from {@link TooltipSectionRegistry} and receive a
 * {@link TooltipSectionContext} whose {@code advanced} flag mirrors Shift.
 * Each extension callback is isolated through the extension invoker, so a
 * failing section never removes built-in lines. Plugin-item tooltips (items
 * of type {@code modularshoot:plugin}) are handled by a separate subscriber,
 * {@link PluginTooltipBuilder}.</p>
 *
 * <h2>Display layers</h2>
 * <ul>
 *   <li><b>Default</b> — core numbers only: non-default (or {@code force_show})
 *       attributes, the compact plugin status (each installed plugin's name
 *       and brief), and the state bar. Traits, slot breakdowns, plugin
 *       descriptions and all other attributes are collapsed.</li>
 *   <li><b>Shift</b> — everything: all attributes, the trait list, the
 *       expanded plugin bar (slot counts, briefs, descriptions) and
 *       {@code advanced = true} for extension sections.</li>
 *   <li><b>Ctrl</b> — all attributes (in addition to whatever Shift shows).</li>
 *   <li><b>Alt</b> — trait list with descriptions.</li>
 * </ul>
 * <p>Modifier-key hint lines are appended at the bottom. Each hint appears
 * only when the key is not held and the content it would reveal is currently
 * hidden.</p>
 *
 * <p><b>Main-menu safety:</b> {@link ItemTooltipEvent} can fire with a
 * {@code null} player during search-tree population (e.g. on startup). The
 * handler skips injection in that case, since the state registry is empty
 * on the main menu and per-player states require a live player context.</p>
 *
 * @see AttributeTooltipBuilder
 * @see TraitTooltipBuilder
 * @see StateTooltipBuilder
 * @see PluginBarTooltipBuilder
 * @see PluginTooltipBuilder
 */
@EventBusSubscriber(modid = ModularShoot.MODID, value = Dist.CLIENT)
public final class TooltipBuilder {
    private TooltipBuilder() {
    }

    /**
     * Bounded short-term cache for the aggregated gun-tooltip sections.
     * Keyed by stack identity / registry version /
     * modifier keys / aggregate data version. The aggregate data version folds
     * gun/store data, per-player state, the viewing-context booleans, viewer
     * identity and language (see {@link TooltipVersion}), the extension
     * registry change counter and, for a viewing player, the resolved final
     * value of every logical attribute. Hovering the same item state therefore
     * reuses the previous build instead of rebuilding every frame, while any
     * change to what the tooltip would show produces a new key.
     */
    private static final TooltipCache CACHE = new TooltipCache();

    /**
     * Checks whether the aggregated tooltip cache must be bypassed for a gun
     * based on its attribute mount.
     *
     * <p>Player-side guns read attribute values from an external attribute
     * holder resolved through providers, so the same stack can show different
     * values as the holder changes without any stack/registry/version key
     * change. Those guns therefore bypass the aggregate cache. Item-side guns
     * use it; when a viewing player is present, the holder values they display
     * are folded into the key by {@link #aggregateDataVersion}, and without a
     * player their values come from the stack's own modifier component, which
     * is part of the cache key.</p>
     *
     * @param stack          the gun item stack
     * @param registryAccess the runtime registry view
     * @return {@code true} when the gun declares
     *         {@link AttributeMount#PLAYER}
     */
    static boolean shouldBypassCache(ItemStack stack, RegistryAccess registryAccess) {
        return ModularShootAPI.getAttributeMount(stack, registryAccess)
                .map(mount -> mount == AttributeMount.PLAYER)
                .orElse(false);
    }

    /**
     * Computes the data version folded into the aggregate tooltip cache key.
     *
     * <p>On top of {@link TooltipVersion#mutableDataVersion} it folds two
     * inputs that change the rendered tooltip while the stack identity, the
     * registry version and the modifier keys stay the same:</p>
     * <ul>
     *   <li>the {@link TooltipSectionRegistry#changeVersion()} counter, so
     *       registering, replacing or unregistering an extension section
     *       invalidates a warmed aggregate;</li>
     *   <li>for a viewing player, the holder's resolved final value of every
     *       logical attribute ({@link AttributeResolver#readFinalValue}), which
     *       is exactly what {@link AttributeTooltipBuilder} displays for any
     *       attribute mount. Adding, changing or removing a modifier therefore
     *       produces a new key instead of a stale cache hit.</li>
     * </ul>
     *
     * @param stack          the tooltip'd gun stack
     * @param player         the viewing player, or {@code null}
     * @param registryAccess the runtime registry view
     * @return the aggregate data version
     */
    static int aggregateDataVersion(ItemStack stack, @Nullable Player player, RegistryAccess registryAccess) {
        int version = TooltipVersion.mutableDataVersion(stack, player);
        version = version * 31 + Long.hashCode(TooltipSectionRegistry.changeVersion());
        if (player != null) {
            version = version * 31 + resolvedAttributeFingerprint(player, registryAccess);
        }
        return version;
    }

    /**
     * Hashes the holder's final value of every registered logical attribute.
     *
     * <p>The iteration mirrors
     * {@link AttributeTooltipBuilder} (every entry of the attribute metadata
     * registry read through {@link AttributeResolver#readFinalValue}); degraded
     * bindings are included too, which only makes the fingerprint more
     * sensitive. The sum is order-independent so a registry iteration order
     * change cannot invalidate the cache by itself.</p>
     *
     * @param player         the attribute holder
     * @param registryAccess the runtime registry view
     * @return a fingerprint that changes when any displayed final value changes
     */
    private static int resolvedAttributeFingerprint(Player player, RegistryAccess registryAccess) {
        Registry<AttributeMeta> registry = registryAccess
                .registry(ModularShootRegistries.ATTRIBUTE_META_KEY)
                .orElse(null);
        if (registry == null) {
            return 0;
        }
        int fingerprint = 0;
        for (Map.Entry<ResourceKey<AttributeMeta>, AttributeMeta> entry : registry.entrySet()) {
            ResourceLocation logicalId = entry.getKey().location();
            double value = AttributeResolver.readFinalValue(player, logicalId, registryAccess);
            fingerprint += logicalId.hashCode() * 31 + Long.hashCode(Double.doubleToLongBits(value));
        }
        return fingerprint;
    }

    /**
     * Injects ModularShoot tooltip sections into a gun item's tooltip lines.
     *
     * <p>Guard clauses short-circuit in order of increasing cost:
     * <ol>
     *   <li>Item type check — is the stack a gun? (binding-aware: uses the
     *       viewing player's {@code RegistryAccess} when a player is
     *       available; on the main menu, where the player is {@code null},
     *       falls back to the legacy overload)</li>
     *   <li>Player check — is a viewing player available (non-null)?</li>
     *   <li>Degradation check — is the gun definition missing? If so, the
     *       tooltip is replaced with only the degraded name and gunId.</li>
     * </ol>
     *
     * <p>After the guards, a binding-channel gun that has not been attached
     * yet (no {@code gun_data} component) gets a grey identity line
     * {@code 枪械: <path>} inserted right below the item name, and the tooltip ends there — the four bars are skipped
     * because the stack carries no {@code gun_data}/{@code ATTRIBUTE_MODIFIERS}
     * yet. Native guns and guns that already carry the component skip this
     * line so the display stays non-redundant.</p>
     *
     * <p>After the guards, the built-in sections are injected for the current
     * {@link TooltipView} layer, interleaved with the extension sections at
     * their anchors (see the class documentation for the anchor order).
     * The three modifier keys (Shift, Ctrl, Alt) can be held simultaneously;
     * their expansion effects stack, and a held key's hint is suppressed.</p>
     *
     * @param event the item tooltip event
     */
    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();

        @Nullable Player player = event.getEntity();
        // 绑定感知 isGun 判定：有玩家上下文时携带其 registryAccess（绑定 + Java API）；
        // 主菜单预览（player 为 null，如搜索树填充）时退化到旧签名（组件 + Java API 绑定）。
        boolean isGun = player != null
                ? ModularShootAPI.isGun(stack, player.registryAccess())
                : ModularShootAPI.isGun(stack);
        if (!isGun) {
            return;
        }

        if (player == null) {
            return; // 主菜单预览场景：无玩家上下文，不注入 tooltip 段
        }

        RegistryAccess registryAccess = player.registryAccess();

        // Degradation check: when the gun definition is missing, show only
        // the degraded name and gunId, skipping all attribute/trait/state/
        // plugin bars.
        if (GunDegradationHandler.isGunDefinitionMissing(stack, registryAccess)) {
            appendDegradedTooltip(event.getToolTip(), stack);
            return;
        }

        // 身份标识行 + 定义预览：绑定通道识别的
        // 枪械在尚未附加 GUN_DATA 组件时，在物品名之下插入灰色 "枪械: <path>"
        // 标识行，并展示枪械定义中注册的基础属性与插槽（"说明书"）——栈上尚无
        // GUN_DATA/ATTRIBUTE_MODIFIERS，运行时数值读出来全是 0，故不注入
        // 属性/特性/状态/插件四栏。进入背包 1 tick 内由服务端附加组件并写入
        // 基础修饰符(BoundGunAttachHandler)，此后显示完整内容。
        // 已附加组件的原生枪械/已转化枪械不显示该行，避免冗余。
        if (!stack.has(ModularShootDataComponents.GUN_DATA.get())) {
            ModularShootAPI.resolveGunId(stack, registryAccess).ifPresent(gunId -> {
                event.getToolTip().add(1,
                        Component.translatable("modularshoot.tooltip.bound_gun")
                                .withStyle(ChatFormatting.GRAY)
                                .append(Component.literal(gunId.getPath())));
                GunRegistry.getGun(registryAccess, gunId).ifPresent(def -> {
                    List<Component> preview = buildDefinitionPreview(def, registryAccess);
                    if (!preview.isEmpty()) {
                        // 定义预览紧跟标识行插入（索引 2 起）——MC 原版属性行在
                        // 事件触发时已位于列表末尾之后追加的内容之后，用 addAll
                        // 会落到原版属性下方，必须定点插入。
                        event.getToolTip().addAll(2, preview);
                    }
                });
            });
            return;
        }

        // Refresh stale attribute modifiers on this client copy
        // before any section reads them. A fresh stack is not written at all,
        // so the tooltip cache key stays stable; the display refresh leaves
        // modifierVersion untouched so shoot packets keep matching the server.
        GunModifierFreshness.ensureGunModifiersFreshForDisplay(stack, registryAccess);

        // 1..4 + modifier hints: cached as one aggregate.
        // Keyed by stack identity / registry version / modifier keys / aggregate
        // data version so the same item state under the same modifiers reuses
        // the previous build instead of rebuilding the sections every frame.
        // The aggregate data version folds the mutable-data version (see
        // TooltipVersion: store + per-player state + viewing-context booleans +
        // viewer UUID + language), the extension section registry change counter
        // and, for a viewing player, every logical attribute's resolved final
        // value — so state changes, section (un)registration and attribute
        // modifier changes all invalidate the aggregate.
        TooltipView view = TooltipView.current();
        event.getToolTip().addAll(buildAggregatedTooltip(stack, player, registryAccess, view));
    }

    /**
     * Builds the aggregated tooltip for an explicit layer through the
     * production cache decision: player-side guns bypass {@link #CACHE}, every
     * other gun is served from it under a key built from
     * {@link #aggregateDataVersion}.
     *
     * @param stack          the gun item stack
     * @param player         the viewing player
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     * @return the aggregated sections, extension lines and hints in display order
     */
    static List<Component> buildAggregatedTooltip(
            ItemStack stack, Player player, RegistryAccess registryAccess, TooltipView view) {
        Objects.requireNonNull(view, "view");
        if (shouldBypassCache(stack, registryAccess)) {
            return buildTooltipSections(stack, player, registryAccess, view);
        }
        TooltipCacheKey key = TooltipCacheKey.of(stack, registryAccess,
                view.ctrl(), view.alt(), view.shift(),
                aggregateDataVersion(stack, player, registryAccess));
        return CACHE.getOrCompute(key, () -> buildTooltipSections(stack, player, registryAccess, view));
    }

    /**
     * Builds the aggregated gun-tooltip lines for an explicit layer: the
     * built-in sections and the extension sections at every anchor, in display
     * order. This is the cached compute function for {@link #CACHE}.
     *
     * @param stack          the gun item stack
     * @param player         the viewing player
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     * @return the aggregated sections, extension lines and hints in display order
     */
    static List<Component> buildTooltipSections(
            ItemStack stack, Player player, RegistryAccess registryAccess, TooltipView view) {
        Objects.requireNonNull(view, "view");
        TooltipSectionContext context =
                new TooltipSectionContext(stack, player, registryAccess, view.shift());
        List<Component> sections = new ArrayList<>();

        // HEADER and SUMMARY carry extension sections only; the vanilla item
        // name is owned by the client and stays above everything.
        sections.addAll(TooltipSectionRegistry.render(TooltipAnchor.HEADER, context));
        sections.addAll(TooltipSectionRegistry.render(TooltipAnchor.SUMMARY, context));

        // ATTRIBUTES: attribute bar, trait bar, state bar.
        sections.addAll(AttributeTooltipBuilder.buildAttributeBar(stack, player, registryAccess, view));
        sections.addAll(TraitTooltipBuilder.buildTraitBar(stack, player, registryAccess, view));
        // The "状态:" header is added by StateTooltipBuilder itself; the state
        // bar keeps its own modifier handling and self-caches separately.
        sections.addAll(StateTooltipBuilder.buildStateBar(stack, player, registryAccess));
        sections.addAll(TooltipSectionRegistry.render(TooltipAnchor.ATTRIBUTES, context));

        // PLUGINS: compact install status by default, expanded slot layout
        // with briefs and descriptions when Shift is held.
        sections.addAll(PluginBarTooltipBuilder.buildPluginBar(stack, player, registryAccess, view));
        sections.addAll(TooltipSectionRegistry.render(TooltipAnchor.PLUGINS, context));

        // FOOTER: modifier-key hint lines, then extension sections.
        addModifierHints(sections, stack, player, registryAccess, view);
        sections.addAll(TooltipSectionRegistry.render(TooltipAnchor.FOOTER, context));
        return sections;
    }

    /**
     * Appends modifier-key hint lines to the tooltip.
     *
     * <p>Each hint appears only when the key is not held and the content it
     * would reveal is currently hidden:
     * <ul>
     *   <li>{@code <按 [Ctrl] 展开属性>} — when the default layer hides at
     *       least one attribute of this gun and neither Ctrl nor Shift is
     *       held.</li>
     *   <li>{@code <按 [Alt] 展开特性>} — when the gun has at least one
     *       visible trait and neither Alt nor Shift is held.</li>
     *   <li>{@code <按 [Shift] 展开详情>} — when Shift would reveal anything:
     *       hidden attributes, visible traits, or an expandable plugin bar
     *       (the gun has an effective slot configuration).</li>
     * </ul>
     *
     * @param toolTip        the tooltip line list to append to
     * @param stack          the gun item stack
     * @param player         the viewing player
     * @param registryAccess the runtime registry view
     * @param view           the modifier-key snapshot deciding the layer
     */
    private static void addModifierHints(
            List<Component> toolTip, ItemStack stack, @Nullable Player player,
            RegistryAccess registryAccess, TooltipView view) {
        boolean hiddenAttributes = AttributeTooltipBuilder.hasHiddenAttributes(stack, player, registryAccess);
        boolean visibleTraits = TraitTooltipBuilder.hasVisibleTraits(stack, registryAccess);

        if (!view.showsAllAttributes() && hiddenAttributes) {
            toolTip.add(Component.translatable("modularshoot.tooltip.hint_ctrl_attributes")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        if (!view.showsTraits() && visibleTraits) {
            toolTip.add(Component.translatable("modularshoot.tooltip.hint_alt_traits")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        if (!view.shift()
                && (hiddenAttributes || visibleTraits
                        || PluginBarTooltipBuilder.hasExpandablePluginBar(stack, registryAccess))) {
            toolTip.add(Component.translatable("modularshoot.tooltip.hint_shift_expand_details")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /**
     * Replaces the entire tooltip with the minimal degraded lines: the grey
     * "未知枪械" name and the full gunId in dark grey.
     *
     * <p>The vanilla item-name line and any other previously-added lines are
     * cleared so that the tooltip shows <em>only</em> the degraded name and
     * gunId. No state, attribute, trait, or plugin bars are
     * added.</p>
     *
     * @param toolTip the tooltip line list to replace
     * @param stack   the degraded gun stack
     */
    private static void appendDegradedTooltip(List<Component> toolTip, ItemStack stack) {
        toolTip.clear();
        toolTip.add(GunDegradationHandler.getDegradedName(stack));
        ModularShootAPI.getGunId(stack).ifPresent(gunId ->
                toolTip.add(Component.literal("gunId: " + gunId)
                        .withStyle(ChatFormatting.DARK_GRAY)));
    }

    /**
     * Builds the "definition preview" lines for a binding-channel gun that
     * has not been converted yet (no {@code gun_data} component): the base
     * stats and plugin slots registered on the gun definition, rendered in
     * the same two-space-indent style as the attribute bar. This is a static preview of the declared values — the
     * runtime bars are skipped because the stack carries no
     * {@code ATTRIBUTE_MODIFIERS} yet. The caller inserts the returned list
     * right below the identity line.
     *
     * @param def            the resolved gun definition
     * @param registryAccess the runtime registry view (plugin-type lookup)
     * @return the preview lines; empty when the definition declares neither
     *         stats nor slots
     */
    static List<Component> buildDefinitionPreview(
            GunDefinition def, RegistryAccess registryAccess) {
        List<Component> lines = new ArrayList<>();
        def.stats().forEach((attrId, value) -> {
            // 预览的键是逻辑属性 id；显示名取该属性绑定的原版属性（与属性栏同一名称来源），
            // 元数据缺失时才退回 id 路径。
            Component nameComp = registryAccess.registry(ModularShootRegistries.ATTRIBUTE_META_KEY)
                    .map(registry -> registry.get(attrId))
                    .map(meta -> (Component) AttributeTooltipBuilder.resolveAttributeName(meta.binds()))
                    .orElseGet(() -> AttributeTooltipBuilder.resolveAttributeName(attrId));
            lines.add(Component.empty()
                    .append(Component.literal("  "))
                    .append(nameComp)
                    .append(Component.literal(": "))
                    .append(Component.literal(TooltipUtils.formatValue(value))
                            .withStyle(ChatFormatting.GRAY)));
        });
        def.slots().forEach((typeId, count) -> {
            String typeName = PluginTypeRegistry.getPluginType(registryAccess, typeId)
                    .flatMap(PluginTypeDefinition::name)
                    .filter(name -> !name.isEmpty())
                    .orElse(typeId.getPath());
            lines.add(Component.empty()
                    .append(Component.literal("  "))
                    .append(TooltipUtils.resolveText(typeName))
                    .append(Component.literal(" ×" + count).withStyle(ChatFormatting.GRAY)));
        });
        return lines;
    }
}
