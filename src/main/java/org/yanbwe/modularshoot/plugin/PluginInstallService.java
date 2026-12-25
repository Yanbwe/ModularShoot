package org.yanbwe.modularshoot.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.event.PostPluginInstallEvent;
import org.yanbwe.modularshoot.plugin.event.PrePluginInstallEvent;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.util.GunRecognition;

/**
 * Installation pipeline that writes a plugin into a gun's data component.
 * Works on copies so the input stacks are never mutated. Failures are
 * reported with explicit {@link ApiErrorCode} values.
 */
public final class PluginInstallService {

    private PluginInstallService() {
    }

    public static ApiResult<InstallOutcome> installPlugin(
            ItemStack gun, ItemStack pluginStack, Player player, RegistryAccess registryAccess) {
        return installPlugin(gun, pluginStack, player, null, registryAccess);
    }

    public static ApiResult<InstallOutcome> installPlugin(
            ItemStack gun, ItemStack pluginStack, Player player,
            @Nullable ResourceLocation preferredTypeId, RegistryAccess registryAccess) {
        PluginData pluginData = pluginStack.get(ModularShootDataComponents.PLUGIN_DATA.get());
        ResourceLocation pluginId = (pluginData != null)
                ? pluginData.pluginId()
                : GunRecognition.resolvePluginId(pluginStack, registryAccess).orElse(null);
        if (pluginId == null) {
            return ApiResult.failure(ApiErrorCode.NOT_A_PLUGIN,
                    Component.translatable("modularshoot.install.error.not_plugin"));
        }
        if (!GunRecognition.isGun(gun, registryAccess)) {
            return ApiResult.failure(ApiErrorCode.NOT_A_GUN,
                    Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        ItemStack resultGun = gun.copy();
        ItemStack resultPlugin = pluginStack.copy();
        if (!player.level().isClientSide()) {
            GunRegistry.ensureGunData(resultGun, registryAccess);
        }
        if (!resultGun.has(ModularShootDataComponents.GUN_DATA.get())) {
            return ApiResult.failure(ApiErrorCode.MISSING_GUN_DATA,
                    Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        ApiResult<ResourceLocation> selection = validateAndSelect(
                resultGun, pluginId, preferredTypeId, player, registryAccess);
        if (selection.isFailure()) {
            return ApiResult.failure(selection.errorCode(), selection.messageOrNull());
        }
        InstallOutcome outcome = executeInstall(resultGun, resultPlugin, pluginId,
                selection.orElseThrow(), player, registryAccess);
        return ApiResult.success(outcome);
    }

    private static ApiResult<ResourceLocation> validateAndSelect(
            ItemStack gun, ResourceLocation pluginId, @Nullable ResourceLocation preferredTypeId,
            Player player, RegistryAccess registryAccess) {
        Optional<PluginDefinition> pluginDef = PluginRegistry.getPlugin(registryAccess, pluginId);
        if (pluginDef.isEmpty()) {
            return ApiResult.failure(ApiErrorCode.PLUGIN_NOT_FOUND,
                    Component.translatable("modularshoot.install.error.missing_definition"));
        }
        GunData gunData = gun.get(ModularShootDataComponents.GUN_DATA.get());
        if (gunData != null) {
            for (PluginInstance installed : gunData.installedPlugins()) {
                if (installed.pluginId().equals(pluginId)) {
                    return ApiResult.failure(ApiErrorCode.ALREADY_INSTALLED,
                            Component.translatable("modularshoot.install.error.already_installed"));
                }
            }
        }
        List<PluginMatchingService.TypeMatch> candidates =
                PluginMatchingService.getMatchingTypes(gun, pluginId, registryAccess);
        if (candidates.isEmpty()) {
            ApiErrorCode code = PluginMatchingService.hasTagMatchingType(gun, pluginId, registryAccess)
                    ? ApiErrorCode.SLOTS_FULL : ApiErrorCode.NO_MATCHING_TYPE;
            return ApiResult.failure(code, Component.translatable(slotErrorKey(code)));
        }
        Optional<ResourceLocation> selectedTypeId =
                PluginMatchingService.selectPluginType(candidates, preferredTypeId, randomFrom(player));
        if (selectedTypeId.isEmpty()) {
            return ApiResult.failure(ApiErrorCode.SLOTS_FULL,
                    Component.translatable(slotErrorKey(ApiErrorCode.SLOTS_FULL)));
        }
        ApiResult<Void> exclusiveResult =
                PluginValidationService.checkExclusiveGroup(gun, pluginDef.get(), registryAccess);
        if (exclusiveResult.isFailure()) {
            return ApiResult.failure(exclusiveResult.errorCode(), exclusiveResult.messageOrNull());
        }
        Optional<ApiResult<Void>> customResult =
                PluginValidationService.runCustomValidators(gun, pluginId, player, registryAccess);
        if (customResult.isPresent()) {
            ApiResult<Void> failure = customResult.get();
            return ApiResult.failure(failure.errorCode(), failure.messageOrNull());
        }
        PrePluginInstallEvent preEvent =
                new PrePluginInstallEvent(player, gun, pluginId, selectedTypeId.get());
        NeoForge.EVENT_BUS.post(preEvent);
        if (preEvent.isCanceled()) {
            Component reason = preEvent.getCancelReason() != null
                    ? preEvent.getCancelReason()
                    : Component.translatable("modularshoot.install.error.blocked");
            return ApiResult.failure(ApiErrorCode.CANCELLED, reason);
        }
        return ApiResult.success(selectedTypeId.get());
    }

    /**
     * Returns the translation key for a slot-selection failure: a gun that
     * has no slot type matching the plugin is told so, while a gun that does
     * have a matching type but no free slot reports full slots.
     *
     * @param code {@link ApiErrorCode#NO_MATCHING_TYPE} or {@link ApiErrorCode#SLOTS_FULL}
     * @return the translation key describing the failure
     */
    public static String slotErrorKey(ApiErrorCode code) {
        return code == ApiErrorCode.NO_MATCHING_TYPE
                ? "modularshoot.install.error.no_matching_type"
                : "modularshoot.install.error.slots_full";
    }

    private static InstallOutcome executeInstall(
            ItemStack gun, ItemStack pluginStack, ResourceLocation pluginId,
            ResourceLocation selectedTypeId, Player player, RegistryAccess registryAccess) {
        UUID instanceUuid = deriveInstanceUuid(player);
        PluginInstance instance = PluginInstance.create(pluginId, instanceUuid, selectedTypeId);
        GunData oldData = gun.get(ModularShootDataComponents.GUN_DATA.get());
        List<PluginInstance> newPlugins = new ArrayList<>(oldData.installedPlugins());
        newPlugins.add(instance);
        GunData newData = new GunData(
                oldData.gunId(),
                oldData.gunInstanceUuid(),
                List.copyOf(newPlugins),
                oldData.modifierVersion() + 1,
                oldData.state());
        gun.set(ModularShootDataComponents.GUN_DATA.get(), newData);
        pluginStack.shrink(1);
        AttributeModifierService.refreshModifiers(gun, registryAccess);
        NeoForge.EVENT_BUS.post(new PostPluginInstallEvent(player, gun, pluginId, instanceUuid));
        return new InstallOutcome(gun, pluginStack, pluginId, selectedTypeId);
    }

    private static Random randomFrom(Player player) {
        return new Random(player.getRandom().nextLong());
    }

    private static UUID deriveInstanceUuid(Player player) {
        return new UUID(player.getRandom().nextLong(), player.getRandom().nextLong());
    }
}
