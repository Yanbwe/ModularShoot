package org.yanbwe.modularshoot.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.item.PluginItem;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.api.UninstallItemResult;
import org.yanbwe.modularshoot.api.UninstallOutcome;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestPlugin;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the uninstall subcommand helpers against the real API: locked
 * plugins survive non-forced removal, removed plugins are returned to the
 * player, and batch reports list every removed plugin and every failure
 * reason.
 */
class PluginUninstallSubcommandTest {

    private static final ResourceLocation GUN_ID = id("wp06_uninstall_gun");
    private static final ResourceLocation COMBAT_TAG = id("wp06_combat_tag");
    private static final ResourceLocation COMBAT_TYPE = id("wp06_combat_type");
    private static final ResourceLocation PLUGIN_A = id("wp06_plugin_a");
    private static final ResourceLocation PLUGIN_B = id("wp06_plugin_b");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }


    private static TestRegistryAccess baseAccess(int combatSlots) {
        TestRegistryAccess access = TestRegistryAccess.create();
        TestRegistryAccess.ensureFrameworkItemsRegistered();
        TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(), Map.of(COMBAT_TYPE, combatSlots))).register(access);
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, COMBAT_TYPE,
                new PluginTypeDefinition(List.of(COMBAT_TAG), 10, Optional.empty(), Optional.empty()));
        return access;
    }

    private static void registerPlugin(TestRegistryAccess access, ResourceLocation pluginId, int priority) {
        PluginDefinition definition = new PluginDefinition(
                List.of(COMBAT_TAG), priority, id("textures/plugin/wp06"), TextureScaleMode.AUTO,
                List.of(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Map.of(), Optional.empty());
        TestPlugin.create(pluginId, definition).register(access);
    }

    private static ItemStack install(ItemStack gun, ResourceLocation pluginId, Player player) {
        ApiResult<InstallOutcome> result = ModularShootAPI.installPlugin(gun, TestPlugin.create(pluginId).stack(), player, null);
        assertTrue(result.isSuccess(), () -> "install of " + pluginId + " failed: " + result);
        return result.orElseThrow().installedGun();
    }

    private static String keyOf(Component component) {
        assertInstanceOf(TranslatableContents.class, component.getContents(),
                () -> "expected a translatable component but got: " + component);
        return ((TranslatableContents) component.getContents()).getKey();
    }

    private static Object[] argsOf(Component component) {
        return ((TranslatableContents) component.getContents()).getArgs();
    }

    private static List<String> literalSiblings(Component component) {
        List<String> out = new ArrayList<>();
        component.getSiblings().forEach(sibling -> out.add(sibling.getString()));
        return out;
    }

    @Test
    void singleUninstallRemovesTheInstanceAndReturnsThePluginItem() {
        TestRegistryAccess access = baseAccess(2);
        registerPlugin(access, PLUGIN_A, 10);
        Player player = TestPlayer.create(access);
        ItemStack gun = install(TestGun.create(GUN_ID).stack(), PLUGIN_A, player);
        UUID instance = ModularShootAPI.getInstalledPlugins(gun).get(0).instanceUuid();

        ApiResult<UninstallOutcome> result = PluginUninstallSubcommand.uninstallByUuid(gun, player, instance);
        assertTrue(result.isSuccess(), result::toString);
        assertEquals(PLUGIN_A, result.orElseThrow().pluginId());
        assertEquals(instance, result.orElseThrow().instanceUuid());
        assertTrue(ModularShootAPI.getInstalledPlugins(gun).isEmpty(), "the removed instance is gone from the gun");
        boolean returned = false;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (ModularShootAPI.getPluginId(stack).map(PLUGIN_A::equals).orElse(false)) {
                returned = true;
            }
        }
        assertTrue(returned, "the uninstalled plugin item must be returned to the player's inventory");

        Component feedback = PluginUninstallSubcommand.singleSuccess(PLUGIN_A);
        assertEquals("modularshoot.command.uninstall.success", keyOf(feedback));
        assertEquals(PLUGIN_A.toString(), argsOf(feedback)[0]);
    }

    @Test
    void lockedPluginsSurviveSingleRandomAndBatchUninstall() {
        TestRegistryAccess access = baseAccess(2);
        registerPlugin(access, PLUGIN_A, 10);
        registerPlugin(access, PLUGIN_B, 11);
        Player player = TestPlayer.create(access);
        ItemStack gun = install(TestGun.create(GUN_ID).stack(), PLUGIN_A, player);
        gun = install(gun, PLUGIN_B, player);
        List<UUID> instances = new ArrayList<>();
        ModularShootAPI.getInstalledPlugins(gun).forEach(p -> instances.add(p.instanceUuid()));
        assertEquals(2, instances.size());
        UUID lockedInstance = null;
        UUID freeInstance = null;
        for (var instance : ModularShootAPI.getInstalledPlugins(gun)) {
            if (instance.pluginId().equals(PLUGIN_A)) {
                lockedInstance = instance.instanceUuid();
            } else {
                freeInstance = instance.instanceUuid();
            }
        }
        assertNotNull(lockedInstance);
        assertNotNull(freeInstance);
        assertTrue(PluginLockSubcommand.setLocked(gun, lockedInstance, true, access).isSuccess());
        assertTrue(ModularShootAPI.isPluginLocked(gun, lockedInstance));

        ApiResult<UninstallOutcome> single = PluginUninstallSubcommand.uninstallByUuid(gun, player, lockedInstance);
        assertTrue(single.isFailure());
        assertEquals(ApiErrorCode.LOCKED, single.errorCode());
        assertEquals(2, ModularShootAPI.getInstalledPlugins(gun).size(), "a locked plugin is never removed");

        ApiResult<List<UninstallItemResult>> all = PluginUninstallSubcommand.uninstallAll(gun, player);
        assertTrue(all.isSuccess(), all::toString);
        List<UninstallItemResult> items = all.orElseThrow();
        assertEquals(2, items.size(), "the batch reports both the locked plugin and the removed one");
        long failures = items.stream().filter(item -> !item.success()).count();
        long removed = items.stream().filter(UninstallItemResult::success).count();
        assertEquals(1, failures);
        assertEquals(1, removed);
        UninstallItemResult failure = items.stream().filter(item -> !item.success()).findFirst().orElseThrow();
        assertEquals(ApiErrorCode.LOCKED, failure.errorCode());
        assertEquals(PLUGIN_A, ModularShootAPI.getInstalledPlugins(gun).get(0).pluginId());
        assertEquals(1, ModularShootAPI.getInstalledPlugins(gun).size());

        Component partial = PluginUninstallSubcommand.batchReport(items);
        assertEquals("modularshoot.command.uninstall.batch_partial", keyOf(partial));
        Object[] args = argsOf(partial);
        assertEquals(1, args[0], "one plugin was removed");
        assertEquals(PLUGIN_B.toString(), args[1], "the removed plugin id is listed");
        assertEquals(1, args[2], "one plugin failed");
        assertEquals(2, partial.getSiblings().size(), "each failure adds a bullet and its reason");
        assertEquals("\n  • ", partial.getSiblings().get(0).getString());
        assertEquals("modularshoot.uninstall.error.locked", keyOf(partial.getSiblings().get(1)));

        ApiResult<UninstallOutcome> random = PluginUninstallSubcommand.uninstallRandom(gun, player);
        assertTrue(random.isFailure(), "the only remaining plugin is locked");
        assertEquals(ApiErrorCode.NO_CANDIDATE, random.errorCode());
        assertEquals(1, ModularShootAPI.getInstalledPlugins(gun).size());

        assertTrue(PluginLockSubcommand.setLocked(gun, lockedInstance, false, access).isSuccess());
        ApiResult<List<UninstallItemResult>> byType = PluginUninstallSubcommand.uninstallByType(gun, player, COMBAT_TYPE);
        assertTrue(byType.isSuccess(), byType::toString);
        assertEquals(1, byType.orElseThrow().size());
        assertTrue(byType.orElseThrow().get(0).success(), "after unlocking the plugin can be removed by type");
        assertEquals(PLUGIN_A, byType.orElseThrow().get(0).outcome().pluginId());
        assertTrue(ModularShootAPI.getInstalledPlugins(gun).isEmpty());
        Component success = PluginUninstallSubcommand.batchReport(byType.orElseThrow());
        assertEquals("modularshoot.command.uninstall.batch_success", keyOf(success));
        assertEquals(1, argsOf(success)[0]);
        assertEquals(PLUGIN_A.toString(), argsOf(success)[1]);
    }

    @Test
    void emptyAndNonGunBatchesReportPlainLanguageFailures() {
        TestRegistryAccess access = baseAccess(1);
        registerPlugin(access, PLUGIN_A, 10);
        Player player = TestPlayer.create(access);
        ItemStack gun = TestGun.create(GUN_ID).stack();

        ApiResult<List<UninstallItemResult>> empty = PluginUninstallSubcommand.uninstallAll(gun, player);
        assertTrue(empty.isSuccess(), "a gun without plugins is an empty successful batch");
        assertTrue(empty.orElseThrow().isEmpty());
        assertEquals("modularshoot.command.uninstall.nothing", keyOf(PluginUninstallSubcommand.batchReport(empty.orElseThrow())));

        ApiResult<List<UninstallItemResult>> notAGun = PluginUninstallSubcommand.uninstallAll(new ItemStack(Items.APPLE), player);
        assertTrue(notAGun.isFailure());
        assertEquals(ApiErrorCode.NOT_A_GUN, notAGun.errorCode());
        assertNotNull(CommandFeedback.error(notAGun.errorCode(), notAGun.messageOrNull()));

        ApiResult<UninstallOutcome> missing = PluginUninstallSubcommand.uninstallByUuid(gun, player, UUID.randomUUID());
        assertTrue(missing.isFailure());
        assertEquals(ApiErrorCode.INSTANCE_NOT_FOUND, missing.errorCode());
        assertEquals("modularshoot.uninstall.error.uuid_not_found", keyOf(CommandFeedback.error(missing.errorCode(), null)));
    }

    @Test
    void batchReportListsEveryRemovedPluginAndEveryFailureReason() {
        UninstallItemResult okA = UninstallItemResult.success(new UninstallOutcome(id("a"), UUID.randomUUID()));
        UninstallItemResult okB = UninstallItemResult.success(new UninstallOutcome(id("b"), UUID.randomUUID()));
        Component success = PluginUninstallSubcommand.batchReport(List.of(okA, okB));
        assertEquals("modularshoot.command.uninstall.batch_success", keyOf(success));
        assertEquals(2, argsOf(success)[0]);
        assertEquals("modularshoot:a, modularshoot:b", argsOf(success)[1]);
        assertTrue(success.getSiblings().isEmpty());

        UninstallItemResult locked = UninstallItemResult.failure(ApiErrorCode.LOCKED, Component.literal("instance is locked"));
        UninstallItemResult overflow = UninstallItemResult.failure(ApiErrorCode.WOULD_OVERFLOW, Component.literal("inventory full"));
        Component failed = PluginUninstallSubcommand.batchReport(List.of(locked, overflow));
        assertEquals("modularshoot.command.uninstall.batch_failed", keyOf(failed));
        assertEquals(2, argsOf(failed)[0]);
        List<String> siblings = literalSiblings(failed);
        assertEquals(List.of("\n  • ", "instance is locked", "\n  • ", "inventory full"), siblings);

        UninstallItemResult okC = UninstallItemResult.success(new UninstallOutcome(id("c"), UUID.randomUUID()));
        Component mixed = PluginUninstallSubcommand.batchReport(List.of(locked, okC));
        assertEquals("modularshoot.command.uninstall.batch_partial", keyOf(mixed));
        assertEquals(1, argsOf(mixed)[0]);
        assertEquals("modularshoot:c", argsOf(mixed)[1]);
        assertEquals(1, argsOf(mixed)[2]);
        assertEquals(List.of("\n  • ", "instance is locked"), literalSiblings(mixed));

        Component nothing = PluginUninstallSubcommand.batchReport(List.of());
        assertEquals("modularshoot.command.uninstall.nothing", keyOf(nothing));
        assertFalse(nothing.getSiblings().size() > 0);
    }
}

