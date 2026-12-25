package org.yanbwe.modularshoot.command;

import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link CommandFeedback}: every failure code resolves to a
 * translation key that exists in both shipped languages, a detailed API
 * message always wins, and id filtering is case-insensitive, prefix-based and
 * sorted.
 */
class CommandFeedbackTest {

    private static String keyOf(Component component) {
        assertInstanceOf(TranslatableContents.class, component.getContents(),
                () -> "expected a translatable component but got: " + component);
        return ((TranslatableContents) component.getContents()).getKey();
    }

    @Test
    void everyErrorCodeFallsBackToALocalisedMessage() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (ApiErrorCode code : ApiErrorCode.values()) {
            String key = keyOf(CommandFeedback.error(code, null));
            assertTrue(zh.containsKey(key), "zh_cn is missing the fallback for " + code + ": " + key);
            assertTrue(en.containsKey(key), "en_us is missing the fallback for " + code + ": " + key);
            assertEquals(key, CommandFeedback.errorKey(code));
        }
        String nullKey = keyOf(CommandFeedback.error(null, null));
        assertEquals("modularshoot.command.error.generic", nullKey);
        assertTrue(zh.containsKey(nullKey) && en.containsKey(nullKey));
    }

    @Test
    void actionableCodesMapToSpecificMessages() {
        assertEquals("modularshoot.uninstall.error.not_gun_or_no_data", CommandFeedback.errorKey(ApiErrorCode.NOT_A_GUN));
        assertEquals("modularshoot.uninstall.error.not_gun_or_no_data", CommandFeedback.errorKey(ApiErrorCode.MISSING_GUN_DATA));
        assertEquals("modularshoot.uninstall.error.uuid_not_found", CommandFeedback.errorKey(ApiErrorCode.INSTANCE_NOT_FOUND));
        assertEquals("modularshoot.uninstall.error.locked", CommandFeedback.errorKey(ApiErrorCode.LOCKED));
        assertEquals("modularshoot.uninstall.error.canceled", CommandFeedback.errorKey(ApiErrorCode.CANCELLED));
        assertEquals("modularshoot.uninstall.error.would_overflow", CommandFeedback.errorKey(ApiErrorCode.WOULD_OVERFLOW));
        assertEquals("modularshoot.uninstall.error.no_candidate", CommandFeedback.errorKey(ApiErrorCode.NO_CANDIDATE));
        assertEquals("modularshoot.command.error.invalid_argument", CommandFeedback.errorKey(ApiErrorCode.INVALID_ARGUMENT));
        assertEquals("modularshoot.api.error.internal_error", CommandFeedback.errorKey(ApiErrorCode.INTERNAL_ERROR));
        assertEquals("modularshoot.command.error.generic", CommandFeedback.errorKey(ApiErrorCode.WRONG_DOMAIN));
        assertEquals("modularshoot.command.error.generic", CommandFeedback.errorKey(ApiErrorCode.EXCLUSIVE_GROUP_CONFLICT));
    }

    @Test
    void detailMessageWinsOverTheFallback() {
        Component detail = Component.literal("slot is locked by a datapack rule");
        assertSame(detail, CommandFeedback.error(ApiErrorCode.LOCKED, detail));
        assertSame(detail, CommandFeedback.error(null, detail));
    }

    @Test
    void filterIdsIsCaseInsensitivePrefixAndSorted() {
        List<ResourceLocation> ids = List.of(
                ResourceLocation.parse("modularshoot:peachwood_sword"),
                ResourceLocation.parse("modularshoot:blood_sword"),
                ResourceLocation.parse("other:blood_axe"),
                ResourceLocation.parse("modularshoot:composite_cane"));
        assertEquals(
                List.of("modularshoot:blood_sword", "modularshoot:composite_cane", "modularshoot:peachwood_sword"),
                CommandFeedback.filterIds(ids, "modularshoot:"));
        assertEquals(
                List.of("modularshoot:blood_sword", "other:blood_axe"),
                CommandFeedback.filterIds(ids, "bl"));
        assertEquals(
                List.of("modularshoot:composite_cane"),
                CommandFeedback.filterIds(ids, "MODULARSHOOT:C"));
        assertTrue(CommandFeedback.filterIds(ids, "nope").isEmpty());
        assertEquals(4, CommandFeedback.filterIds(ids, "").size());
        assertEquals(4, CommandFeedback.filterIds(ids, null).size());
    }
}

