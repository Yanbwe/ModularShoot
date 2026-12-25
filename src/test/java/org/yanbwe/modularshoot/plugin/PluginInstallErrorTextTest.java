package org.yanbwe.modularshoot.plugin;

import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Player-facing install failure text: every failure code has a localised
 * fallback in both languages, a detail message from the pipeline always wins,
 * and "no matching slot type" is no longer reported as "slots full".
 */
class PluginInstallErrorTextTest {

    private static String keyOf(Component component) {
        assertInstanceOf(TranslatableContents.class, component.getContents(),
                () -> "expected a translatable component but got: " + component);
        return ((TranslatableContents) component.getContents()).getKey();
    }

    @Test
    void everyCodeHasALocalisedFallback() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (ApiErrorCode code : ApiErrorCode.values()) {
            String key = PluginInstallEventHandler.fallbackKey(code);
            assertTrue(zh.containsKey(key), "zh_cn is missing the install fallback for " + code + ": " + key);
            assertTrue(en.containsKey(key), "en_us is missing the install fallback for " + code + ": " + key);
            assertEquals(key, keyOf(PluginInstallEventHandler.failureMessage(code, null)));
        }
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(null));
        assertTrue(zh.containsKey(PluginInstallEventHandler.INSTALL_FAILED_KEY));
        assertTrue(en.containsKey(PluginInstallEventHandler.INSTALL_FAILED_KEY));
    }

    @Test
    void failureCodesMapToTheirOwnReason() {
        assertEquals("modularshoot.install.error.not_plugin", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NOT_A_PLUGIN));
        assertEquals("modularshoot.install.error.no_gun_data", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NOT_A_GUN));
        assertEquals("modularshoot.install.error.no_gun_data", PluginInstallEventHandler.fallbackKey(ApiErrorCode.MISSING_GUN_DATA));
        assertEquals("modularshoot.install.error.missing_definition", PluginInstallEventHandler.fallbackKey(ApiErrorCode.PLUGIN_NOT_FOUND));
        assertEquals("modularshoot.install.error.no_matching_type", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NO_MATCHING_TYPE));
        assertEquals("modularshoot.install.error.slots_full", PluginInstallEventHandler.fallbackKey(ApiErrorCode.SLOTS_FULL));
        assertEquals("modularshoot.install.error.already_installed", PluginInstallEventHandler.fallbackKey(ApiErrorCode.ALREADY_INSTALLED));
        assertEquals("modularshoot.install.error.blocked", PluginInstallEventHandler.fallbackKey(ApiErrorCode.CANCELLED));
        assertEquals("modularshoot.uninstall.error.locked", PluginInstallEventHandler.fallbackKey(ApiErrorCode.LOCKED));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.EXCLUSIVE_GROUP_CONFLICT));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.INTERNAL_ERROR));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.WRONG_DOMAIN));
    }

    @Test
    void detailMessageWinsOverTheFallback() {
        Component detail = Component.literal("the gun does not accept this shard");
        assertSame(detail, PluginInstallEventHandler.failureMessage(ApiErrorCode.NO_MATCHING_TYPE, detail));
        assertSame(detail, PluginInstallEventHandler.failureMessage(null, detail));
    }

    @Test
    void noMatchingSlotTypeAndSlotsFullAreDistinctMessages() {
        String noType = PluginInstallService.slotErrorKey(ApiErrorCode.NO_MATCHING_TYPE);
        String full = PluginInstallService.slotErrorKey(ApiErrorCode.SLOTS_FULL);
        assertEquals("modularshoot.install.error.no_matching_type", noType);
        assertEquals("modularshoot.install.error.slots_full", full);
        assertNotEquals(noType, full);
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        assertTrue(zh.containsKey(noType) && en.containsKey(noType));
        assertTrue(zh.containsKey(full) && en.containsKey(full));
        assertNotEquals(zh.get(noType), zh.get(full));
        assertNotEquals(en.get(noType), en.get(full));
        assertEquals(full, PluginInstallService.slotErrorKey(ApiErrorCode.LOCKED));
    }
}

