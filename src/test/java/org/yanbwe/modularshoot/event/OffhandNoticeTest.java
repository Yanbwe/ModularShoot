package org.yanbwe.modularshoot.event;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Offhand notices: the "cannot hold a gun offhand" line is shown once per
 * login and the "gun was dropped" line every time a drop is blocked; both
 * texts exist in both languages and differ from each other.
 */
class OffhandNoticeTest {

    @Test
    void restrictedNoticeIsShownOnlyOncePerPlayerAndLogin() {
        Set<UUID> notified = new HashSet<>();
        UUID player = UUID.randomUUID();
        assertTrue(OffhandRestrictionHandler.firstNotice(notified, player), "first attempt this login is announced");
        assertFalse(OffhandRestrictionHandler.firstNotice(notified, player), "later attempts stay quiet");
        assertFalse(OffhandRestrictionHandler.firstNotice(notified, player));
        assertEquals(1, notified.size());
        UUID other = UUID.randomUUID();
        assertTrue(OffhandRestrictionHandler.firstNotice(notified, other), "each player has their own notice flag");
        assertEquals(2, notified.size());
        notified.remove(player);
        assertTrue(OffhandRestrictionHandler.firstNotice(notified, player), "after a logout the next login is announced again");
    }

    @Test
    void bothOffhandMessagesExistInBothLanguages() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (String key : new String[] {OffhandRestrictionHandler.OFFHAND_RESTRICTED_KEY, OffhandRestrictionHandler.OFFHAND_DROPPED_KEY}) {
            assertTrue(zh.containsKey(key), "zh_cn is missing " + key);
            assertTrue(en.containsKey(key), "en_us is missing " + key);
            assertFalse(zh.get(key).isBlank());
            assertFalse(en.get(key).isBlank());
        }
        assertNotEquals(zh.get(OffhandRestrictionHandler.OFFHAND_RESTRICTED_KEY),
                zh.get(OffhandRestrictionHandler.OFFHAND_DROPPED_KEY), "the drop notice is a separate message");
        assertNotEquals(en.get(OffhandRestrictionHandler.OFFHAND_RESTRICTED_KEY),
                en.get(OffhandRestrictionHandler.OFFHAND_DROPPED_KEY));
        assertEquals("modularshoot.offhand_restricted", OffhandRestrictionHandler.OFFHAND_RESTRICTED_KEY);
        assertEquals("modularshoot.offhand_dropped", OffhandRestrictionHandler.OFFHAND_DROPPED_KEY);
    }
}

