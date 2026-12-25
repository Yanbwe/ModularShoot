package org.yanbwe.modularshoot.command;

import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.command.ListSubcommand.Entry;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Formatting tests for {@code /modularshoot list guns|plugins}: the header
 * carries the count, every entry shows its id and optional display name, and
 * plugin entries carry installed / locked marks.
 */
class ListSubcommandTest {

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static String keyOf(Component component) {
        assertInstanceOf(TranslatableContents.class, component.getContents(),
                () -> "expected a translatable component but got: " + component);
        return ((TranslatableContents) component.getContents()).getKey();
    }

    private static Object headerArg(Component component) {
        return ((TranslatableContents) component.getContents()).getArgs()[0];
    }

    @Test
    void emptyListingsUseDedicatedLocalisedHints() {
        Component guns = ListSubcommand.gunsComponent(List.of());
        assertEquals("modularshoot.command.list.guns_empty", keyOf(guns));
        Component plugins = ListSubcommand.pluginsComponent(List.of());
        assertEquals("modularshoot.command.list.plugins_empty", keyOf(plugins));
    }

    @Test
    void gunListingShowsCountIdAndOptionalName() {
        Component listing = ListSubcommand.gunsComponent(List.of(
                new Entry(id("blood_sword"), "modularshoot.example.gun.blood_sword", false, false),
                new Entry(id("silent_gun"), null, false, false)));
        assertEquals("modularshoot.command.list.guns_header", keyOf(listing));
        assertEquals(2, headerArg(listing));
        List<Component> siblings = listing.getSiblings();
        assertEquals(6, siblings.size());
        assertEquals("\n  • ", siblings.get(0).getString());
        assertEquals("modularshoot:blood_sword", siblings.get(1).getString());
        assertEquals(" — ", siblings.get(2).getString());
        assertEquals("modularshoot.example.gun.blood_sword", keyOf(siblings.get(3)));
        assertEquals("\n  • ", siblings.get(4).getString());
        assertEquals("modularshoot:silent_gun", siblings.get(5).getString());
    }

    @Test
    void pluginListingMarksInstalledAndLockedInstances() {
        Component listing = ListSubcommand.pluginsComponent(List.of(
                new Entry(id("fragment_fire"), "modularshoot.example.plugin.fragment_fire", true, true),
                new Entry(id("fragment_ice"), null, false, false),
                new Entry(id("fragment_guard"), "modularshoot.example.plugin.fragment_guard", true, false)));
        assertEquals("modularshoot.command.list.plugins_header", keyOf(listing));
        assertEquals(3, headerArg(listing));
        List<Component> siblings = listing.getSiblings();
        assertEquals(16, siblings.size());
        assertEquals("\n  • ", siblings.get(0).getString());
        assertEquals("modularshoot:fragment_fire", siblings.get(1).getString());
        assertEquals(" — ", siblings.get(2).getString());
        assertEquals("modularshoot.example.plugin.fragment_fire", keyOf(siblings.get(3)));
        assertEquals("  ", siblings.get(4).getString());
        assertEquals("modularshoot.command.list.mark_installed", keyOf(siblings.get(5)));
        assertEquals(" ", siblings.get(6).getString());
        assertEquals("modularshoot.command.list.mark_locked", keyOf(siblings.get(7)));
        assertEquals("\n  • ", siblings.get(8).getString());
        assertEquals("modularshoot:fragment_ice", siblings.get(9).getString());
        assertEquals("\n  • ", siblings.get(10).getString());
        assertEquals("modularshoot:fragment_guard", siblings.get(11).getString());
        assertEquals(" — ", siblings.get(12).getString());
        assertEquals("modularshoot.example.plugin.fragment_guard", keyOf(siblings.get(13)));
        assertEquals("  ", siblings.get(14).getString());
        assertEquals("modularshoot.command.list.mark_installed", keyOf(siblings.get(15)));
    }

    @Test
    void listKeysExistInBothLanguages() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (String key : List.of(
                "modularshoot.command.list.guns_header", "modularshoot.command.list.guns_empty",
                "modularshoot.command.list.plugins_header", "modularshoot.command.list.plugins_empty",
                "modularshoot.command.list.mark_installed", "modularshoot.command.list.mark_locked")) {
            assertTrue(zh.containsKey(key), "zh_cn is missing " + key);
            assertTrue(en.containsKey(key), "en_us is missing " + key);
        }
        assertTrue(zh.containsKey("modularshoot.example.gun.blood_sword"));
        assertTrue(en.containsKey("modularshoot.example.gun.blood_sword"));
    }
}

