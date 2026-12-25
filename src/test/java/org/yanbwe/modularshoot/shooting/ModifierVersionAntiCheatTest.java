package org.yanbwe.modularshoot.shooting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link ModifierVersionAntiCheat} 连续失配计数测试：阈值触发、触发后归零、
 * 匹配清零、断线清理、玩家隔离与空参数拒绝。
 */
class ModifierVersionAntiCheatTest {

    private final UUID player = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @AfterEach
    void tearDown() {
        ModifierVersionAntiCheat.clearAllForTests();
    }

    @Test
    void mismatchesBelowThresholdAccumulate() {
        for (int i = 1; i < ModifierVersionAntiCheat.CHEAT_THRESHOLD; i++) {
            ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
            assertEquals(i, ModifierVersionAntiCheat.mismatchStreak(player));
        }
    }

    @Test
    void reachingThresholdLogsAndRestartsStreakAtZero() {
        for (int i = 0; i < ModifierVersionAntiCheat.CHEAT_THRESHOLD; i++) {
            ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        }
        assertEquals(0, ModifierVersionAntiCheat.mismatchStreak(player), "counter restarts after the verdict");
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        assertEquals(1, ModifierVersionAntiCheat.mismatchStreak(player), "a new streak begins after the verdict");
    }

    @Test
    void matchingPacketResetsConsecutiveMismatchCounter() {
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        ModifierVersionAntiCheat.recordMatch(player);
        assertEquals(0, ModifierVersionAntiCheat.mismatchStreak(player));
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        assertEquals(1, ModifierVersionAntiCheat.mismatchStreak(player), "reset prevents a false verdict at threshold");
    }

    @Test
    void playersAreTrackedIndependently() {
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        ModifierVersionAntiCheat.recordMismatch(other, "q", 1, 2);
        assertEquals(2, ModifierVersionAntiCheat.mismatchStreak(player));
        assertEquals(1, ModifierVersionAntiCheat.mismatchStreak(other));
    }

    @Test
    void clearPlayerRemovesOnlyThatPlayersStreak() {
        ModifierVersionAntiCheat.recordMismatch(player, "p", 1, 2);
        ModifierVersionAntiCheat.recordMismatch(other, "q", 1, 2);
        ModifierVersionAntiCheat.clearPlayer(player);
        assertEquals(0, ModifierVersionAntiCheat.mismatchStreak(player));
        assertEquals(1, ModifierVersionAntiCheat.mismatchStreak(other));
    }

    @Test
    void nullPlayerIsRejected() {
        assertThrows(NullPointerException.class, () -> ModifierVersionAntiCheat.recordMismatch(null, "p", 1, 2));
        assertThrows(NullPointerException.class, () -> ModifierVersionAntiCheat.recordMatch(null));
        assertThrows(NullPointerException.class, () -> ModifierVersionAntiCheat.clearPlayer(null));
    }
}
