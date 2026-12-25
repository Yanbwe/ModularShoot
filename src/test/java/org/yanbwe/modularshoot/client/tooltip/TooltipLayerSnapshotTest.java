package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.TooltipAnchor;
import org.yanbwe.modularshoot.api.TooltipSection;
import org.yanbwe.modularshoot.api.TooltipSectionContext;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.hasTranslation;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.plain;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.rootKey;

/**
 * End-to-end snapshot of the gun tooltip layers produced by
 * {@link TooltipBuilder#buildTooltipSections}: which built-in bars appear in
 * which modifier layer, in which order, and where extension sections land.
 */
class TooltipLayerSnapshotTest {

    static {
        // The aggregate builder consults StateTooltipBuilder, which needs the
        // NeoForge player-state attachment type bound. StateTooltipBuildTest owns
        // that headless bootstrap; loading it here makes this class independent
        // of test-class execution order.
        try {
            Class.forName("org.yanbwe.modularshoot.client.tooltip.StateTooltipBuildTest");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:snapshot_gun");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation RANGE = ResourceLocation.parse("modularshoot:range");
    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation MOVEMENT_SPEED = ResourceLocation.parse("minecraft:generic.movement_speed");
    private static final ResourceLocation TRAIT_ID = ResourceLocation.parse("modularshoot:steady_hands");
    private static final ResourceLocation TYPE_ID = ResourceLocation.parse("modularshoot:barrel");
    private static final ResourceLocation TAG = ResourceLocation.parse("modularshoot_test:barrel_tag");
    private static final ResourceLocation PLUGIN_ID = ResourceLocation.parse("modularshoot:snapshot_scope");
    private static final String BRIEF = "A short brief.";
    private static final String DESCRIPTION =
            "Increases the projectile velocity significantly while also tightening the overall spread pattern.";

    private record Fixture(TestRegistryAccess access, TestGun gun, ItemStack stack, Player player) {
    }

    private static net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> holder(ResourceLocation id) {
        return net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.getHolder(id).orElseThrow();
    }

    private static Fixture fixture() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE,
                new AttributeMeta(ATTACK_DAMAGE, 5.0, List.of(EntityType.PLAYER), "", Optional.empty(), 1, false, Optional.empty()));
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, RANGE,
                new AttributeMeta(MOVEMENT_SPEED, 0.1, List.of(EntityType.PLAYER), "", Optional.empty(), 0, false, Optional.empty()));
        access.register(ModularShootRegistries.TRAITS_KEY, TRAIT_ID,
                new Trait(true, "Keeps recoil low.", Optional.of("Steady"), Optional.empty(), Optional.of("Recoil -20%"), false, 0, List.of()));
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, TYPE_ID,
                new PluginTypeDefinition(List.of(TAG), 5, Optional.of("Barrel"), Optional.of("#FFAA00")));
        access.register(ModularShootRegistries.PLUGINS_KEY, PLUGIN_ID, new PluginDefinition(
                List.of(TAG), 10, ResourceLocation.parse("minecraft:stick"), TextureScaleMode.AUTO,
                List.of(), Map.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Map.of(),
                Optional.of("Scope"), Optional.of(BRIEF), Optional.of(DESCRIPTION), Optional.of("#55FF55"),
                Map.of(), Map.of(), Optional.empty()));
        GunDefinition def = new GunDefinition(Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"), Optional.empty(),
                ShootTextureMode.PER_SHOT, TextureScaleMode.AUTO,
                Map.of(HIT_DAMAGE, 7.0), Map.of(TRAIT_ID, true), Map.of(TYPE_ID, 2),
                Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty(), AttributeMount.PLAYER);
        TestGun gun = TestGun.create(GUN_ID, def).register(access);
        ItemStack stack = gun.stack();
        GunData data = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(data);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), new GunData(data.gunId(), data.gunInstanceUuid(),
                List.of(new PluginInstance(PLUGIN_ID, UUID.randomUUID(), TYPE_ID, false)), data.modifierVersion(), new CompoundTag()));
        Player player = TestPlayer.create(access);
        // Attack damage: player final value 7 (shown). Movement speed: exactly the
        // metadata default 0.1, so it stays hidden in the compact layer.
        player.getAttribute(holder(ATTACK_DAMAGE)).setBaseValue(7.0);
        player.getAttribute(holder(MOVEMENT_SPEED)).setBaseValue(0.1);
        return new Fixture(access, gun, stack, player);
    }

    private static List<String> render(Fixture f, TooltipView view) {
        return TooltipBuilder.buildTooltipSections(f.stack(), f.player(), f.access(), view).stream()
                .map(AttributeTooltipPlayerSideTest::plain).toList();
    }

    private static List<Component> sections(Fixture f, TooltipView view) {
        return TooltipBuilder.buildTooltipSections(f.stack(), f.player(), f.access(), view);
    }

    // ------------------------------------------------------------------
    // Built-in layer snapshots
    // ------------------------------------------------------------------

    @Test
    void defaultLayerShowsCoreAttributesCompactPluginsAndAllThreeHints() {
        Fixture f = fixture();
        List<Component> lines = sections(f, TooltipView.DEFAULT);

        assertEquals(List.of(
                "<modularshoot.tooltip.attribute_header>",
                "  <attribute.name.generic.attack_damage>: 7",
                "<modularshoot.tooltip.attribute_holder_note>",
                "<modularshoot.tooltip.plugin_header>",
                "  Scope",
                BRIEF,
                "<modularshoot.tooltip.hint_ctrl_attributes>",
                "<modularshoot.tooltip.hint_alt_traits>",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), lines.stream().map(AttributeTooltipPlayerSideTest::plain).toList());
        assertEquals(ChatFormatting.GRAY.getColor(), lines.get(5).getStyle().getColor().getValue(),
                "the default layer shows the brief line in grey");
        for (int i = 6; i < 9; i++) {
            assertEquals(ChatFormatting.DARK_GRAY.getColor(), lines.get(i).getStyle().getColor().getValue(), "hint " + i);
        }
        String all = String.join("\n", lines.stream().map(AttributeTooltipPlayerSideTest::plain).toList());
        assertFalse(all.contains("Steady"), "traits are hidden by default");
        assertFalse(all.contains("Barrel"), "category headers are hidden by default");
        assertTrue(all.contains(BRIEF), "briefs are shown by default");
        assertFalse(all.contains(DESCRIPTION), "full descriptions are hidden by default");
    }

    @Test
    void shiftLayerShowsAllAttributesTraitsListAndExpandedPluginsWithoutHints() {
        Fixture f = fixture();
        List<String> lines = render(f, TooltipView.DEFAULT.withShift(true));

        assertEquals(List.of(
                "<modularshoot.tooltip.attribute_header>",
                "  <attribute.name.generic.attack_damage>: 7",
                "  <attribute.name.generic.movement_speed>: 0.1",
                "<modularshoot.tooltip.attribute_holder_note>",
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady",
                "<modularshoot.tooltip.plugin_header>",
                "[Barrel]<modularshoot.tooltip.slot_count>",
                "  Scope",
                BRIEF,
                DESCRIPTION,
                "<modularshoot.tooltip.hint_shift_collapse_details>"
        ), lines);
        assertFalse(lines.contains("<modularshoot.tooltip.hint_ctrl_attributes>"), "Shift already shows all attributes");
        assertFalse(lines.contains("<modularshoot.tooltip.hint_alt_traits>"), "Shift already shows traits");
        assertFalse(lines.contains("<modularshoot.tooltip.hint_shift_expand_details>"));
        assertFalse(String.join("\n", lines).contains("Keeps recoil low."), "Shift lists traits without descriptions; Alt adds them");
    }

    @Test
    void ctrlLayerExpandsAttributesButLeavesTraitsHiddenAndCompactPlugins() {
        Fixture f = fixture();
        List<String> lines = render(f, TooltipView.DEFAULT.withCtrl(true));

        assertEquals(List.of(
                "<modularshoot.tooltip.attribute_header>",
                "  <attribute.name.generic.attack_damage>: 7",
                "  <attribute.name.generic.movement_speed>: 0.1",
                "<modularshoot.tooltip.attribute_holder_note>",
                "<modularshoot.tooltip.plugin_header>",
                "  Scope",
                BRIEF,
                "<modularshoot.tooltip.hint_alt_traits>",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), lines);
    }

    @Test
    void altLayerExpandsTraitDescriptionsButLeavesAttributesAndPluginsCompact() {
        Fixture f = fixture();
        List<String> lines = render(f, TooltipView.DEFAULT.withAlt(true));

        assertEquals(List.of(
                "<modularshoot.tooltip.attribute_header>",
                "  <attribute.name.generic.attack_damage>: 7",
                "<modularshoot.tooltip.attribute_holder_note>",
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady",
                "   |Keeps recoil low.",
                "<modularshoot.tooltip.plugin_header>",
                "  Scope",
                BRIEF,
                "<modularshoot.tooltip.hint_ctrl_attributes>",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), lines);
    }

    @Test
    void snapshotIsDeterministicAcrossRepeatedBuilds() {
        Fixture f = fixture();
        for (TooltipView view : List.of(TooltipView.DEFAULT, TooltipView.DEFAULT.withShift(true),
                TooltipView.DEFAULT.withCtrl(true), TooltipView.DEFAULT.withAlt(true))) {
            assertEquals(sections(f, view), sections(f, view), "view " + view);
        }
    }

    @Test
    void hintFlagsFollowWhatIsActuallyHidden() {
        // A gun with only the core attribute (no hidden attribute, no trait, no slots) shows no hints at all.
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        GunDefinition def = new GunDefinition(Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"), Optional.empty(),
                ShootTextureMode.PER_SHOT, TextureScaleMode.AUTO,
                Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty(),
                AttributeMount.PLAYER);
        TestGun gun = TestGun.create(GUN_ID, def).register(access);
        Player player = TestPlayer.create(access);
        player.getAttribute(holder(ATTACK_DAMAGE)).setBaseValue(7.0);

        List<String> lines = TooltipBuilder.buildTooltipSections(gun.stack(), player, access, TooltipView.DEFAULT).stream()
                .map(AttributeTooltipPlayerSideTest::plain).toList();

        assertEquals(List.of(
                "<modularshoot.tooltip.attribute_header>",
                "  <attribute.name.generic.attack_damage>: 7",
                "<modularshoot.tooltip.attribute_holder_note>"
        ), lines, "nothing hidden, no slots, no traits: no hint lines");
    }

    // ------------------------------------------------------------------
    // Extension anchors
    // ------------------------------------------------------------------

    private static TooltipSection section(String path, TooltipAnchor anchor, int order,
                                          Function<TooltipSectionContext, List<Component>> body) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("modularshoot_test", path);
        return new TooltipSection() {
            @Override public ResourceLocation id() { return id; }
            @Override public TooltipAnchor anchor() { return anchor; }
            @Override public int order() { return order; }
            @Override public List<Component> render(TooltipSectionContext context) { return body.apply(context); }
        };
    }

    @Test
    void extensionSectionsLandAtTheirAnchorsInDisplayOrder() {
        Fixture f = fixture();
        List<TooltipSectionContext> seen = new ArrayList<>();
        List<RegistrationHandle> handles = new ArrayList<>();
        try {
            handles.add(TooltipSectionRegistry.register(section("footer", TooltipAnchor.FOOTER, 0,
                    ctx -> List.of(Component.literal("EXT_FOOTER")))));
            handles.add(TooltipSectionRegistry.register(section("plugins", TooltipAnchor.PLUGINS, 0,
                    ctx -> List.of(Component.literal("EXT_PLUGINS")))));
            handles.add(TooltipSectionRegistry.register(section("attributes", TooltipAnchor.ATTRIBUTES, 0,
                    ctx -> List.of(Component.literal("EXT_ATTRIBUTES")))));
            handles.add(TooltipSectionRegistry.register(section("summary", TooltipAnchor.SUMMARY, 0,
                    ctx -> List.of(Component.literal("EXT_SUMMARY")))));
            handles.add(TooltipSectionRegistry.register(section("header", TooltipAnchor.HEADER, 0,
                    ctx -> { seen.add(ctx); return List.of(Component.literal("EXT_HEADER")); })));

            List<String> lines = render(f, TooltipView.DEFAULT);

            assertEquals(List.of(
                    "EXT_HEADER",
                    "EXT_SUMMARY",
                    "<modularshoot.tooltip.attribute_header>",
                    "  <attribute.name.generic.attack_damage>: 7",
                    "<modularshoot.tooltip.attribute_holder_note>",
                    "EXT_ATTRIBUTES",
                    "<modularshoot.tooltip.plugin_header>",
                    "  Scope",
                    BRIEF,
                    "EXT_PLUGINS",
                    "<modularshoot.tooltip.hint_ctrl_attributes>",
                    "<modularshoot.tooltip.hint_alt_traits>",
                    "<modularshoot.tooltip.hint_shift_expand_details>",
                    "EXT_FOOTER"
            ), lines);
            assertEquals(1, seen.size());
            TooltipSectionContext ctx = seen.get(0);
            assertSame(f.stack(), ctx.stack());
            assertSame(f.player(), ctx.player());
            assertSame(f.access(), ctx.registryAccess());
            assertFalse(ctx.advanced(), "advanced mirrors the Shift state");

            // Shift layer: context.advanced() follows Shift, extensions stay at the same anchors.
            List<String> shiftLines = render(f, TooltipView.DEFAULT.withShift(true));
            assertEquals("EXT_HEADER", shiftLines.get(0));
            assertEquals("EXT_SUMMARY", shiftLines.get(1));
            // The ATTRIBUTES anchor follows the whole attribute/trait/state block. Shift
            // adds the second attribute row and the trait list (2 lines), so the extension
            // moves from index 5 in the default layer to index 8 here.
            assertEquals("  <attribute.name.generic.movement_speed>: 0.1", shiftLines.get(4));
            assertEquals("<modularshoot.tooltip.attribute_holder_note>", shiftLines.get(5));
            assertEquals("<modularshoot.tooltip.trait_header>", shiftLines.get(6));
            assertEquals("  [♦]Steady", shiftLines.get(7));
            assertEquals("EXT_ATTRIBUTES", shiftLines.get(8), "shift lines: " + shiftLines);
            assertTrue(shiftLines.indexOf("EXT_PLUGINS") > shiftLines.indexOf("EXT_ATTRIBUTES"),
                    "the PLUGINS extension stays after the ATTRIBUTES one: " + shiftLines);
            assertTrue(shiftLines.contains("EXT_PLUGINS"));
            assertEquals("EXT_FOOTER", shiftLines.get(shiftLines.size() - 1));
            assertTrue(seen.get(seen.size() - 1).advanced(), "advanced is true when Shift is held");
        } finally {
            handles.forEach(RegistrationHandle::unregister);
        }
        // After unregistering, the snapshot is back to built-ins only.
        assertEquals(9, render(f, TooltipView.DEFAULT).size());
    }

    @Test
    void throwingExtensionSectionIsIsolatedAndKeepsBuiltInBars() {
        Fixture f = fixture();
        List<RegistrationHandle> handles = new ArrayList<>();
        try {
            handles.add(TooltipSectionRegistry.register(section("boom", TooltipAnchor.ATTRIBUTES, 0,
                    ctx -> { throw new IllegalStateException("deliberate test failure"); })));
            handles.add(TooltipSectionRegistry.register(section("after_boom", TooltipAnchor.ATTRIBUTES, 1,
                    ctx -> List.of(Component.literal("EXT_SURVIVOR")))));
            handles.add(TooltipSectionRegistry.register(section("nulls", TooltipAnchor.FOOTER, 0, ctx -> {
                List<Component> withNull = new ArrayList<>();
                withNull.add(Component.literal("EXT_FOOTER"));
                withNull.add(null);
                return withNull;
            })));

            List<String> lines = render(f, TooltipView.DEFAULT);

            assertEquals("<modularshoot.tooltip.attribute_header>", lines.get(0));
            assertTrue(lines.contains("EXT_SURVIVOR"), "a sibling section at the same anchor still renders: " + lines);
            assertEquals("EXT_FOOTER", lines.get(lines.size() - 1));
            assertFalse(lines.contains("null"), "null lines are filtered out");
            assertEquals(9 + 2, lines.size());
        } finally {
            handles.forEach(RegistrationHandle::unregister);
        }
    }

    @Test
    void sectionReturningEmptyListContributesNothing() {
        Fixture f = fixture();
        RegistrationHandle handle = TooltipSectionRegistry.register(section("empty", TooltipAnchor.SUMMARY, 0,
                ctx -> List.of()));
        try {
            assertEquals(render(f, TooltipView.DEFAULT).size(), 9);
            assertFalse(render(f, TooltipView.DEFAULT).contains("null"));
        } finally {
            handle.unregister();
        }
    }
}
