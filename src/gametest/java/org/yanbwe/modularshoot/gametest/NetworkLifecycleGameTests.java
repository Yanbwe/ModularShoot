package org.yanbwe.modularshoot.gametest;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.network.PlayerStateSyncService;
import org.yanbwe.modularshoot.state.PlayerStateThrottleManager;

/**
 * WP-07 network lifecycle smoke test: the login critical-moment sync dispatches
 * through a live server connection, and logout clears only that player's
 * throttled dirty entry.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class NetworkLifecycleGameTests {

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_network_lifecycle")
    public void loginSyncDispatchesAndLogoutClearsOnlyThatPlayersThrottleEntry(GameTestHelper helper) {
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        UUID owner = player.getUUID();
        UUID other = UUID.randomUUID();
        PlayerStateThrottleManager throttle = PlayerStateThrottleManager.getInstance();
        try {
            PlayerStateSyncService.onPlayerLoggedIn(new PlayerEvent.PlayerLoggedInEvent(player));
            throttle.markDirty(owner);
            throttle.markDirty(other);
            long currentTick = helper.getLevel().getServer().getTickCount() + 1000L;
            helper.assertTrue(throttle.shouldSync(owner, currentTick),
                    "the joining player's dirty state is pending before logout");
            helper.assertTrue(throttle.shouldSync(other, currentTick),
                    "the unrelated player's dirty state is pending before logout");

            PlayerStateSyncService.onPlayerLoggedOut(new PlayerEvent.PlayerLoggedOutEvent(player));

            helper.assertTrue(!throttle.shouldSync(owner, currentTick + 100L),
                    "logout clears the leaving player's throttle entry");
            helper.assertTrue(throttle.shouldSync(other, currentTick + 100L),
                    "logout leaves other players' throttle entries untouched");
            helper.succeed();
        } finally {
            throttle.remove(owner);
            throttle.remove(other);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }
}
