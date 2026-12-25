package org.yanbwe.modularshoot.apiimpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.ApiRuntime;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.api.BulletSnapshot;
import org.yanbwe.modularshoot.api.BulletSnapshotBuilder;
import org.yanbwe.modularshoot.api.GunDataView;
import org.yanbwe.modularshoot.api.GunSoundsView;
import org.yanbwe.modularshoot.api.GunState;
import org.yanbwe.modularshoot.api.GunView;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.api.PlayerStateView;
import org.yanbwe.modularshoot.api.PluginView;
import org.yanbwe.modularshoot.api.TooltipSection;
import org.yanbwe.modularshoot.api.TraitView;
import org.yanbwe.modularshoot.api.UninstallItemResult;
import org.yanbwe.modularshoot.api.UninstallOutcome;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.attribute.PlayerAttributeSourceProvider;
import org.yanbwe.modularshoot.attribute.PlayerAttributeSourceRegistry;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.CreationCoordinator;
import org.yanbwe.modularshoot.client.tooltip.TooltipSectionRegistry;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.damage.DamageHandler;
import org.yanbwe.modularshoot.damage.DamageHandlerRegistry;
import org.yanbwe.modularshoot.damage.ModularShootDamageTypes;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.plugin.EffectiveSlotService;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginDefinitionProvider;
import org.yanbwe.modularshoot.plugin.PluginExtraValueService;
import org.yanbwe.modularshoot.plugin.PluginInstallService;
import org.yanbwe.modularshoot.plugin.PluginLockService;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeRegistry;
import org.yanbwe.modularshoot.plugin.PluginUninstallService;
import org.yanbwe.modularshoot.plugin.PluginValidationService;
import org.yanbwe.modularshoot.plugin.PluginValidator;
import org.yanbwe.modularshoot.plugin.TraitMergeService;
import org.yanbwe.modularshoot.plugin.UninstallResult;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBindingRegistry;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterRegistry;
import org.yanbwe.modularshoot.shooting.ShootEffect;
import org.yanbwe.modularshoot.shooting.ShootEffectRegistry;
import org.yanbwe.modularshoot.shooting.ShootPredicate;
import org.yanbwe.modularshoot.shooting.ShootPredicateRegistry;
import org.yanbwe.modularshoot.state.PlayerState;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookType;
import org.yanbwe.modularshoot.util.GunRecognition;
import org.yanbwe.modularshoot.util.GunResolver;
import org.yanbwe.modularshoot.variant.VariantContributor;
import org.yanbwe.modularshoot.variant.VariantContributorRegistry;

/**
 * Implementation of {@link ApiRuntime} backed by the ModularShoot registries
 * and services. Discovered through {@code META-INF/services}.
 */
public final class ApiRuntimeImpl implements ApiRuntime {
    private static volatile boolean installed;

    public ApiRuntimeImpl() {
    }

    /**
     * Injects the runtime into the public facade during mod construction.
     * Idempotent; tests and other entry points may also rely on the
     * {@code META-INF/services} discovery fallback.
     */
    public static void install() {
        if (installed) {
            return;
        }
        synchronized (ApiRuntimeImpl.class) {
            if (!installed) {
                org.yanbwe.modularshoot.api.ModularShootAPI.installRuntime(new ApiRuntimeImpl());
                installed = true;
            }
        }
    }

    @Override
    public boolean isPlugin(ItemStack stack) {
        return GunRecognition.isPlugin(stack);
    }

    @Override
    public boolean isPlugin(ItemStack stack, RegistryAccess access) {
        return GunRecognition.isPlugin(stack, access);
    }

    @Override
    public Optional<ResourceLocation> resolvePluginId(ItemStack stack, RegistryAccess access) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(access, "access");
        return GunRecognition.resolvePluginId(stack, access);
    }

    @Override
    public Optional<ResourceLocation> getPluginId(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        PluginData data = stack.get(ModularShootDataComponents.PLUGIN_DATA.get());
        return data == null ? Optional.empty() : Optional.of(data.pluginId());
    }

    @Override
    public Optional<PluginData> getPluginData(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        return Optional.ofNullable(stack.get(ModularShootDataComponents.PLUGIN_DATA.get()));
    }

    @Override
    public List<PluginInstance> getInstalledPlugins(ItemStack gun) {
        Objects.requireNonNull(gun, "gun");
        return List.copyOf(PluginUninstallService.getInstalledPlugins(gun));
    }

    @Override
    public Map<ResourceLocation, Double> getExtraValueSums(ItemStack gun, RegistryAccess registryAccess) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(registryAccess, "registryAccess");
        return Map.copyOf(PluginExtraValueService.aggregate(gun, registryAccess));
    }

    @Override
    public double getExtraValue(ItemStack gun, ResourceLocation key, RegistryAccess registryAccess) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(registryAccess, "registryAccess");
        return PluginExtraValueService.get(gun, key, registryAccess);
    }

    @Override
    public ApiResult<UninstallOutcome> uninstallPlugin(ItemStack gun, UUID instanceUuid, Player player,
            boolean force, boolean returnItems) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(instanceUuid, "instanceUuid");
        Objects.requireNonNull(player, "player");
        RegistryAccess access = player.level().registryAccess();
        ApiErrorCode precheck = uninstallPrecheck(gun, access);
        if (precheck != null) {
            return ApiResult.failure(precheck, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        return mapUninstall(PluginUninstallService.uninstallPlugin(
                gun, instanceUuid, player, force, returnItems, access));
    }

    @Override
    public ApiResult<UninstallOutcome> uninstallRandomPlugin(ItemStack gun, Player player,
            boolean force, boolean returnItems) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(player, "player");
        RegistryAccess access = player.level().registryAccess();
        ApiErrorCode precheck = uninstallPrecheck(gun, access);
        if (precheck != null) {
            return ApiResult.failure(precheck, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        return mapUninstall(PluginUninstallService.uninstallRandomPlugin(gun, player, force, returnItems, access));
    }

    @Override
    public ApiResult<List<UninstallItemResult>> uninstallPluginsByType(ItemStack gun, Player player,
            ResourceLocation pluginTypeId, boolean force, boolean returnItems) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(pluginTypeId, "pluginTypeId");
        RegistryAccess access = player.level().registryAccess();
        ApiErrorCode precheck = uninstallPrecheck(gun, access);
        if (precheck != null) {
            return ApiResult.failure(precheck, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        return mapBatch(PluginUninstallService.uninstallPluginsByType(
                gun, player, pluginTypeId, force, returnItems, access));
    }

    @Override
    public ApiResult<List<UninstallItemResult>> uninstallAllPlugins(ItemStack gun, Player player,
            boolean force, boolean returnItems) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(player, "player");
        RegistryAccess access = player.level().registryAccess();
        ApiErrorCode precheck = uninstallPrecheck(gun, access);
        if (precheck != null) {
            return ApiResult.failure(precheck, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        return mapBatch(PluginUninstallService.uninstallAllPlugins(gun, player, force, returnItems, access));
    }

    @Nullable
    private static ApiErrorCode uninstallPrecheck(ItemStack gun, RegistryAccess access) {
        if (!GunRecognition.isGun(gun, access)) {
            return ApiErrorCode.NOT_A_GUN;
        }
        if (!gun.has(ModularShootDataComponents.GUN_DATA.get())) {
            return ApiErrorCode.MISSING_GUN_DATA;
        }
        return null;
    }

    private static ApiResult<UninstallOutcome> mapUninstall(UninstallResult result) {
        if (result.success()) {
            return ApiResult.success(new UninstallOutcome(result.pluginId(), result.instanceUuid()));
        }
        return ApiResult.failure(mapReason(result.reason()), Component.translatable("modularshoot.uninstall.error." + result.reason().name().toLowerCase()));
    }

    private static ApiResult<List<UninstallItemResult>> mapBatch(List<UninstallResult> results) {
        List<UninstallItemResult> items = new ArrayList<>(results.size());
        for (UninstallResult result : results) {
            if (result.success()) {
                items.add(UninstallItemResult.success(
                        new UninstallOutcome(result.pluginId(), result.instanceUuid())));
            } else {
                items.add(UninstallItemResult.failure(mapReason(result.reason()),
                        Component.translatable("modularshoot.uninstall.error." + result.reason().name().toLowerCase())));
            }
        }
        return ApiResult.success(List.copyOf(items));
    }

    private static ApiErrorCode mapReason(UninstallResult.Reason reason) {
        return switch (reason) {
            case SUCCESS -> ApiErrorCode.INTERNAL_ERROR;
            case NOT_GUN_OR_NO_DATA -> ApiErrorCode.MISSING_GUN_DATA;
            case UUID_NOT_FOUND -> ApiErrorCode.INSTANCE_NOT_FOUND;
            case LOCKED -> ApiErrorCode.LOCKED;
            case CANCELED -> ApiErrorCode.CANCELLED;
            case WOULD_OVERFLOW -> ApiErrorCode.WOULD_OVERFLOW;
            case NO_CANDIDATE -> ApiErrorCode.NO_CANDIDATE;
        };
    }

    @Override
    public ApiResult<InstallOutcome> installPlugin(ItemStack gun, ItemStack pluginStack, Player player,
            @Nullable ResourceLocation preferredTypeId) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(pluginStack, "pluginStack");
        Objects.requireNonNull(player, "player");
        return PluginInstallService.installPlugin(gun, pluginStack, player, preferredTypeId, player.level().registryAccess());
    }

    @Override
    public ApiResult<Void> setPluginLocked(ItemStack gun, UUID instanceUuid, boolean locked, RegistryAccess registryAccess) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(instanceUuid, "instanceUuid");
        Objects.requireNonNull(registryAccess, "registryAccess");
        if (!GunRecognition.isGun(gun, registryAccess)) {
            return ApiResult.failure(ApiErrorCode.NOT_A_GUN, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        GunData data = gun.get(ModularShootDataComponents.GUN_DATA.get());
        if (data == null) {
            return ApiResult.failure(ApiErrorCode.MISSING_GUN_DATA, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        boolean found = data.installedPlugins().stream().anyMatch(p -> instanceUuid.equals(p.instanceUuid()));
        if (!found) {
            return ApiResult.failure(ApiErrorCode.INSTANCE_NOT_FOUND, Component.translatable("modularshoot.uninstall.error.uuid_not_found"));
        }
        if (PluginLockService.isPluginLocked(gun, instanceUuid) == locked) {
            return ApiResult.success();
        }
        try {
            PluginLockService.setPluginLocked(gun, instanceUuid, locked, registryAccess);
        } catch (RuntimeException ex) {
            org.yanbwe.modularshoot.ModularShoot.LOGGER.error(
                    "Failed to apply lock state {} to plugin instance {} on gun {}", locked, instanceUuid, gun, ex);
            return ApiResult.failure(ApiErrorCode.INTERNAL_ERROR,
                    Component.translatable("modularshoot.api.error.internal_error"));
        }
        if (PluginLockService.isPluginLocked(gun, instanceUuid) != locked) {
            org.yanbwe.modularshoot.ModularShoot.LOGGER.error(
                    "Lock state did not match the requested value {} for plugin instance {} on gun {}",
                    locked, instanceUuid, gun);
            return ApiResult.failure(ApiErrorCode.INTERNAL_ERROR,
                    Component.translatable("modularshoot.api.error.internal_error"));
        }
        return ApiResult.success();
    }

    @Override
    public boolean isPluginLocked(ItemStack gun, UUID instanceUuid) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(instanceUuid, "instanceUuid");
        return PluginLockService.isPluginLocked(gun, instanceUuid);
    }

    @Override
    public RegistrationHandle registerPluginValidator(PluginValidator validator) {
        Objects.requireNonNull(validator, "validator");
        return PluginValidationService.registerPluginValidator(validator);
    }

    @Override
    public RegistrationHandle registerGun(ResourceLocation gunId, GunDefinition definition) {
        Objects.requireNonNull(gunId, "gunId");
        Objects.requireNonNull(definition, "definition");
        return GunRegistry.registerGun(gunId, definition);
    }

    @Override
    public RegistrationHandle registerGunDefinitionProvider(GunDefinitionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return GunRegistry.registerGunDefinitionProvider(provider);
    }

    @Override
    public RegistrationHandle registerPlayerAttributeSourceProvider(PlayerAttributeSourceProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return PlayerAttributeSourceRegistry.register(provider);
    }

    @Override
    public RegistrationHandle registerPlugin(ResourceLocation pluginId, PluginDefinition definition) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(definition, "definition");
        return PluginRegistry.registerPlugin(pluginId, definition);
    }

    @Override
    public RegistrationHandle registerPluginDefinitionProvider(PluginDefinitionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return PluginRegistry.registerPluginDefinitionProvider(provider);
    }

    @Override
    public Optional<PluginView> getPluginDefinition(RegistryAccess registryAccess, ResourceLocation pluginId) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(pluginId, "pluginId");
        return PluginRegistry.getPluginDefinition(registryAccess, pluginId)
                .map(resolved -> new PluginView(resolved.id(), resolved.value(), resolved.source()));
    }

    @Override
    public Optional<PluginTypeDefinition> getPluginTypeDefinition(RegistryAccess registryAccess, ResourceLocation pluginTypeId) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(pluginTypeId, "pluginTypeId");
        return PluginTypeRegistry.getPluginType(registryAccess, pluginTypeId);
    }

    @Override
    public Map<ResourceLocation, Integer> getEffectiveSlots(ItemStack gun, RegistryAccess access) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(access, "access");
        return Map.copyOf(EffectiveSlotService.effectiveSlots(gun, access));
    }

    @Override
    public Optional<GunView> getGunDefinition(RegistryAccess registryAccess, ResourceLocation gunId) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(gunId, "gunId");
        return GunRegistry.getGunDefinition(registryAccess, gunId)
                .map(resolved -> new GunView(resolved.id(), resolved.value(), resolved.source()));
    }

    @Override
    public Optional<ShooterDefinition> getShooterDefinition(RegistryAccess registryAccess, ResourceLocation shooterId) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(shooterId, "shooterId");
        return ShooterRegistry.getShooter(registryAccess, shooterId);
    }

    @Override
    public RegistrationHandle registerShooter(ResourceLocation shooterId, ShooterDefinition definition) {
        Objects.requireNonNull(shooterId, "shooterId");
        Objects.requireNonNull(definition, "definition");
        return ShooterRegistry.registerShooter(shooterId, definition);
    }

    @Override
    public Optional<ResourceLocation> getGunId(ItemStack gun) {
        Objects.requireNonNull(gun, "gun");
        GunData gunData = gun.get(ModularShootDataComponents.GUN_DATA.get());
        return gunData == null ? Optional.empty() : Optional.ofNullable(gunData.gunId());
    }

    @Override
    public Optional<GunDataView> getGunData(ItemStack gun) {
        Objects.requireNonNull(gun, "gun");
        return Optional.<GunDataView>ofNullable(gun.get(ModularShootDataComponents.GUN_DATA.get()));
    }

    @Override
    public boolean isGun(ItemStack stack) {
        return GunRecognition.isGun(stack);
    }

    @Override
    public boolean isGun(ItemStack stack, RegistryAccess access) {
        return GunRecognition.isGun(stack, access);
    }

    @Override
    public RegistrationHandle registerGunItem(ItemLike item, ResourceLocation gunId) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(gunId, "gunId");
        ResourceLocation itemId = registeredItemId(item);
        if (!gunIdExists(gunId)) {
            throw new IllegalArgumentException("Unknown gun definition id: " + gunId);
        }
        return GunItemBindingRegistry.registerBinding(itemId, new GunItemBinding(itemId, gunId));
    }

    @Override
    public RegistrationHandle registerPluginItem(ItemLike item, ResourceLocation pluginId) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(pluginId, "pluginId");
        ResourceLocation itemId = registeredItemId(item);
        if (!pluginIdExists(pluginId)) {
            throw new IllegalArgumentException("Unknown plugin definition id: " + pluginId);
        }
        return PluginItemBindingRegistry.registerBinding(itemId, new PluginItemBinding(itemId, pluginId));
    }

    private static ResourceLocation registeredItemId(ItemLike item) {
        if (item.asItem() == Items.AIR) {
            throw new IllegalArgumentException("Cannot bind air");
        }
        return BuiltInRegistries.ITEM.getResourceKey(item.asItem())
                .orElseThrow(() -> new IllegalArgumentException("Item is not registered: " + item))
                .location();
    }

    private static boolean gunIdExists(ResourceLocation gunId) {
        if (GunRegistry.getJavaApiRegisteredGuns().containsKey(gunId)) {
            return true;
        }
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && GunRegistry.getAllGunIds(server.registryAccess()).contains(gunId);
    }

    private static boolean pluginIdExists(ResourceLocation pluginId) {
        if (PluginRegistry.getJavaApiRegisteredPlugins().containsKey(pluginId)) {
            return true;
        }
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && PluginRegistry.getAllPluginIds(server.registryAccess()).contains(pluginId);
    }

    @Override
    public Optional<ResourceLocation> resolveGunId(ItemStack stack, RegistryAccess access) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(access, "access");
        return GunRecognition.resolveGunId(stack, access);
    }

    @Override
    public Optional<AttributeMount> getAttributeMount(ItemStack gun, RegistryAccess access) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(access, "access");
        return resolveGunId(gun, access)
                .flatMap(gunId -> GunRegistry.getGun(access, gunId))
                .map(GunDefinition::attributeMount);
    }

    @Override
    public @Nullable ItemStack resolveGunFromSnapshot(BulletSnapshot snapshot, @Nullable Level level) {
        Objects.requireNonNull(snapshot, "snapshot");
        org.yanbwe.modularshoot.bullet.BulletSnapshot internal = asInternalSnapshot(snapshot);
        return internal == null ? null : GunResolver.resolveGunFromSnapshot(internal, level);
    }

    /**
     * Obtains an isolated runtime snapshot for a public snapshot or read-only
     * handle view. External implementations are accepted only when their
     * {@link BulletSnapshot#copy()} produces a runtime snapshot.
     */
    private static @Nullable org.yanbwe.modularshoot.bullet.BulletSnapshot asInternalSnapshot(BulletSnapshot snapshot) {
        if (snapshot instanceof org.yanbwe.modularshoot.bullet.BulletSnapshot main) {
            return main;
        }
        BulletSnapshot copied = snapshot.copy();
        return copied instanceof org.yanbwe.modularshoot.bullet.BulletSnapshot main ? main : null;
    }

    @Override
    public ApiResult<GunState> getState(ItemStack gun, Player player) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(player, "player");
        RegistryAccess access = player.registryAccess();
        if (!GunRecognition.isGun(gun, access)) {
            return ApiResult.failure(ApiErrorCode.NOT_A_GUN, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        if (gun.isEmpty()) {
            return ApiResult.failure(ApiErrorCode.READ_ONLY, Component.translatable("modularshoot.api.error.read_only"));
        }
        if (!gun.has(ModularShootDataComponents.GUN_DATA.get())) {
            GunRegistry.ensureGunData(gun, access);
        }
        if (!gun.has(ModularShootDataComponents.GUN_DATA.get())) {
            return ApiResult.failure(ApiErrorCode.MISSING_GUN_DATA, Component.translatable("modularshoot.install.error.no_gun_data"));
        }
        return ApiResult.success(org.yanbwe.modularshoot.state.GunState.of(gun, player));
    }

    @Override
    public Optional<GunState> getSyncedClientGunState(Player player) {
        Objects.requireNonNull(player, "player");
        if (!player.isLocalPlayer() || !player.level().isClientSide()) {
            return Optional.empty();
        }
        return ClientSyncedGunStateAccess.read(player);
    }

    @Override
    public PlayerStateView getPlayerState(Player player) {
        Objects.requireNonNull(player, "player");
        return PlayerState.of(player);
    }

    @Override
    public RegistrationHandle registerShootPredicate(ShootPredicate predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return ShootPredicateRegistry.register(predicate);
    }

    @Override
    public RegistrationHandle registerShootEffect(ShootEffect effect) {
        Objects.requireNonNull(effect, "effect");
        return ShootEffectRegistry.register(effect);
    }

    @Override
    public RegistrationHandle registerVariantContributor(VariantContributor contributor) {
        Objects.requireNonNull(contributor, "contributor");
        return VariantContributorRegistry.register(contributor);
    }

    @Override
    public <T extends TraitCallbacks.TraitCallback> RegistrationHandle registerTraitHook(
            ResourceLocation traitId, TraitHookType type, T callback) {
        Objects.requireNonNull(traitId, "traitId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(callback, "callback");
        return TraitHookRegistry.register(traitId, type, callback);
    }

    @Override
    public RegistrationHandle registerDamageHandler(DamageHandler handler) {
        Objects.requireNonNull(handler, "handler");
        return DamageHandlerRegistry.register(handler);
    }

    @Override
    public RegistrationHandle registerTooltipSection(TooltipSection section) {
        return TooltipSectionRegistry.register(section);
    }

    @Override
    public BulletSnapshotBuilder createBulletSnapshot() {
        return new org.yanbwe.modularshoot.bullet.BulletSnapshotBuilder();
    }

    @Override
    public ApiResult<BulletHandle> fireBullet(Level level, Vec3 position, Vec3 direction,
            BulletSnapshot snapshot, @Nullable UUID shooter) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(snapshot, "snapshot");
        org.yanbwe.modularshoot.bullet.BulletSnapshot source = asInternalSnapshot(snapshot);
        if (source == null) {
            return ApiResult.failure(ApiErrorCode.INVALID_ARGUMENT, Component.translatable("modularshoot.api.error.invalid_snapshot"));
        }
        if (source.getDamageType() == null) {
            source = source.copy();
            source.setDamageType(ModularShootDamageTypes.holderOrThrow(level.registryAccess()));
        }
        // BulletRecord takes the single defensive copy owned by the bullet.
        BulletRecord record = CreationCoordinator.INSTANCE.fireBullet(level, position, direction, source, shooter, null);
        if (record == null) {
            // The active-bullet budget (per-dimension or per-player limit) rejected the bullet.
            return ApiResult.failure(ApiErrorCode.WOULD_OVERFLOW,
                    Component.translatable("modularshoot.api.error.bullet_limit"));
        }
        return ApiResult.success(record);
    }

    @Override
    public long getGunDataRevision(ItemStack gun) {
        Objects.requireNonNull(gun, "gun");
        GunData data = gun.get(ModularShootDataComponents.GUN_DATA.get());
        return data == null ? 0L : data.revision();
    }

    @Override
    public TraitView getTraits(ItemStack gun, RegistryAccess access) {
        Objects.requireNonNull(gun, "gun");
        Objects.requireNonNull(access, "access");
        return new TraitView(TraitMergeService.computeTraits(gun, access));
    }

    @Override
    public Optional<GunSoundsView> getGunSounds(ResourceLocation gunId, RegistryAccess access) {
        Objects.requireNonNull(gunId, "gunId");
        Objects.requireNonNull(access, "access");
        return GunRegistry.getGun(access, gunId)
                .map(def -> new GunSoundsView(def.sounds(), def.soundRange().orElse(null)));
    }

    @Override
    public double getAttributeValue(LivingEntity entity, ResourceLocation attributeId, RegistryAccess access) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(attributeId, "attributeId");
        Objects.requireNonNull(access, "access");
        return AttributeResolver.readFinalValue(entity, attributeId, access);
    }

    @Override
    public long getDefinitionGeneration() {
        return DefinitionGeneration.current();
    }

    @Override
    public ApiResult<ItemStack> createGunStack(ResourceLocation gunId, RegistryAccess access) {
        Objects.requireNonNull(gunId, "gunId");
        Objects.requireNonNull(access, "access");
        if (GunRegistry.getGun(access, gunId).isEmpty()) {
            return ApiResult.failure(ApiErrorCode.GUN_NOT_FOUND, Component.translatable("modularshoot.api.error.gun_not_found", gunId.toString()));
        }
        ItemStack stack = GunRegistry.createGunStack(gunId, access);
        return stack.isEmpty()
                ? ApiResult.failure(ApiErrorCode.GUN_NOT_FOUND, Component.translatable("modularshoot.api.error.gun_not_found", gunId.toString()))
                : ApiResult.success(stack);
    }

    @Override
    public ApiResult<ItemStack> createPluginStack(ResourceLocation pluginId, RegistryAccess access) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(access, "access");
        if (PluginRegistry.getPlugin(access, pluginId).isEmpty()) {
            return ApiResult.failure(ApiErrorCode.PLUGIN_NOT_FOUND, Component.translatable("modularshoot.install.error.missing_definition"));
        }
        ItemStack stack = PluginRegistry.createPluginStack(pluginId);
        return stack.isEmpty()
                ? ApiResult.failure(ApiErrorCode.PLUGIN_NOT_FOUND, Component.translatable("modularshoot.install.error.missing_definition"))
                : ApiResult.success(stack);
    }

    @Override
    public java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        return java.util.Set.copyOf(GunRegistry.getAllGunIds(registryAccess));
    }

    @Override
    public java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(source, "source");
        return java.util.Set.copyOf(GunRegistry.getAllGunIds(registryAccess, source));
    }

    @Override
    public java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        return java.util.Set.copyOf(PluginRegistry.getAllPluginIds(registryAccess));
    }

    @Override
    public java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source) {
        Objects.requireNonNull(registryAccess, "registryAccess");
        Objects.requireNonNull(source, "source");
        return java.util.Set.copyOf(PluginRegistry.getAllPluginIds(registryAccess, source));
    }
}
