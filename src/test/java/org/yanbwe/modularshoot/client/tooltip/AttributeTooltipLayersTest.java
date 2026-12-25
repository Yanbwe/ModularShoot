package org.yanbwe.modularshoot.client.tooltip;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.hasTranslation;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.plain;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.rootKey;

/**
 * Layer behaviour of the trait bar and the modifier-hint matrix of a gun that
 * carries traits but no attributes or slots.
 */
class AttributeTooltipLayersTest {

    static {
        // Hint rendering goes through TooltipBuilder.buildTooltipSections, which
        // consults StateTooltipBuilder and therefore needs the NeoForge player-state
        // attachment bound by StateTooltipBuildTest's headless bootstrap.
        try {
            Class.forName("org.yanbwe.modularshoot.client.tooltip.StateTooltipBuildTest");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:trait_layer_gun");
    private static final ResourceLocation STEADY = ResourceLocation.parse("modularshoot:steady");
    private static final ResourceLocation LOUD = ResourceLocation.parse("modularshoot:loud");

    private record Fixture(TestRegistryAccess access, TestGun gun, ItemStack stack, Player player) {
    }

    private static Fixture fixture(Map<ResourceLocation, Boolean> traits) {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.TRAITS_KEY, STEADY,
                new Trait(true, "Keeps recoil low.", Optional.of("Steady"), Optional.empty(), Optional.of("Recoil -20%"), false, 10, List.of()));
        access.register(ModularShootRegistries.TRAITS_KEY, LOUD,
                new Trait(false, "Makes every shot louder.", Optional.of("Loud"), Optional.empty(), Optional.empty(), true, 0, List.of()));
        TestGun gun = TestGun.create(GUN_ID, TestGun.definition(Map.of(), traits, Map.of())).register(access);
        return new Fixture(access, gun, gun.stack(), TestPlayer.create(access));
    }

    private static List<Component> bar(Fixture f, TooltipView view) {
        return TraitTooltipBuilder.buildTraitBar(f.stack(), f.player(), f.access(), view);
    }

    private static List<String> lines(Fixture f, TooltipView view) {
        return bar(f, view).stream().map(AttributeTooltipPlayerSideTest::plain).toList();
    }

    private static List<String> tooltip(Fixture f, TooltipView view) {
        return TooltipBuilder.buildTooltipSections(f.stack(), f.player(), f.access(), view).stream()
                .map(AttributeTooltipPlayerSideTest::plain).toList();
    }

    @Test
    void defaultLayerHidesTheTraitBarEntirely() {
        Fixture f = fixture(Map.of(STEADY, true));
        assertTrue(bar(f, TooltipView.DEFAULT).isEmpty());
        assertTrue(TraitTooltipBuilder.hasVisibleTraits(f.stack(), f.access()));
    }

    @Test
    void shiftLayerListsTraitsWithoutDescriptions() {
        Fixture f = fixture(Map.of(STEADY, true, LOUD, false));
        List<Component> bar = bar(f, TooltipView.DEFAULT.withShift(true));

        assertEquals(List.of(
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady",
                "  [×]Loud"
        ), bar.stream().map(AttributeTooltipPlayerSideTest::plain).toList());
        assertEquals("modularshoot.tooltip.trait_header", rootKey(bar.get(0)));
        // 行结构：空根 + ["  ", 符号, 名称]；符号在 siblings[1]，名称在 siblings[2]。
        assertEquals(ChatFormatting.GREEN.getColor(), bar.get(1).getSiblings().get(1).getStyle().getColor().getValue());
        assertEquals(ChatFormatting.RED.getColor(), bar.get(2).getSiblings().get(1).getStyle().getColor().getValue());
        assertEquals(ChatFormatting.GRAY.getColor(), bar.get(2).getSiblings().get(2).getStyle().getColor().getValue(),
                "a force_show trait whose value is false is rendered grey");
    }

    @Test
    void altLayerAddsDescriptionOrBriefDetails() {
        Fixture f = fixture(Map.of(STEADY, true, LOUD, false));
        List<Component> bar = bar(f, TooltipView.DEFAULT.withAlt(true));

        assertEquals(List.of(
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady",
                "   |Keeps recoil low.",
                "  [×]Loud",
                "   |Makes every shot louder."
        ), bar.stream().map(AttributeTooltipPlayerSideTest::plain).toList());
        // 详情行：空根 + [灰色 "   |", 灰色描述]。
        assertEquals(ChatFormatting.GRAY.getColor(), bar.get(2).getSiblings().get(0).getStyle().getColor().getValue());
        assertEquals(ChatFormatting.GRAY.getColor(), bar.get(2).getSiblings().get(1).getStyle().getColor().getValue());
        assertEquals(ChatFormatting.GRAY.getColor(), bar.get(4).getSiblings().get(1).getStyle().getColor().getValue());
        assertEquals("Keeps recoil low.", plain(bar.get(2).getSiblings().get(1)));
    }

    @Test
    void falseTraitWithoutForceShowNeverAppears() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.TRAITS_KEY, STEADY,
                new Trait(true, "Keeps recoil low.", Optional.of("Steady"), Optional.empty(), Optional.empty(), false, 0, List.of()));
        access.register(ModularShootRegistries.TRAITS_KEY, LOUD,
                new Trait(false, "Hidden when inactive.", Optional.of("Loud"), Optional.empty(), Optional.empty(), false, 0, List.of()));
        TestGun gun = TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(STEADY, true), Map.of())).register(access);
        ItemStack stack = gun.stack();

        for (TooltipView view : List.of(TooltipView.DEFAULT, TooltipView.DEFAULT.withShift(true), TooltipView.DEFAULT.withAlt(true))) {
            List<String> rendered = TraitTooltipBuilder.buildTraitBar(stack, null, access, view).stream()
                    .map(AttributeTooltipPlayerSideTest::plain).toList();
            assertFalse(rendered.stream().anyMatch(s -> s.contains("Loud")), "view " + view + ": " + rendered);
        }
        // Without any visible trait the bar stays empty even under Shift/Alt.
        TestRegistryAccess quietAccess = TestRegistryAccess.create();
        quietAccess.register(ModularShootRegistries.TRAITS_KEY, LOUD,
                new Trait(false, "Hidden when inactive.", Optional.of("Loud"), Optional.empty(), Optional.empty(), false, 0, List.of()));
        TestGun quiet = TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(), Map.of())).register(quietAccess);
        assertTrue(TraitTooltipBuilder.buildTraitBar(quiet.stack(), null, quietAccess, TooltipView.DEFAULT.withShift(true)).isEmpty());
        assertTrue(TraitTooltipBuilder.buildTraitBar(quiet.stack(), null, quietAccess, TooltipView.DEFAULT.withAlt(true)).isEmpty());
        assertFalse(TraitTooltipBuilder.hasVisibleTraits(quiet.stack(), quietAccess));
    }

    @Test
    void traitsSortByPriorityDescendingThenIdAscending() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation alpha = ResourceLocation.parse("modularshoot:alpha");
        ResourceLocation zeta = ResourceLocation.parse("modularshoot:zeta");
        ResourceLocation low = ResourceLocation.parse("modularshoot:low_priority");
        access.register(ModularShootRegistries.TRAITS_KEY, zeta, new Trait(true, "", Optional.of("Zeta"), Optional.empty(), Optional.empty(), false, 5, List.of()));
        access.register(ModularShootRegistries.TRAITS_KEY, alpha, new Trait(true, "", Optional.of("Alpha"), Optional.empty(), Optional.empty(), false, 5, List.of()));
        access.register(ModularShootRegistries.TRAITS_KEY, low, new Trait(true, "", Optional.of("Low"), Optional.empty(), Optional.empty(), false, 1, List.of()));
        TestGun gun = TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(zeta, true, alpha, true, low, true), Map.of())).register(access);

        List<String> rendered = TraitTooltipBuilder.buildTraitBar(gun.stack(), null, access, TooltipView.DEFAULT.withShift(true)).stream()
                .map(AttributeTooltipPlayerSideTest::plain).toList();

        assertEquals(List.of(
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Alpha",
                "  [♦]Zeta",
                "  [♦]Low"
        ), rendered);
    }

    @Test
    void langPrefixedTraitNameResolvesThroughTheTranslationKey() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.TRAITS_KEY, STEADY,
                new Trait(true, "lang:modularshoot.example.trait.detail", Optional.of("lang:modularshoot.example.trait.name"),
                        Optional.empty(), Optional.empty(), false, 0, List.of()));
        TestGun gun = TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(STEADY, true), Map.of())).register(access);

        List<Component> bar = TraitTooltipBuilder.buildTraitBar(gun.stack(), null, access, TooltipView.DEFAULT.withAlt(true));

        assertEquals("  [♦]<modularshoot.example.trait.name>", plain(bar.get(1)));
        assertTrue(hasTranslation(bar.get(1), "modularshoot.example.trait.name"));
        assertEquals("   |<modularshoot.example.trait.detail>", plain(bar.get(2)));
        assertTrue(hasTranslation(bar.get(2), "modularshoot.example.trait.detail"));
    }

    // ------------------------------------------------------------------
    // Hint matrix (traits only: no attributes, no slots)
    // ------------------------------------------------------------------

    @Test
    void defaultLayerShowsAltAndShiftHintsForVisibleTraits() {
        Fixture f = fixture(Map.of(STEADY, true));

        assertEquals(List.of(
                "<modularshoot.tooltip.hint_alt_traits>",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), tooltip(f, TooltipView.DEFAULT));
    }

    @Test
    void shiftLayerShowsTraitsAndNoHints() {
        Fixture f = fixture(Map.of(STEADY, true));

        assertEquals(List.of(
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady"
        ), tooltip(f, TooltipView.DEFAULT.withShift(true)));
    }

    @Test
    void altLayerShowsTraitDetailsAndOnlyTheShiftHint() {
        Fixture f = fixture(Map.of(STEADY, true));

        assertEquals(List.of(
                "<modularshoot.tooltip.trait_header>",
                "  [♦]Steady",
                "   |Keeps recoil low.",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), tooltip(f, TooltipView.DEFAULT.withAlt(true)));
    }

    @Test
    void ctrlLayerDoesNotAffectTraits() {
        Fixture f = fixture(Map.of(STEADY, true));

        assertEquals(List.of(
                "<modularshoot.tooltip.hint_alt_traits>",
                "<modularshoot.tooltip.hint_shift_expand_details>"
        ), tooltip(f, TooltipView.DEFAULT.withCtrl(true)), "Ctrl only expands attributes");
    }

    @Test
    void gunWithoutVisibleTraitsShowsNoAltHint() {
        Fixture f = fixture(Map.of());
        assertEquals(List.of(), tooltip(f, TooltipView.DEFAULT));
        assertEquals(List.of(), lines(f, TooltipView.DEFAULT.withAlt(true)));
    }
}
