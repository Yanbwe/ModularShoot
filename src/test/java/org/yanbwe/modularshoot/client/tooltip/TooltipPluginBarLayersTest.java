package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.hasTranslation;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.plain;

/**
 * Layer behaviour of the gun plugin bar and of the plugin item tooltip's
 * shared description block.
 */
class TooltipPluginBarLayersTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    private static final ResourceLocation TYPE_ID = ResourceLocation.parse("modularshoot:barrel");
    private static final ResourceLocation TAG = ResourceLocation.parse("modularshoot_test:barrel_tag");
    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:tooltip_barrel_gun");
    private static final ResourceLocation PLUGIN_ID = ResourceLocation.parse("modularshoot:tooltip_scope");
    private static final ResourceLocation ORPHAN_PLUGIN_ID = ResourceLocation.parse("modularshoot:tooltip_orphan");
    private static final ResourceLocation GONE_TYPE = ResourceLocation.parse("modularshoot:removed_type");
    private static final ResourceLocation GONE_PLUGIN_ID = ResourceLocation.parse("modularshoot:removed_plugin");
    private static final String BRIEF = "A short brief.";
    private static final String LONG_DESCRIPTION =
            "Increases the projectile velocity significantly while also tightening the overall spread pattern.";
    private static final String SHORT_DESCRIPTION = "Reduces spread by a quarter.";

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static PluginDefinition pluginDef(Optional<String> name, Optional<String> brief, Optional<String> description,
                                              Optional<String> color, Optional<String> exclusiveGroup,
                                              Map<ResourceLocation, Integer> addsSlots) {
        return new PluginDefinition(List.of(TAG), 10, ResourceLocation.parse("minecraft:stick"), TextureScaleMode.AUTO,
                List.of(), Map.of(), exclusiveGroup, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(),
                name, brief, description, color, addsSlots, Map.of(), Optional.empty());
    }

    private static PluginDefinition scopeDef(Optional<String> description) {
        return pluginDef(Optional.of("Scope"), Optional.of(BRIEF), description, Optional.of("#55FF55"), Optional.empty(), Map.of());
    }

    private static TestRegistryAccess accessWith(PluginDefinition scopeDef) {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, TYPE_ID,
                new PluginTypeDefinition(List.of(TAG), 5, Optional.of("Barrel"), Optional.of("#FFAA00")));
        access.register(ModularShootRegistries.PLUGINS_KEY, PLUGIN_ID, scopeDef);
        return access;
    }

    private static ItemStack gun(TestRegistryAccess access, Map<ResourceLocation, Integer> slots) {
        return TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(), slots)).register(access).stack();
    }

    private static PluginInstance instance(ResourceLocation pluginId, ResourceLocation typeId, boolean locked) {
        return new PluginInstance(pluginId, UUID.randomUUID(), typeId, locked);
    }

    private static ItemStack install(ItemStack stack, PluginInstance... instances) {
        GunData data = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(data);
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                new GunData(data.gunId(), data.gunInstanceUuid(), List.of(instances), data.modifierVersion(), new CompoundTag()));
        return stack;
    }

    private static List<Component> bar(ItemStack stack, TestRegistryAccess access, TooltipView view) {
        return PluginBarTooltipBuilder.buildPluginBar(stack, null, access, view);
    }

    private static String joined(List<Component> lines) {
        StringBuilder sb = new StringBuilder();
        for (Component line : lines) {
            sb.append(plain(line)).append('\n');
        }
        return sb.toString();
    }

    private static int countTranslation(List<Component> lines, String key) {
        return (int) lines.stream().filter(line -> hasTranslation(line, key)).count();
    }

    private static TranslatableContents translatable(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents tc && key.equals(tc.getKey())) {
            return tc;
        }
        for (Component sibling : component.getSiblings()) {
            TranslatableContents found = translatable(sibling, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Default layer: compact install status
    // ------------------------------------------------------------------

    @Test
    void compactStatusShowsNoneWhenNothingInstalled() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack stack = gun(access, Map.of(TYPE_ID, 2));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT);

        assertEquals(2, lines.size());
        assertEquals("modularshoot.tooltip.plugin_header", AttributeTooltipPlayerSideTest.rootKey(lines.get(0)));
        assertEquals("  <modularshoot.tooltip.plugins_none>", plain(lines.get(1)));
        assertTrue(PluginBarTooltipBuilder.hasExpandablePluginBar(stack, access));
    }

    @Test
    void compactStatusKeepsPluginBriefButHidesDescriptionSlotsAndDetails() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 2)), instance(PLUGIN_ID, TYPE_ID, false));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT);

        assertEquals(3, lines.size(), "default layer is header + name line + brief line");
        assertEquals("  Scope", plain(lines.get(1)));
        assertEquals(BRIEF, plain(lines.get(2)), "the brief stays visible in the default layer");
        assertEquals(ChatFormatting.GRAY.getColor(), lines.get(2).getStyle().getColor().getValue());
        List<Component> expanded = bar(stack, access, TooltipView.DEFAULT.withShift(true));
        assertEquals(expanded.get(3), lines.get(2),
                "the default brief line is the exact component the expanded layer emits");
        String all = joined(lines);
        assertFalse(all.contains("Barrel"), "category headers are hidden until Shift");
        assertFalse(all.contains("Increases"), "description is hidden until Shift");
        assertFalse(all.contains("slot_count"), "slot counts are hidden until Shift");
        assertFalse(all.contains("hint_shift"), "the bar itself never renders hints; TooltipBuilder owns them");
    }

    @Test
    void compactStatusMarksLockedPluginsAndListsEachPluginsBrief() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(SHORT_DESCRIPTION)));
        access.register(ModularShootRegistries.PLUGINS_KEY, ORPHAN_PLUGIN_ID,
                pluginDef(Optional.of("Orphan"), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Map.of()));
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 3)),
                instance(PLUGIN_ID, TYPE_ID, true), instance(ORPHAN_PLUGIN_ID, TYPE_ID, false));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT);

        assertEquals(List.of(
                "<modularshoot.tooltip.plugin_header>",
                "  <modularshoot.tooltip.locked_anchor>Scope",
                BRIEF,
                "  Orphan"
        ), lines.stream().map(AttributeTooltipPlayerSideTest::plain).toList(),
                "each plugin gets its own name line; a plugin without a brief contributes no brief line");
    }

    // ------------------------------------------------------------------
    // Shift layer: expanded categories, briefs and descriptions
    // ------------------------------------------------------------------

    @Test
    void shiftLayerExpandsCategoryHeaderCountsNameBriefAndDescription() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 2)), instance(PLUGIN_ID, TYPE_ID, false));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT.withShift(true));

        // header, category header, plugin name, brief, then the shared description block
        assertEquals(4 + PluginDescriptionRenderer.render(scopeDef(Optional.of(LONG_DESCRIPTION)), true).size(), lines.size());
        assertEquals("modularshoot.tooltip.plugin_header", AttributeTooltipPlayerSideTest.rootKey(lines.get(0)));
        assertEquals("[Barrel]<modularshoot.tooltip.slot_count>", plain(lines.get(1)));
        TranslatableContents slotCount = translatable(lines.get(1), "modularshoot.tooltip.slot_count");
        assertNotNull(slotCount);
        assertEquals(1, slotCount.getArgs()[0]);
        assertEquals(2, slotCount.getArgs()[1]);
        assertEquals(ChatFormatting.GOLD.getColor(), lines.get(1).getStyle().getColor().getValue(), "category colour is applied");
        assertEquals("  Scope", plain(lines.get(2)));
        assertEquals(ChatFormatting.GREEN.getColor(), lines.get(2).getSiblings().get(1).getStyle().getColor().getValue(),
                "plugin colour is applied to the name");
        assertEquals(BRIEF, plain(lines.get(3)));
        assertEquals(ChatFormatting.GRAY.getColor(), lines.get(3).getStyle().getColor().getValue());
        List<Component> desc = lines.subList(4, lines.size());
        assertEquals(PluginDescriptionRenderer.render(scopeDef(Optional.of(LONG_DESCRIPTION)), true), desc,
                "bar description lines are the renderer's expanded output, component for component");
        assertEquals(LONG_DESCRIPTION, plain(desc.get(0)));
        assertTrue(hasTranslation(desc.get(desc.size() - 1), "modularshoot.tooltip.hint_shift_collapse_details"));
        assertEquals(0, countTranslation(lines, "modularshoot.tooltip.hint_shift_details"),
                "expanded bar never shows the collapsed-description hint");
    }

    @Test
    void expandedDescriptionLinesMatchPluginItemTooltipParagraph() {
        PluginDefinition definition = scopeDef(Optional.of(LONG_DESCRIPTION));
        TestRegistryAccess access = accessWith(definition);
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 2)), instance(PLUGIN_ID, TYPE_ID, false));

        List<Component> barLines = bar(stack, access, TooltipView.DEFAULT.withShift(true));
        List<Component> itemCollapsed = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT);
        List<Component> itemExpanded = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT.withShift(true));

        List<Component> rendererExpanded = PluginDescriptionRenderer.render(definition, true);
        List<Component> rendererCollapsed = PluginDescriptionRenderer.render(definition, false);
        assertEquals(2, rendererCollapsed.size());
        assertEquals(2, rendererExpanded.size());

        int barBrief = 3;
        int itemBrief = indexOfPlain(itemCollapsed, BRIEF);
        assertTrue(itemBrief > 0, "item tooltip shows the brief before the description");
        assertEquals(itemCollapsed.get(itemBrief), barLines.get(barBrief), "brief component is shared verbatim");
        assertEquals(rendererExpanded, barLines.subList(barBrief + 1, barLines.size()));
        assertEquals(rendererExpanded, itemExpanded.subList(itemBrief + 1, itemBrief + 1 + rendererExpanded.size()),
                "expanded plugin item tooltip and installed gun bar show identical description components");
        assertEquals(rendererCollapsed, itemCollapsed.subList(itemBrief + 1, itemBrief + 1 + rendererCollapsed.size()),
                "collapsed plugin item tooltip uses the renderer's summary + hint");
        // long description: the renderer already emitted a hint, so the tag section must not add a second one
        assertEquals(1, countTranslation(itemCollapsed, "modularshoot.tooltip.hint_shift_details"));
        assertEquals(0, countTranslation(itemCollapsed, "modularshoot.tooltip.hint_shift_expand_details"));
        assertEquals(1, countTranslation(itemExpanded, "modularshoot.tooltip.hint_shift_collapse_details"));
        assertEquals("  " + TAG, plain(itemExpanded.get(itemExpanded.size() - 1)),
                "Shift also lists the plugin's tags: " + joined(itemExpanded));
        assertEquals(1, countTranslation(itemExpanded, "modularshoot.tooltip.tags_header"));
    }

    @Test
    void shortDescriptionItemTooltipShowsOneShiftHintAndNoDescriptionSummary() {
        PluginDefinition definition = scopeDef(Optional.of(SHORT_DESCRIPTION));
        TestRegistryAccess access = accessWith(definition);

        List<Component> collapsed = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT);
        List<Component> expanded = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT.withShift(true));

        int briefIndex = indexOfPlain(collapsed, BRIEF);
        assertEquals(SHORT_DESCRIPTION, plain(collapsed.get(briefIndex + 1)));
        assertEquals(1, countTranslation(collapsed, "modularshoot.tooltip.hint_shift_expand_details"));
        assertEquals(0, countTranslation(collapsed, "modularshoot.tooltip.hint_shift_details"));
        assertTrue(hasTranslation(collapsed.get(collapsed.size() - 1), "modularshoot.tooltip.hint_shift_expand_details"),
                "the single Shift hint is the last collapsed line");
        assertEquals(1, countTranslation(expanded, "modularshoot.tooltip.hint_shift_collapse_details"));
        assertEquals(0, countTranslation(expanded, "modularshoot.tooltip.hint_shift_expand_details"));
    }

    @Test
    void exclusiveGroupLineIsOmittedWhenNoOtherRegisteredPeerExists() {
        PluginDefinition definition = pluginDef(Optional.of("Solo"), Optional.of(BRIEF), Optional.empty(), Optional.empty(),
                Optional.of("internal_group_secret"), Map.of());
        TestRegistryAccess access = accessWith(definition);

        List<Component> lines = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT);

        assertEquals(0, countTranslation(lines, "modularshoot.tooltip.exclusive_group"));
        assertFalse(joined(lines).contains("internal_group_secret"), "raw exclusive group id must never leak");
    }

    @Test
    void exclusiveGroupLineListsOnlyOtherRegisteredPeers() {
        PluginDefinition definition = pluginDef(Optional.of("Solo"), Optional.of(BRIEF), Optional.empty(), Optional.empty(),
                Optional.of("internal_group_secret"), Map.of());
        TestRegistryAccess access = accessWith(definition);
        ResourceLocation peerId = ResourceLocation.parse("modularshoot:tooltip_peer");
        access.register(ModularShootRegistries.PLUGINS_KEY, peerId,
                pluginDef(Optional.of("Peer Plugin"), Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.of("internal_group_secret"), Map.of()));

        List<Component> lines = PluginTooltipBuilder.buildPluginLines(access, PLUGIN_ID, TooltipView.DEFAULT);

        assertEquals(1, countTranslation(lines, "modularshoot.tooltip.exclusive_group"));
        Component groupLine = lines.stream().filter(l -> hasTranslation(l, "modularshoot.tooltip.exclusive_group")).findFirst().orElseThrow();
        TranslatableContents tc = translatable(groupLine, "modularshoot.tooltip.exclusive_group");
        assertNotNull(tc);
        Component arg = (Component) tc.getArgs()[0];
        assertEquals("Peer Plugin", plain(arg), "only the other plugin's readable name is listed");
        assertFalse(joined(lines).contains("internal_group_secret"));
    }

    // ------------------------------------------------------------------
    // Degradation and ordering
    // ------------------------------------------------------------------

    @Test
    void unknownCategoryGroupIsTrailingInExpandedLayer() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(SHORT_DESCRIPTION)));
        access.register(ModularShootRegistries.PLUGINS_KEY, ORPHAN_PLUGIN_ID,
                pluginDef(Optional.of("Orphan"), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Map.of()));
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 2)),
                instance(ORPHAN_PLUGIN_ID, GONE_TYPE, false), instance(PLUGIN_ID, TYPE_ID, false));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT.withShift(true));

        assertEquals("modularshoot.tooltip.plugin_header", AttributeTooltipPlayerSideTest.rootKey(lines.get(0)));
        assertEquals("[Barrel]<modularshoot.tooltip.slot_count>", plain(lines.get(1)));
        assertEquals("  Scope", plain(lines.get(2)));
        // short description + brief, then the unknown-category section at the very end
        int unknownIndex = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (hasTranslation(lines.get(i), "modularshoot.tooltip.unknown_type")) {
                unknownIndex = i;
            }
        }
        assertTrue(unknownIndex > 2, "unknown-category header comes after the configured category: " + joined(lines));
        assertEquals(lines.size() - 1, unknownIndex + 1, "exactly one orphan name line follows the unknown header");
        assertEquals("  Orphan", plain(lines.get(unknownIndex + 1)));
        assertTrue(joined(lines).contains("Orphan"), "compact status keeps degraded-category plugin names visible");
        String compact = joined(bar(stack, access, TooltipView.DEFAULT));
        assertTrue(compact.contains("Orphan") && compact.contains("Scope"), compact);
    }

    @Test
    void degradedInstalledPluginShowsOnlyDegradedNameLineInExpandedLayer() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ResourceLocation ghost = ResourceLocation.parse("modularshoot:ghost_plugin");
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 2)), instance(ghost, TYPE_ID, false));

        List<Component> compact = bar(stack, access, TooltipView.DEFAULT);
        List<Component> expanded = bar(stack, access, TooltipView.DEFAULT.withShift(true));

        assertEquals(2, compact.size());
        assertEquals("  <modularshoot.tooltip.degraded_plugin>", plain(compact.get(1)));
        assertEquals(3, expanded.size(), "header + category header + degraded name only (no brief/description)");
        assertEquals("[Barrel]<modularshoot.tooltip.slot_count>", plain(expanded.get(1)));
        assertEquals("  <modularshoot.tooltip.degraded_plugin>", plain(expanded.get(2)));
        assertEquals(1, translatable(expanded.get(1), "modularshoot.tooltip.slot_count").getArgs()[0],
                "degraded instances still count as occupying their installed category");
    }

    @Test
    void slotAddingPluginIncreasesTheEffectiveSlotCountInTheHeader() {
        PluginDefinition adder = pluginDef(Optional.of("Extended Mag"), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Map.of(TYPE_ID, 1));
        TestRegistryAccess access = accessWith(adder);
        ItemStack stack = install(gun(access, Map.of(TYPE_ID, 1)), instance(PLUGIN_ID, TYPE_ID, false));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT.withShift(true));

        TranslatableContents slotCount = translatable(lines.get(1), "modularshoot.tooltip.slot_count");
        assertNotNull(slotCount, joined(lines));
        assertEquals(1, slotCount.getArgs()[0]);
        assertEquals(2, slotCount.getArgs()[1], "1 configured slot + 1 slot granted by the installed plugin");
    }

    @Test
    void categoryWithoutInstalledPluginsStillShowsItsHeaderInExpandedLayer() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack stack = gun(access, Map.of(TYPE_ID, 2));

        List<Component> lines = bar(stack, access, TooltipView.DEFAULT.withShift(true));

        assertEquals(2, lines.size());
        assertEquals("[Barrel]<modularshoot.tooltip.slot_count>", plain(lines.get(1)));
        TranslatableContents slotCount = translatable(lines.get(1), "modularshoot.tooltip.slot_count");
        assertEquals(0, slotCount.getArgs()[0]);
        assertEquals(2, slotCount.getArgs()[1]);
    }

    @Test
    void gunWithoutSlotsHasNoPluginBarAndNoShiftHint() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack stack = gun(access, Map.of());

        assertTrue(bar(stack, access, TooltipView.DEFAULT).isEmpty());
        assertTrue(bar(stack, access, TooltipView.DEFAULT.withShift(true)).isEmpty());
        assertFalse(PluginBarTooltipBuilder.hasExpandablePluginBar(stack, access));
    }

    @Test
    void missingGunDefinitionYieldsEmptyBar() {
        TestRegistryAccess access = accessWith(scopeDef(Optional.of(LONG_DESCRIPTION)));
        ItemStack plainStick = new ItemStack(net.minecraft.world.item.Items.STICK);

        assertTrue(bar(plainStick, access, TooltipView.DEFAULT).isEmpty());
        assertTrue(bar(plainStick, access, TooltipView.DEFAULT.withShift(true)).isEmpty());
        assertFalse(PluginBarTooltipBuilder.hasExpandablePluginBar(plainStick, access));
    }

    private static int indexOfPlain(List<Component> lines, String expected) {
        for (int i = 0; i < lines.size(); i++) {
            if (expected.equals(plain(lines.get(i)))) {
                return i;
            }
        }
        return -1;
    }
}
