package org.yanbwe.modularshoot.gametest;

import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.network.ActionThrottle;

/**
 * WP-03 runtime smoke tests for network-side throttling of the action packet:
 * per-player, per-tick dedupe and the configured minimum interval.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class NetworkGameTests {

    @GameTest(template = "empty")
    public void actionThrottleDeduplicatesPerTickAndEnforcesMinInterval(GameTestHelper helper) {
        ActionThrottle throttle = ActionThrottle.getInstance();
        UUID playerId = UUID.randomUUID();
        UUID otherPlayer = UUID.randomUUID();
        try {
            helper.assertTrue(throttle.tryAccept(playerId, 100, 2) == ActionThrottle.Decision.ACCEPT,
                    "the first action of a tick is accepted");
            helper.assertTrue(throttle.tryAccept(playerId, 100, 2) == ActionThrottle.Decision.DUPLICATE_TICK,
                    "a second action in the same tick is a duplicate");
            helper.assertTrue(throttle.tryAccept(playerId, 101, 2) == ActionThrottle.Decision.TOO_SOON,
                    "the next tick is still inside the minimum interval");
            helper.assertTrue(throttle.tryAccept(playerId, 102, 2) == ActionThrottle.Decision.ACCEPT,
                    "after the minimum interval a new action is accepted");
            helper.assertTrue(throttle.tryAccept(otherPlayer, 100, 2) == ActionThrottle.Decision.ACCEPT,
                    "another player is tracked independently");
            Integer last = throttle.lastAcceptedTick(playerId);
            helper.assertTrue(last != null && last == 102, "the accepted tick is recorded, got " + last);
            throttle.clearPlayer(playerId);
            helper.assertTrue(throttle.lastAcceptedTick(playerId) == null, "clearing a player drops their state");
            helper.assertTrue(throttle.tryAccept(playerId, 103, 2) == ActionThrottle.Decision.ACCEPT,
                    "a cleared player can act again immediately");
        } finally {
            throttle.clearPlayer(playerId);
            throttle.clearPlayer(otherPlayer);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void configuredActionIntervalIsUsedByTheThrottle(GameTestHelper helper) {
        int configured = ModularShootCommonConfig.getActionMinIntervalTicks();
        helper.assertTrue(configured >= 1 && configured <= 20,
                "the loaded config must expose a sane action min interval, got " + configured);
        ActionThrottle throttle = ActionThrottle.getInstance();
        UUID playerId = UUID.randomUUID();
        try {
            helper.assertTrue(throttle.tryAccept(playerId, 500, configured) == ActionThrottle.Decision.ACCEPT,
                    "the first action at tick 500 is accepted");
            if (configured > 1) {
                helper.assertTrue(throttle.tryAccept(playerId, 500 + configured - 1, configured)
                                == ActionThrottle.Decision.TOO_SOON,
                        "one tick before the configured interval elapses the action is too soon");
            }
            helper.assertTrue(throttle.tryAccept(playerId, 500 + configured, configured)
                            == ActionThrottle.Decision.ACCEPT,
                    "once the configured interval elapsed the action is accepted again");
        } finally {
            throttle.clearPlayer(playerId);
        }
        helper.succeed();
    }
}
