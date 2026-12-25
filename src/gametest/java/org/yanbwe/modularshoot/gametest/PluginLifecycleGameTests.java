package org.yanbwe.modularshoot.gametest;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.api.UninstallOutcome;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.item.ModularShootItems;

/**
 * WP-07A end-to-end GameTests for the public plugin lifecycle API on the real
 * server registries and bundled datapack definitions: type selection, slot
 * exhaustion, duplicate/mismatch/missing plugin codes, lock enforcement and
 * forced uninstall returning the plugin item to the player inventory.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class PluginLifecycleGameTests {

    private static final ResourceLocation BLOOD_SWORD = id("blood_sword");
    private static final ResourceLocation COMPOSITE_CANE = id("composite_cane");
    private static final ResourceLocation MELEE_TYPE = id("example_melee");
    private static final ResourceLocation METAL = id("fragment_metal");
    private static final ResourceLocation HUNTING = id("fragment_hunting");
    private static final ResourceLocation COMBAT = id("fragment_combat");
    private static final ResourceLocation ENTITY_PENETRATION = id("entity_penetration");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static void expectError(GameTestHelper helper, ApiErrorCode expected, ApiResult<?> result, String what) {
        helper.assertTrue(result.isFailure(), what + ": expected failure " + expected + " but got " + result);
        helper.assertTrue(result.errorCode() == expected,
                what + ": expected " + expected + " but got " + result.errorCode() + " (" + result.messageOrNull() + ")");
    }

    private static ItemStack gun(GameTestHelper helper, RegistryAccess access, ResourceLocation gunId) {
        ApiResult<ItemStack> created = ModularShootAPI.createGunStack(gunId, access);
        helper.assertTrue(created.isSuccess(), "createGunStack(" + gunId + ") must succeed: " + created);
        return created.orElseThrow();
    }

    private static ItemStack plugin(GameTestHelper helper, RegistryAccess access, ResourceLocation pluginId) {
        ApiResult<ItemStack> created = ModularShootAPI.createPluginStack(pluginId, access);
        helper.assertTrue(created.isSuccess(), "createPluginStack(" + pluginId + ") must succeed: " + created);
        return created.orElseThrow();
    }

    /** Counts the plugin-owned main-hand modifiers written onto a gun stack. */
    private static long pluginModifierCount(ItemStack gun) {
        ItemAttributeModifiers modifiers = gun.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) {
            return 0;
        }
        return modifiers.modifiers().stream()
                .filter(entry -> entry.modifier().id().getNamespace().equals("modularshoot"))
                .filter(entry -> entry.modifier().id().getPath().startsWith("plugin_"))
                .count();
    }

    /** Returns whether the stack carries the metal fragment's +1 penetration plugin modifier. */
    private static boolean hasMetalPenetrationModifier(ItemStack gun) {
        ItemAttributeModifiers modifiers = gun.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) {
            return false;
        }
        return modifiers.modifiers().stream().anyMatch(entry -> entry.modifier().id().getPath().startsWith("plugin_")
                && entry.modifier().amount() == 1.0
                && entry.modifier().operation() == AttributeModifier.Operation.ADD_VALUE);
    }

    /** Returns whether the player's mounted penetration attribute currently carries a plugin-owned modifier. */
    private static boolean playerHasPluginPenetrationModifier(ServerPlayer player, RegistryAccess access) {
        var holder = AttributeResolver.resolveBoundHolder(AttributeResolver.metaFor(access, ENTITY_PENETRATION));
        if (holder == null) {
            return false;
        }
        AttributeInstance instance = player.getAttribute(holder);
        if (instance == null) {
            return false;
        }
        return instance.getModifiers().stream()
                .anyMatch(modifier -> modifier.id().getNamespace().equals("modularshoot")
                        && modifier.id().getPath().startsWith("plugin_")
                        && modifier.amount() == 1.0);
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_plugin_install")
    @SuppressWarnings("removal")
    public void installSelectsMatchingTypesAndReportsDuplicateSlotAndMismatchCodes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        try {
            ItemStack originalGun = gun(helper, access, BLOOD_SWORD);
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(originalGun).isEmpty(), "fresh blood_sword has no plugins");
            ItemStack metalStack = plugin(helper, access, METAL);
            helper.assertTrue(metalStack.getCount() == 1, "fresh plugin stack has one item");

            ApiResult<InstallOutcome> first = ModularShootAPI.installPlugin(originalGun, metalStack, player, null);
            helper.assertTrue(first.isSuccess(), "fragment_metal matches blood_sword melee slots: " + first);
            InstallOutcome firstOutcome = first.orElseThrow();
            helper.assertTrue(METAL.equals(firstOutcome.pluginId()), "outcome reports the installed plugin id");
            helper.assertTrue(MELEE_TYPE.equals(firstOutcome.installedTypeId()),
                    "fragment_metal must be installed as example_melee, got " + firstOutcome.installedTypeId());
            helper.assertTrue(firstOutcome.installedGun().getCount() == 1, "installed gun keeps count 1");
            helper.assertTrue(firstOutcome.consumedPlugin().isEmpty(), "consumed plugin stack is shrunk to empty");
            helper.assertTrue(metalStack.getCount() == 1, "the caller's plugin stack is untouched (detached copy)");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(originalGun).isEmpty(),
                    "the caller's gun stack is untouched (detached copy)");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(firstOutcome.installedGun()).size() == 1,
                    "the returned gun carries exactly one installed plugin");

            expectError(helper, ApiErrorCode.ALREADY_INSTALLED,
                    ModularShootAPI.installPlugin(firstOutcome.installedGun(), metalStack, player, null),
                    "installing the same plugin id twice");

            ApiResult<InstallOutcome> second = ModularShootAPI.installPlugin(
                    firstOutcome.installedGun(), plugin(helper, access, HUNTING), player, null);
            helper.assertTrue(second.isSuccess(), "fragment_hunting fills the second melee slot: " + second);
            InstallOutcome secondOutcome = second.orElseThrow();
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(secondOutcome.installedGun()).size() == 2,
                    "two melee plugins are installed on the returned gun");

            expectError(helper, ApiErrorCode.SLOTS_FULL,
                    ModularShootAPI.installPlugin(secondOutcome.installedGun(), plugin(helper, access, COMBAT), player, null),
                    "third melee plugin on a two-melee-slot gun");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(secondOutcome.installedGun()).size() == 2,
                    "a rejected install leaves the gun data unchanged");

            ItemStack cane = gun(helper, access, COMPOSITE_CANE);
            expectError(helper, ApiErrorCode.NO_MATCHING_TYPE,
                    ModularShootAPI.installPlugin(cane, plugin(helper, access, METAL), player, null),
                    "melee plugin on a magic/support gun");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(cane).isEmpty(),
                    "a type-mismatched install must not mutate the gun");

            expectError(helper, ApiErrorCode.NOT_A_GUN,
                    ModularShootAPI.installPlugin(new ItemStack(Items.APPLE), plugin(helper, access, METAL), player, null),
                    "installing into a non-gun item");
            expectError(helper, ApiErrorCode.NOT_A_PLUGIN,
                    ModularShootAPI.installPlugin(cane, new ItemStack(Items.APPLE), player, null),
                    "installing a non-plugin item");

            ItemStack ghostPlugin = plugin(helper, access, METAL);
            ghostPlugin.set(ModularShootDataComponents.PLUGIN_DATA.get(),
                    new PluginData(id("gametest_missing_plugin")));
            expectError(helper, ApiErrorCode.PLUGIN_NOT_FOUND,
                    ModularShootAPI.installPlugin(cane, ghostPlugin, player, null),
                    "plugin component naming an unregistered definition");
            helper.succeed();
        } finally {
            server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_plugin_lock")
    @SuppressWarnings("removal")
    public void lockIsObservableByUninstallAndForcedUninstallReturnsItemMatchingGunData(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        try {
            ItemStack gun = gun(helper, access, BLOOD_SWORD);
            ApiResult<InstallOutcome> installed = ModularShootAPI.installPlugin(gun, plugin(helper, access, METAL), player, null);
            helper.assertTrue(installed.isSuccess(), "setup install must succeed: " + installed);
            ItemStack lockedGun = installed.orElseThrow().installedGun();
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(lockedGun).size() == 1, "setup leaves one installed plugin");
            UUID instance = ModularShootAPI.getInstalledPlugins(lockedGun).get(0).instanceUuid();
            UUID unknownInstance = UUID.randomUUID();

            expectError(helper, ApiErrorCode.NOT_A_GUN,
                    ModularShootAPI.setPluginLocked(new ItemStack(Items.APPLE), instance, true, access),
                    "locking a plugin on a non-gun stack");
            expectError(helper, ApiErrorCode.INSTANCE_NOT_FOUND,
                    ModularShootAPI.setPluginLocked(lockedGun, unknownInstance, true, access),
                    "locking an unknown plugin instance");
            expectError(helper, ApiErrorCode.INSTANCE_NOT_FOUND,
                    ModularShootAPI.uninstallPlugin(lockedGun, unknownInstance, player, false, false),
                    "uninstalling an unknown plugin instance");

            ApiResult<Void> lockResult = ModularShootAPI.setPluginLocked(lockedGun, instance, true, access);
            helper.assertTrue(lockResult.isSuccess(), "locking an installed plugin must succeed: " + lockResult);
            helper.assertTrue(ModularShootAPI.isPluginLocked(lockedGun, instance), "lock state is observable after success");
            expectError(helper, ApiErrorCode.LOCKED,
                    ModularShootAPI.uninstallPlugin(lockedGun, instance, player, false, false),
                    "normal uninstall of a locked plugin");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(lockedGun).size() == 1,
                    "a LOCKED uninstall keeps the plugin in gun data");
            helper.assertTrue(ModularShootAPI.isPluginLocked(lockedGun, instance), "the plugin stays locked");

            ApiResult<Void> unlockResult = ModularShootAPI.setPluginLocked(lockedGun, instance, false, access);
            helper.assertTrue(unlockResult.isSuccess(), "unlocking must succeed: " + unlockResult);
            helper.assertTrue(!ModularShootAPI.isPluginLocked(lockedGun, instance), "unlock state is observable");
            helper.assertTrue(ModularShootAPI.setPluginLocked(lockedGun, instance, true, access).isSuccess(),
                    "re-locking before the forced uninstall must succeed");

            ApiResult<UninstallOutcome> forced = ModularShootAPI.uninstallPlugin(lockedGun, instance, player, true, true);
            helper.assertTrue(forced.isSuccess(), "forced uninstall ignores the lock: " + forced);
            UninstallOutcome outcome = forced.orElseThrow();
            helper.assertTrue(METAL.equals(outcome.pluginId()), "outcome reports the removed plugin id");
            helper.assertTrue(instance.equals(outcome.instanceUuid()), "outcome reports the removed instance uuid");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(lockedGun).isEmpty(),
                    "forced uninstall removes the plugin from gun data");
            helper.assertTrue(!ModularShootAPI.isPluginLocked(lockedGun, instance), "lock state is gone with the plugin");

            ItemStack returned = ItemStack.EMPTY;
            int returnedCount = 0;
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                ItemStack stack = player.getInventory().getItem(slot);
                PluginData data = stack.get(ModularShootDataComponents.PLUGIN_DATA.get());
                if (data != null && outcome.pluginId().equals(data.pluginId())) {
                    returned = stack;
                    returnedCount += stack.getCount();
                }
            }
            helper.assertTrue(returnedCount == 1, "forced uninstall with returnItems must place one plugin item in the inventory, found " + returnedCount);
            helper.assertTrue(returned.is(ModularShootItems.PLUGIN_ITEM.get()), "the returned inventory item is the framework plugin item");
            helper.assertTrue(outcome.pluginId().equals(returned.get(ModularShootDataComponents.PLUGIN_DATA.get()).pluginId()),
                    "the returned item's plugin id matches the removed gun data entry");
            helper.succeed();
        } finally {
            server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_plugin_attribute_restore")
    @SuppressWarnings("removal")
    public void installedPluginChangesMountedAttributeAndUninstallRestoresBaseline(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ItemStack baseGun = gun(helper, access, BLOOD_SWORD);
        helper.assertTrue(pluginModifierCount(baseGun) == 0, "a fresh blood_sword carries no plugin modifiers");
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        player.setItemSlot(EquipmentSlot.MAINHAND, baseGun);
        AtomicBoolean closed = new AtomicBoolean();
        Runnable cleanup = () -> {
            if (closed.compareAndSet(false, true)) {
                server.getPlayerList().remove(player);
            }
        };
        helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
            double baseline = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
            helper.assertTrue(Math.abs(baseline - 2.0) < 1e-6,
                    "equipped blood_sword must mount its base entity_penetration 2.0, got " + baseline);
            helper.assertTrue(!playerHasPluginPenetrationModifier(player, access),
                    "the base gun alone must not mount any plugin-owned penetration modifier");

            ApiResult<InstallOutcome> installed = ModularShootAPI.installPlugin(baseGun, plugin(helper, access, METAL), player, null);
            helper.assertTrue(installed.isSuccess(), "installing fragment_metal on the held gun must succeed: " + installed);
            ItemStack withMetal = installed.orElseThrow().installedGun();
            helper.assertTrue(pluginModifierCount(withMetal) == 1,
                    "installed fragment_metal must add one plugin modifier to the gun stack, got " + pluginModifierCount(withMetal));
            helper.assertTrue(hasMetalPenetrationModifier(withMetal),
                    "installed fragment_metal must carry its +1 ADD_VALUE penetration modifier");
            helper.assertTrue(ModularShootAPI.getInstalledPlugins(withMetal).size() == 1,
                    "the installed gun carries exactly one plugin instance");
            UUID instance = ModularShootAPI.getInstalledPlugins(withMetal).get(0).instanceUuid();
            player.setItemSlot(EquipmentSlot.MAINHAND, withMetal);
            helper.assertTrue(player.getMainHandItem() == withMetal,
                    "the installed gun stack itself must be the player's held main-hand stack");

            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                double boosted = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
                helper.assertTrue(Math.abs(boosted - (baseline + 1.0)) < 1e-6,
                        "the installed metal fragment must raise the player's final entity_penetration from "
                                + baseline + " to " + (baseline + 1.0) + ", got " + boosted);
                helper.assertTrue(playerHasPluginPenetrationModifier(player, access),
                        "the player's penetration attribute must carry the installed plugin's +1 modifier");

                ApiResult<UninstallOutcome> removed = ModularShootAPI.uninstallPlugin(player.getMainHandItem(), instance, player, false, false);
                helper.assertTrue(removed.isSuccess(), "normal uninstall of the held gun's metal fragment must succeed: " + removed);
                helper.assertTrue(METAL.equals(removed.orElseThrow().pluginId()), "the uninstall outcome reports fragment_metal");
                helper.assertTrue(player.getMainHandItem() == withMetal,
                        "in-place uninstall must keep the same held stack instance without re-equipping it");
                helper.assertTrue(ModularShootAPI.getInstalledPlugins(withMetal).isEmpty(),
                        "uninstall removes the plugin instance from gun data");
                helper.assertTrue(pluginModifierCount(withMetal) == 0,
                        "uninstall removes the plugin modifier from the gun stack, remaining " + pluginModifierCount(withMetal));

                helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    double restored = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
                    helper.assertTrue(Math.abs(restored - baseline) < 1e-6,
                            "after in-place uninstall the player's final entity_penetration must return to the baseline "
                                    + baseline + ", got " + restored);
                    helper.assertTrue(!playerHasPluginPenetrationModifier(player, access),
                            "the player's penetration attribute must drop the plugin-owned modifier after uninstall");

                    ApiResult<InstallOutcome> reinstalled = ModularShootAPI.installPlugin(player.getMainHandItem(), plugin(helper, access, METAL), player, null);
                    helper.assertTrue(reinstalled.isSuccess(), "reinstalling fragment_metal for the forced-uninstall path must succeed: " + reinstalled);
                    ItemStack lockedGun = reinstalled.orElseThrow().installedGun();
                    helper.assertTrue(pluginModifierCount(lockedGun) == 1, "the reinstalled gun carries one plugin modifier");
                    helper.assertTrue(hasMetalPenetrationModifier(lockedGun), "the reinstalled gun carries the +1 penetration modifier");
                    UUID forcedInstance = ModularShootAPI.getInstalledPlugins(lockedGun).get(0).instanceUuid();
                    ApiResult<Void> locked = ModularShootAPI.setPluginLocked(lockedGun, forcedInstance, true, access);
                    helper.assertTrue(locked.isSuccess(), "locking the reinstalled fragment_metal must succeed: " + locked);
                    helper.assertTrue(ModularShootAPI.isPluginLocked(lockedGun, forcedInstance), "the reinstalled plugin is locked");
                    player.setItemSlot(EquipmentSlot.MAINHAND, lockedGun);
                    helper.assertTrue(player.getMainHandItem() == lockedGun,
                            "the locked gun stack itself must be the player's held main-hand stack");

                    helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                        double lockedBoosted = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
                        helper.assertTrue(Math.abs(lockedBoosted - (baseline + 1.0)) < 1e-6,
                                "the locked installed fragment_metal must mount the boosted final value "
                                        + (baseline + 1.0) + ", got " + lockedBoosted);
                        helper.assertTrue(playerHasPluginPenetrationModifier(player, access),
                                "the locked plugin's +1 modifier must be mounted on the player");

                        ApiResult<UninstallOutcome> blocked = ModularShootAPI.uninstallPlugin(player.getMainHandItem(), forcedInstance, player, false, false);
                        helper.assertTrue(blocked.isFailure() && blocked.errorCode() == ApiErrorCode.LOCKED,
                                "normal uninstall of the locked held plugin must fail with LOCKED: " + blocked);
                        helper.assertTrue(ModularShootAPI.getInstalledPlugins(lockedGun).size() == 1,
                                "the rejected locked uninstall must keep the plugin instance in gun data");
                        helper.assertTrue(pluginModifierCount(lockedGun) == 1,
                                "the rejected locked uninstall must keep the gun stack's plugin modifier");

                        helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                            double stillBoosted = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
                            helper.assertTrue(Math.abs(stillBoosted - (baseline + 1.0)) < 1e-6,
                                    "after the rejected locked uninstall the final entity_penetration must stay "
                                            + (baseline + 1.0) + ", got " + stillBoosted);
                            helper.assertTrue(playerHasPluginPenetrationModifier(player, access),
                                    "after the rejected locked uninstall the player must keep the plugin modifier");

                            ApiResult<UninstallOutcome> forced = ModularShootAPI.uninstallPlugin(player.getMainHandItem(), forcedInstance, player, true, false);
                            helper.assertTrue(forced.isSuccess(), "forced uninstall of the locked held plugin must succeed: " + forced);
                            helper.assertTrue(METAL.equals(forced.orElseThrow().pluginId()), "the forced uninstall outcome reports fragment_metal");
                            helper.assertTrue(player.getMainHandItem() == lockedGun,
                                    "in-place forced uninstall must keep the same held stack instance without re-equipping it");
                            helper.assertTrue(ModularShootAPI.getInstalledPlugins(lockedGun).isEmpty(),
                                    "forced uninstall removes the plugin instance from gun data");
                            helper.assertTrue(!ModularShootAPI.isPluginLocked(lockedGun, forcedInstance), "forced uninstall removes the lock entry");
                            helper.assertTrue(pluginModifierCount(lockedGun) == 0,
                                    "forced uninstall removes the plugin modifier from the gun stack, remaining " + pluginModifierCount(lockedGun));

                            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                                double forcedRestored = AttributeResolver.readFinalValue(player, ENTITY_PENETRATION, access);
                                helper.assertTrue(Math.abs(forcedRestored - baseline) < 1e-6,
                                        "after in-place forced uninstall the player's final entity_penetration must return to the baseline "
                                                + baseline + ", got " + forcedRestored);
                                helper.assertTrue(!playerHasPluginPenetrationModifier(player, access),
                                        "the player's penetration attribute must drop the plugin-owned modifier after forced uninstall");
                                cleanup.run();
                                helper.succeed();
                            }));
                        }));
                    }));
                }));
            }));
        }));
    }
}
