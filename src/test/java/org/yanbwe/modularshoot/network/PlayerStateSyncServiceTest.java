package org.yanbwe.modularshoot.network;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.state.PlayerStateThrottleManager;
import org.yanbwe.modularshoot.support.TestPlayer;

/**
 * {@link PlayerStateSyncService} 无头可测部分：登出事件清理该玩家的节流脏标记，
 * 不影响其他玩家。登录/登录后发包路径需要真实 {@code ServerPlayer} 与网络连接，
 * 由 GameTest 的登录同步场景覆盖。
 */
class PlayerStateSyncServiceTest {

    private final PlayerStateThrottleManager throttle = PlayerStateThrottleManager.getInstance();

    @AfterEach
    void tearDown() {
        throttle.cleanup(java.util.Set.of());
    }

    @Test
    void logoutRemovesThrottleEntryForThatPlayerOnly() {
        Player player = TestPlayer.create();
        UUID other = UUID.randomUUID();
        UUID id = player.getUUID();
        try {
            throttle.markDirty(id);
            throttle.markDirty(other);
            assertTrue(throttle.shouldSync(id, 10));
            assertTrue(throttle.shouldSync(other, 10));

            PlayerStateSyncService.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));

            assertFalse(throttle.shouldSync(id, 100), "logged-out player no longer holds a dirty throttle entry");
            assertTrue(throttle.shouldSync(other, 100), "other players are unaffected");
        } finally {
            throttle.remove(id);
            throttle.remove(other);
        }
    }
}
