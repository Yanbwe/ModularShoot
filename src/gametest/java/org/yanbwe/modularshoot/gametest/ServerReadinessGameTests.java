package org.yanbwe.modularshoot.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Minimal end-to-end GameTest proving that the gametest source set is loaded by the
 * GameTest server and that its tests and structure resources are discovered.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class ServerReadinessGameTests {

    @GameTest(template = "empty")
    public void serverIsReady(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        helper.assertTrue(server != null, "GameTest server should be available");
        helper.assertTrue(server.isRunning(), "GameTest server should be running");
        helper.succeed();
    }
}

