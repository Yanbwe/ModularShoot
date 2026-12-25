package org.yanbwe.modularshoot.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.attribute.PlayerAttributeSourceProvider;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.damage.DamageHandler;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginDefinitionProvider;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginValidator;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.shooting.ShootEffect;
import org.yanbwe.modularshoot.shooting.ShootPredicate;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookType;
import org.yanbwe.modularshoot.variant.VariantContributor;

/**
 * Internal service-provider interface behind {@link ModularShootAPI}.
 * Implementations live in the implementation source set and are discovered
 * through {@link java.util.ServiceLoader}; third-party code must call the
 * facade instead of this interface.
 */
public interface ApiRuntime {
    boolean isPlugin(ItemStack stack);
    boolean isPlugin(ItemStack stack, RegistryAccess access);
    Optional<ResourceLocation> resolvePluginId(ItemStack stack, RegistryAccess access);
    Optional<ResourceLocation> getPluginId(ItemStack stack);
    Optional<PluginData> getPluginData(ItemStack stack);
    List<PluginInstance> getInstalledPlugins(ItemStack gun);
    Map<ResourceLocation, Double> getExtraValueSums(ItemStack gun, RegistryAccess registryAccess);
    double getExtraValue(ItemStack gun, ResourceLocation key, RegistryAccess registryAccess);
    ApiResult<UninstallOutcome> uninstallPlugin(ItemStack gun, UUID instanceUuid, Player player, boolean force, boolean returnItems);
    ApiResult<UninstallOutcome> uninstallRandomPlugin(ItemStack gun, Player player, boolean force, boolean returnItems);
    ApiResult<List<UninstallItemResult>> uninstallPluginsByType(ItemStack gun, Player player, ResourceLocation pluginTypeId, boolean force, boolean returnItems);
    ApiResult<List<UninstallItemResult>> uninstallAllPlugins(ItemStack gun, Player player, boolean force, boolean returnItems);
    ApiResult<InstallOutcome> installPlugin(ItemStack gun, ItemStack pluginStack, Player player, @Nullable ResourceLocation preferredTypeId);
    ApiResult<Void> setPluginLocked(ItemStack gun, UUID instanceUuid, boolean locked, RegistryAccess registryAccess);
    boolean isPluginLocked(ItemStack gun, UUID instanceUuid);
    RegistrationHandle registerPluginValidator(PluginValidator validator);
    RegistrationHandle registerGun(ResourceLocation gunId, GunDefinition definition);
    RegistrationHandle registerGunDefinitionProvider(GunDefinitionProvider provider);
    RegistrationHandle registerPlayerAttributeSourceProvider(PlayerAttributeSourceProvider provider);
    RegistrationHandle registerPlugin(ResourceLocation pluginId, PluginDefinition definition);
    RegistrationHandle registerPluginDefinitionProvider(PluginDefinitionProvider provider);
    Optional<PluginView> getPluginDefinition(RegistryAccess registryAccess, ResourceLocation pluginId);
    Optional<PluginTypeDefinition> getPluginTypeDefinition(RegistryAccess registryAccess, ResourceLocation pluginTypeId);
    Map<ResourceLocation, Integer> getEffectiveSlots(ItemStack gun, RegistryAccess access);
    Optional<GunView> getGunDefinition(RegistryAccess registryAccess, ResourceLocation gunId);
    Optional<ShooterDefinition> getShooterDefinition(RegistryAccess registryAccess, ResourceLocation shooterId);
    RegistrationHandle registerShooter(ResourceLocation shooterId, ShooterDefinition definition);
    Optional<ResourceLocation> getGunId(ItemStack gun);
    Optional<GunDataView> getGunData(ItemStack gun);
    boolean isGun(ItemStack stack);
    boolean isGun(ItemStack stack, RegistryAccess access);
    /**
     * Binds a registered item to a gun definition. Must be called after the
     * item's {@code RegisterEvent} has completed. Passing air, an unregistered
     * item, or an unknown gun id throws {@link IllegalArgumentException}.
     * Unregistering the returned handle removes the binding.
     */
    RegistrationHandle registerGunItem(ItemLike item, ResourceLocation gunId);
    /**
     * Binds a registered item to a plugin definition. Must be called after the
     * item's {@code RegisterEvent} has completed. Passing air, an unregistered
     * item, or an unknown plugin id throws {@link IllegalArgumentException}.
     * Unregistering the returned handle removes the binding.
     */
    RegistrationHandle registerPluginItem(ItemLike item, ResourceLocation pluginId);
    Optional<ResourceLocation> resolveGunId(ItemStack stack, RegistryAccess access);
    Optional<AttributeMount> getAttributeMount(ItemStack gun, RegistryAccess access);
    @Nullable ItemStack resolveGunFromSnapshot(BulletSnapshot snapshot, @Nullable Level level);
    ApiResult<GunState> getState(ItemStack gun, Player player);
    /**
     * Returns the read-only client-synchronized state for the local player's
     * current main-hand gun, or empty when no matching snapshot is available.
     *
     * @see ModularShootAPI#getSyncedClientGunState(Player)
     */
    Optional<GunState> getSyncedClientGunState(Player player);
    PlayerStateView getPlayerState(Player player);
    RegistrationHandle registerShootPredicate(ShootPredicate predicate);
    RegistrationHandle registerShootEffect(ShootEffect effect);
    RegistrationHandle registerVariantContributor(VariantContributor contributor);
    <T extends TraitCallbacks.TraitCallback> RegistrationHandle registerTraitHook(ResourceLocation traitId, TraitHookType type, T callback);
    RegistrationHandle registerDamageHandler(DamageHandler handler);
    RegistrationHandle registerTooltipSection(TooltipSection section);
    BulletSnapshotBuilder createBulletSnapshot();
    ApiResult<BulletHandle> fireBullet(Level level, Vec3 position, Vec3 direction, BulletSnapshot snapshot, @Nullable UUID shooter);
    long getGunDataRevision(ItemStack gun);
    TraitView getTraits(ItemStack gun, RegistryAccess access);
    Optional<GunSoundsView> getGunSounds(ResourceLocation gunId, RegistryAccess access);
    double getAttributeValue(LivingEntity entity, ResourceLocation attributeId, RegistryAccess access);
    long getDefinitionGeneration();
    ApiResult<ItemStack> createGunStack(ResourceLocation gunId, RegistryAccess access);
    ApiResult<ItemStack> createPluginStack(ResourceLocation pluginId, RegistryAccess access);

    java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess);

    java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source);

    java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess);

    java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source);
}
