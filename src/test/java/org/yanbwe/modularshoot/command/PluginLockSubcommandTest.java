package org.yanbwe.modularshoot.command;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.support.LangFiles;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestPlugin;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises {@link PluginLockSubcommand#setLocked} through the real API: a
 * lock flips the instance flag, is idempotent in both directions, and unknown
 * instances or non-gun stacks fail without writing to the item.
 */
class PluginLockSubcommandTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.fromNamespaceAndPath("modularshoot", "wp06_lock_gun");
    private static final ResourceLocation TAG = ResourceLocation.fromNamespaceAndPath("modularshoot", "wp06_lock_tag");
    private static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("modularshoot", "wp06_lock_type");
    private static final ResourceLocation PLUGIN = ResourceLocation.fromNamespaceAndPath("modularshoot", "wp06_lock_plugin");

    private static TestRegistryAccess baseAccess() {
        TestRegistryAccess access = TestRegistryAccess.create();
        TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(), Map.of(TYPE, 1))).register(access);
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, TYPE,
                new PluginTypeDefinition(List.of(TAG), 10, Optional.empty(), Optional.empty()));
        PluginDefinition definition = new PluginDefinition(
                List.of(TAG), 10, ResourceLocation.fromNamespaceAndPath("modularshoot", "textures/plugin/wp06_lock"),
                TextureScaleMode.AUTO, List.of(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Map.of(), Optional.empty());
        TestPlugin.create(PLUGIN, definition).register(access);
        return access;
    }

    @Test
    void lockAndUnlockFlipTheInstanceFlagAndAreIdempotent() {
        TestRegistryAccess access = baseAccess();
        Player player = TestPlayer.create(access);
        ItemStack gun = TestGun.create(GUN_ID).stack();
        ApiResult<InstallOutcome> installed = ModularShootAPI.installPlugin(gun, TestPlugin.create(PLUGIN).stack(), player, null);
        assertTrue(installed.isSuccess(), installed::toString);
        gun = installed.orElseThrow().installedGun();
        UUID instance = ModularShootAPI.getInstalledPlugins(gun).get(0).instanceUuid();
        assertFalse(ModularShootAPI.isPluginLocked(gun, instance), "a fresh instance starts unlocked");

        ApiResult<Void> locked = PluginLockSubcommand.setLocked(gun, instance, true, access);
        assertTrue(locked.isSuccess(), locked::toString);
        assertTrue(ModularShootAPI.isPluginLocked(gun, instance));
        assertTrue(PluginLockSubcommand.setLocked(gun, instance, true, access).isSuccess(), "locking twice is idempotent");
        assertTrue(ModularShootAPI.isPluginLocked(gun, instance));

        ApiResult<Void> unlocked = PluginLockSubcommand.setLocked(gun, instance, false, access);
        assertTrue(unlocked.isSuccess(), unlocked::toString);
        assertFalse(ModularShootAPI.isPluginLocked(gun, instance));
        assertTrue(PluginLockSubcommand.setLocked(gun, instance, false, access).isSuccess(), "unlocking twice is idempotent");
        assertFalse(ModularShootAPI.isPluginLocked(gun, instance));
    }

    @Test
    void unknownInstanceAndNonGunFailWithoutTouchingTheItem() {
        TestRegistryAccess access = baseAccess();
        Player player = TestPlayer.create(access);
        ItemStack gun = TestGun.create(GUN_ID).stack();
        ApiResult<InstallOutcome> installed = ModularShootAPI.installPlugin(gun, TestPlugin.create(PLUGIN).stack(), player, null);
        assertTrue(installed.isSuccess(), installed::toString);
        gun = installed.orElseThrow().installedGun();
        UUID instance = ModularShootAPI.getInstalledPlugins(gun).get(0).instanceUuid();

        ApiResult<Void> unknown = PluginLockSubcommand.setLocked(gun, UUID.randomUUID(), true, access);
        assertTrue(unknown.isFailure());
        assertEquals(ApiErrorCode.INSTANCE_NOT_FOUND, unknown.errorCode());
        assertFalse(ModularShootAPI.isPluginLocked(gun, instance), "a failed lock must not change any instance");

        ItemStack apple = new ItemStack(Items.APPLE);
        ApiResult<Void> notAGun = PluginLockSubcommand.setLocked(apple, instance, true, access);
        assertTrue(notAGun.isFailure());
        assertEquals(ApiErrorCode.NOT_A_GUN, notAGun.errorCode());
        assertEquals(1, apple.getCount(), "the non-gun stack is left untouched");
        assertFalse(apple.has(org.yanbwe.modularshoot.component.ModularShootDataComponents.GUN_DATA.get()));
    }

    @Test
    void lockFeedbackKeysExistInBothLanguages() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (String key : List.of("modularshoot.command.lock.locked", "modularshoot.command.lock.unlocked")) {
            assertTrue(zh.containsKey(key), "zh_cn is missing " + key);
            assertTrue(en.containsKey(key), "en_us is missing " + key);
            assertTrue(zh.get(key).contains("%s"), "the message names the instance uuid: " + key);
            assertTrue(en.get(key).contains("%s"), "the message names the instance uuid: " + key);
        }
    }
}

