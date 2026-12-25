package org.yanbwe.modularshoot.client.tooltip;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginDescriptionRendererTest {

    private static final String SHORT = "Reduces spread by a quarter.";

    static PluginDefinition plugin(Optional<String> description) {
        return new PluginDefinition(
                List.of(), 0, ResourceLocation.parse("minecraft:stick"), TextureScaleMode.AUTO,
                List.of(), Map.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Map.of(), Optional.of("Test Plugin"), Optional.of("A short brief."), description,
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    private static String text(Component component) {
        return AttributeTooltipPlayerSideTest.plain(component);
    }

    private static boolean isHint(Component component, String key) {
        return component.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                && key.equals(tc.getKey());
    }

    @Test
    void shortDescriptionIsShownInFullWithoutAnyShiftHint() {
        List<Component> collapsed = PluginDescriptionRenderer.render(plugin(Optional.of(SHORT)), false);
        List<Component> expanded = PluginDescriptionRenderer.render(plugin(Optional.of(SHORT)), true);

        assertEquals(1, collapsed.size());
        assertEquals(SHORT, text(collapsed.get(0)));
        assertEquals(collapsed, expanded, "a short description needs no expansion, so Shift does not change it");
        assertFalse(PluginDescriptionRenderer.isLongDescription(SHORT));
    }

    @Test
    void descriptionUsesGreyItalicStyleDistinctFromTheBriefLine() {
        Component descriptionLine = PluginDescriptionRenderer.render(plugin(Optional.of(SHORT)), false).get(0);
        Component briefLine = TooltipUtils.resolveText("A short brief.").withStyle(ChatFormatting.GRAY);

        assertTrue(descriptionLine.getStyle().isItalic(), "description lines are italic");
        assertEquals(ChatFormatting.GRAY.getColor(), descriptionLine.getStyle().getColor().getValue());
        assertFalse(briefLine.getStyle().isItalic(), "brief lines stay plain grey");
        assertEquals(ChatFormatting.GRAY.getColor(), briefLine.getStyle().getColor().getValue());
        assertEquals(briefLine, briefLine.copy().withStyle(ChatFormatting.GRAY), "sanity: brief styling is stable");
    }

    @Test
    void longDescriptionCollapsesToSummaryWithHoldShiftHint() {
        String longText = "Increases the projectile velocity significantly while also tightening the overall spread pattern.";
        assertTrue(PluginDescriptionRenderer.isLongDescription(longText));
        List<Component> collapsed = PluginDescriptionRenderer.render(plugin(Optional.of(longText)), false);

        assertEquals(2, collapsed.size());
        String summary = text(collapsed.get(0));
        assertTrue(summary.endsWith("…"), summary);
        assertEquals(PluginDescriptionRenderer.SUMMARY_MAX_CODE_POINTS + 1, summary.codePointCount(0, summary.length()));
        assertTrue(longText.startsWith(summary.substring(0, summary.length() - 1)), "summary is a prefix of the description");
        assertTrue(collapsed.get(0).getStyle().isItalic());
        assertTrue(isHint(collapsed.get(1), "modularshoot.tooltip.hint_shift_details"), text(collapsed.get(1)));
        assertEquals(ChatFormatting.DARK_GRAY.getColor(), collapsed.get(1).getStyle().getColor().getValue());
    }

    @Test
    void expandedLongDescriptionShowsEveryParagraphAndCollapseHint() {
        String longText = "Increases the projectile velocity significantly while also tightening the overall spread pattern.";
        List<Component> expanded = PluginDescriptionRenderer.render(plugin(Optional.of(longText)), true);

        assertEquals(2, expanded.size());
        assertEquals(longText, text(expanded.get(0)));
        assertTrue(isHint(expanded.get(1), "modularshoot.tooltip.hint_shift_collapse_details"), text(expanded.get(1)));
    }

    @Test
    void severalParagraphsCountAsLongEvenWhenEachIsShort() {
        String twoParagraphs = "First line.\nSecond line.";
        assertTrue(PluginDescriptionRenderer.isLongDescription(twoParagraphs));

        List<Component> collapsed = PluginDescriptionRenderer.render(plugin(Optional.of(twoParagraphs)), false);
        assertEquals(2, collapsed.size());
        assertEquals("First line. Second line.", text(collapsed.get(0)), "collapsed summary flattens paragraphs with a space");
        assertTrue(isHint(collapsed.get(1), "modularshoot.tooltip.hint_shift_details"));

        List<Component> expanded = PluginDescriptionRenderer.render(plugin(Optional.of(twoParagraphs)), true);
        assertEquals(3, expanded.size());
        assertEquals("First line.", text(expanded.get(0)));
        assertEquals("Second line.", text(expanded.get(1)));
        assertTrue(isHint(expanded.get(2), "modularshoot.tooltip.hint_shift_collapse_details"));
    }

    @Test
    void shortLimitCountsCodePointsNotUtf16Units() {
        String thirtySix = "散".repeat(36);
        String thirtySeven = "散".repeat(37);
        assertFalse(PluginDescriptionRenderer.isLongDescription(thirtySix));
        assertTrue(PluginDescriptionRenderer.isLongDescription(thirtySeven));
        assertEquals(1, PluginDescriptionRenderer.render(thirtySix, false).size());
        List<Component> collapsed = PluginDescriptionRenderer.render(thirtySeven, false);
        assertEquals(2, collapsed.size());
        assertEquals("散".repeat(24) + "…", text(collapsed.get(0)));
    }

    @Test
    void missingOrBlankDescriptionRendersNothing() {
        assertTrue(PluginDescriptionRenderer.render(plugin(Optional.empty()), false).isEmpty());
        assertTrue(PluginDescriptionRenderer.render(plugin(Optional.empty()), true).isEmpty());
        assertTrue(PluginDescriptionRenderer.render(plugin(Optional.of("   ")), false).isEmpty());
        assertTrue(PluginDescriptionRenderer.render(plugin(Optional.of(" \n ")), true).isEmpty());
        assertFalse(PluginDescriptionRenderer.isLongDescription(null));
        assertFalse(PluginDescriptionRenderer.isLongDescription(""));
    }

    @Test
    void renderIsDeterministicAcrossCalls() {
        PluginDefinition definition = plugin(Optional.of("One.\nTwo.\nThree."));
        assertEquals(PluginDescriptionRenderer.render(definition, false), PluginDescriptionRenderer.render(definition, false));
        assertEquals(PluginDescriptionRenderer.render(definition, true), PluginDescriptionRenderer.render(definition, true));
    }
}
