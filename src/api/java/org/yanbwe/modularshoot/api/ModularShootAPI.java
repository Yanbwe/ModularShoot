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
 * Public API facade for ModularShoot. All methods are static and delegate to
 * the implementation installed by the ModularShoot mod or discovered via
 * {@link java.util.ServiceLoader}.
 *
 * <p>The framework declares ten dynamic datapack registries: {@code guns},
 * {@code plugins}, {@code plugin_types}, {@code traits}, {@code states},
 * {@code attribute_meta}, {@code variants}, {@code gun_items},
 * {@code plugin_items} and {@code shooters}. Java API definitions take
 * precedence over provider snapshots and datapack entries; within one source
 * the later registration wins. Conflicts are reported as diagnostics.</p>
 *
 * <p>Operations that can fail for runtime reasons return {@link ApiResult}
 * instead of throwing or returning {@code null}: plugin installation and
 * uninstallation, lock changes, typed state writes, gun/plugin stack creation
 * and bullet firing. {@link #getState} always returns a non-null result: a
 * success carrying the state view, or a failure when the stack is not a gun
 * or has no usable gun data. Missing definitions and lookup queries use
 * {@link Optional}. Programming errors such as passing {@code null} for a
 * required argument may still throw.</p>
 *
 * <p>Collection-returning queries expose unmodifiable snapshots, not live
 * views. {@link BulletSnapshot} is a read-only contract: its collection
 * getters return unmodifiable views, the firing engine copies the caller's
 * snapshot at registration and exposes a read-only view through
 * {@link BulletHandle#getSnapshot()}, and callers build snapshots through
 * {@link #createBulletSnapshot()}. Changing the caller's snapshot or builder
 * after firing never affects an in-flight bullet.</p>
 */
public final class ModularShootAPI {
    private static volatile ApiRuntime runtime;

    private ModularShootAPI() {
    }

    /**
     * Installs the implementation runtime. Intended for the ModularShoot mod
     * bootstrap and tests only; third-party mods must not call this.
     */
    public static void installRuntime(ApiRuntime newRuntime) {
        runtime = java.util.Objects.requireNonNull(newRuntime, "runtime");
    }

    private static ApiRuntime runtime() {
        ApiRuntime current = runtime;
        if (current != null) {
            return current;
        }
        synchronized (ModularShootAPI.class) {
            current = runtime;
            if (current == null) {
                current = java.util.ServiceLoader.load(ApiRuntime.class, ModularShootAPI.class.getClassLoader())
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("ModularShoot API runtime is not installed"));
                runtime = current;
            }
            return current;
        }
    }

    public static boolean isPlugin(ItemStack stack) {
        return runtime().isPlugin(stack);
    }

    public static boolean isPlugin(ItemStack stack, RegistryAccess access) {
        return runtime().isPlugin(stack, access);
    }

    public static Optional<ResourceLocation> resolvePluginId(ItemStack stack, RegistryAccess access) {
        return runtime().resolvePluginId(stack, access);
    }

    public static Optional<ResourceLocation> getPluginId(ItemStack stack) {
        return runtime().getPluginId(stack);
    }

    public static Optional<PluginData> getPluginData(ItemStack stack) {
        return runtime().getPluginData(stack);
    }

    public static List<PluginInstance> getInstalledPlugins(ItemStack gun) {
        return runtime().getInstalledPlugins(gun);
    }

    public static Map<ResourceLocation, Double> getExtraValueSums(ItemStack gun, RegistryAccess registryAccess) {
        return runtime().getExtraValueSums(gun, registryAccess);
    }

    public static double getExtraValue(ItemStack gun, ResourceLocation key, RegistryAccess registryAccess) {
        return runtime().getExtraValue(gun, key, registryAccess);
    }

    public static ApiResult<UninstallOutcome> uninstallPlugin(ItemStack gun, UUID instanceUuid, Player player, boolean force, boolean returnItems) {
        return runtime().uninstallPlugin(gun, instanceUuid, player, force, returnItems);
    }

    public static ApiResult<UninstallOutcome> uninstallRandomPlugin(ItemStack gun, Player player, boolean force, boolean returnItems) {
        return runtime().uninstallRandomPlugin(gun, player, force, returnItems);
    }

    /**
     * Uninstalls every installed plugin of the given type.
     *
     * <p>A successful outer result means the gun passed prechecks and every
     * candidate was evaluated; the returned list has one entry per candidate
     * in evaluation order. Each entry is either a success carrying an
     * {@link UninstallOutcome} or a failure carrying its own
     * {@link ApiErrorCode} and message. A failed entry does not stop later
     * candidates and does not discard earlier successful removals. An empty
     * list means no candidate matched. Outer failures are limited to
     * {@link ApiErrorCode#NOT_A_GUN} and
     * {@link ApiErrorCode#MISSING_GUN_DATA}.</p>
     */
    public static ApiResult<List<UninstallItemResult>> uninstallPluginsByType(ItemStack gun, Player player, ResourceLocation pluginTypeId, boolean force, boolean returnItems) {
        return runtime().uninstallPluginsByType(gun, player, pluginTypeId, force, returnItems);
    }

    /**
     * Uninstalls all installed plugins.
     *
     * <p>Uses the same per-item result contract as
     * {@link #uninstallPluginsByType}: the outer result reports whether the
     * gun passed prechecks, and every candidate has its own success outcome
     * or failure code/message in the returned list. Successful removals are
     * preserved even when another candidate fails.</p>
     */
    public static ApiResult<List<UninstallItemResult>> uninstallAllPlugins(ItemStack gun, Player player, boolean force, boolean returnItems) {
        return runtime().uninstallAllPlugins(gun, player, force, returnItems);
    }

    public static ApiResult<InstallOutcome> installPlugin(ItemStack gun, ItemStack pluginStack, Player player, @Nullable ResourceLocation preferredTypeId) {
        return runtime().installPlugin(gun, pluginStack, player, preferredTypeId);
    }

    /**
     * Sets the lock state of one installed plugin instance.
     *
     * <p>Setting the state already in effect is an idempotent success and
     * does not rewrite the stack. The operation is verified against the
     * persisted lock state before success is returned; an unreadable or
     * unchanged result is reported as {@link ApiErrorCode#INTERNAL_ERROR}.
     * Other failures are {@link ApiErrorCode#NOT_A_GUN},
     * {@link ApiErrorCode#MISSING_GUN_DATA} or
     * {@link ApiErrorCode#INSTANCE_NOT_FOUND}.</p>
     */
    public static ApiResult<Void> setPluginLocked(ItemStack gun, UUID instanceUuid, boolean locked, RegistryAccess registryAccess) {
        return runtime().setPluginLocked(gun, instanceUuid, locked, registryAccess);
    }

    public static boolean isPluginLocked(ItemStack gun, UUID instanceUuid) {
        return runtime().isPluginLocked(gun, instanceUuid);
    }

    public static RegistrationHandle registerPluginValidator(PluginValidator validator) {
        return runtime().registerPluginValidator(validator);
    }

    public static RegistrationHandle registerGun(ResourceLocation gunId, GunDefinition definition) {
        return runtime().registerGun(gunId, definition);
    }

    public static RegistrationHandle registerGunDefinitionProvider(GunDefinitionProvider provider) {
        return runtime().registerGunDefinitionProvider(provider);
    }

    public static RegistrationHandle registerPlayerAttributeSourceProvider(PlayerAttributeSourceProvider provider) {
        return runtime().registerPlayerAttributeSourceProvider(provider);
    }

    public static RegistrationHandle registerPlugin(ResourceLocation pluginId, PluginDefinition definition) {
        return runtime().registerPlugin(pluginId, definition);
    }

    public static RegistrationHandle registerPluginDefinitionProvider(PluginDefinitionProvider provider) {
        return runtime().registerPluginDefinitionProvider(provider);
    }

    public static Optional<PluginView> getPluginDefinition(RegistryAccess registryAccess, ResourceLocation pluginId) {
        return runtime().getPluginDefinition(registryAccess, pluginId);
    }

    public static Optional<PluginTypeDefinition> getPluginTypeDefinition(RegistryAccess registryAccess, ResourceLocation pluginTypeId) {
        return runtime().getPluginTypeDefinition(registryAccess, pluginTypeId);
    }

    public static Map<ResourceLocation, Integer> getEffectiveSlots(ItemStack gun, RegistryAccess access) {
        return runtime().getEffectiveSlots(gun, access);
    }

    public static Optional<GunView> getGunDefinition(RegistryAccess registryAccess, ResourceLocation gunId) {
        return runtime().getGunDefinition(registryAccess, gunId);
    }

    public static Optional<ShooterDefinition> getShooterDefinition(RegistryAccess registryAccess, ResourceLocation shooterId) {
        return runtime().getShooterDefinition(registryAccess, shooterId);
    }

    public static RegistrationHandle registerShooter(ResourceLocation shooterId, ShooterDefinition definition) {
        return runtime().registerShooter(shooterId, definition);
    }

    public static Optional<ResourceLocation> getGunId(ItemStack gun) {
        return runtime().getGunId(gun);
    }

    public static Optional<GunDataView> getGunData(ItemStack gun) {
        return runtime().getGunData(gun);
    }

    public static boolean isGun(ItemStack stack) {
        return runtime().isGun(stack);
    }

    public static boolean isGun(ItemStack stack, RegistryAccess access) {
        return runtime().isGun(stack, access);
    }

    /**
     * Binds a registered item to a gun definition.
     *
     * <p>Call this only after the item's {@code RegisterEvent} has completed,
     * so the item is present in the item registry. Air, an unregistered item,
     * or a gun id with no resolvable definition immediately throws
     * {@link IllegalArgumentException}. Unregistering the returned
     * {@link RegistrationHandle} removes the binding.</p>
     */
    public static RegistrationHandle registerGunItem(ItemLike item, ResourceLocation gunId) {
        return runtime().registerGunItem(item, gunId);
    }

    /**
     * Binds a registered item to a plugin definition.
     *
     * <p>Call this only after the item's {@code RegisterEvent} has completed,
     * so the item is present in the item registry. Air, an unregistered item,
     * or a plugin id with no resolvable definition immediately throws
     * {@link IllegalArgumentException}. Unregistering the returned
     * {@link RegistrationHandle} removes the binding.</p>
     */
    public static RegistrationHandle registerPluginItem(ItemLike item, ResourceLocation pluginId) {
        return runtime().registerPluginItem(item, pluginId);
    }

    public static Optional<ResourceLocation> resolveGunId(ItemStack stack, RegistryAccess access) {
        return runtime().resolveGunId(stack, access);
    }

    public static Optional<AttributeMount> getAttributeMount(ItemStack gun, RegistryAccess access) {
        return runtime().getAttributeMount(gun, access);
    }

    public static @Nullable ItemStack resolveGunFromSnapshot(BulletSnapshot snapshot, @Nullable Level level) {
        return runtime().resolveGunFromSnapshot(snapshot, level);
    }

    /**
     * Returns the persistent state view of a gun.
     *
     * <p>A recognized bound gun without {@code gun_data} receives lazily
     * attached data before the view is returned. If the stack is not a gun,
     * is empty, or still has no usable gun data, the call fails with
     * {@link ApiErrorCode#NOT_A_GUN}, {@link ApiErrorCode#READ_ONLY} or
     * {@link ApiErrorCode#MISSING_GUN_DATA} and leaves the stack unchanged.
     * Typed writes on the returned view report their own {@link ApiResult}
     * failures without modifying the gun.</p>
     */
    public static ApiResult<GunState> getState(ItemStack gun, Player player) {
        return runtime().getState(gun, player);
    }

    /**
     * Returns a read-only view of the synchronized state of the local player's
     * current main-hand gun.
     *
     * <p>This entry is intended for client-side displays such as ammunition
     * HUDs. It returns a view only when the caller is the local player on a
     * client and the same synchronized snapshot satisfies all of these
     * conditions: a full snapshot has been received, its gun instance UUID
     * equals {@link GunDataView#gunInstanceUuid()} of the current main-hand
     * stack, and its hotbar slot equals the player's currently selected hotbar
     * slot. Otherwise it returns {@link Optional#empty()}, including on a
     * server, before any snapshot has arrived, and when the main hand holds no
     * gun with gun data.</p>
     *
     * <p>The lookup only reads the current main-hand stack and the synchronized
     * snapshot. It never attaches gun data to the stack, never falls back to
     * locally stored state, and never returns the previous gun's snapshot.
     * Getters on the returned {@link GunState} return the synchronized values.
     * Every typed write and {@link GunState#clearState(ResourceLocation)} fails
     * with {@link ApiErrorCode#READ_ONLY} and changes neither the snapshot nor
     * the item stack. Call this on the client thread. The view reflects the
     * snapshot at the time of the call.</p>
     *
     * @param player the local client player whose main hand and selected slot
     *               are validated
     * @return a read-only view of the matching synchronized state, or empty
     *         when the current main-hand gun has no matching snapshot
     * @throws NullPointerException if {@code player} is null
     */
    public static Optional<GunState> getSyncedClientGunState(Player player) {
        return runtime().getSyncedClientGunState(player);
    }

    /**
     * Returns the persistent state view of a player. Typed writes return
     * {@link ApiResult} and reject unregistered ids, wrong domains, type
     * mismatches and invalid runtime values without modifying player state.
     */
    public static PlayerStateView getPlayerState(Player player) {
        return runtime().getPlayerState(player);
    }

    public static RegistrationHandle registerShootPredicate(ShootPredicate predicate) {
        return runtime().registerShootPredicate(predicate);
    }

    public static RegistrationHandle registerShootEffect(ShootEffect effect) {
        return runtime().registerShootEffect(effect);
    }

    public static RegistrationHandle registerVariantContributor(VariantContributor contributor) {
        return runtime().registerVariantContributor(contributor);
    }

    public static <T extends TraitCallbacks.TraitCallback> RegistrationHandle registerTraitHook(ResourceLocation traitId, TraitHookType type, T callback) {
        return runtime().registerTraitHook(traitId, type, callback);
    }

    public static RegistrationHandle registerDamageHandler(DamageHandler handler) {
        return runtime().registerDamageHandler(handler);
    }

    public static RegistrationHandle registerTooltipSection(TooltipSection section) {
        return runtime().registerTooltipSection(section);
    }

    public static BulletSnapshotBuilder createBulletSnapshot() {
        return runtime().createBulletSnapshot();
    }

    /**
     * Fires a bullet from a caller-built snapshot.
     *
     * <p>The engine copies the snapshot before registration, so later changes
     * to the caller's snapshot or builder cannot affect the in-flight bullet.
     * A snapshot not created by this runtime is rejected with
     * {@link ApiErrorCode#INVALID_ARGUMENT}. When the active-bullet budget
     * (per-dimension or per-player limit) is exhausted the bullet is not
     * created and the call fails with {@link ApiErrorCode#WOULD_OVERFLOW};
     * bullets already in flight are unaffected. The handle's
     * {@link BulletHandle#getSnapshot()} returns a read-only view whose
     * collection getters are unmodifiable.</p>
     */
    public static ApiResult<BulletHandle> fireBullet(Level level, Vec3 position, Vec3 direction, BulletSnapshot snapshot, @Nullable UUID shooter) {
        return runtime().fireBullet(level, position, direction, snapshot, shooter);
    }

    public static long getGunDataRevision(ItemStack gun) {
        return runtime().getGunDataRevision(gun);
    }

    /**
     * Returns the merged traits of a gun and its installed plugins.
     *
     * <p>A gun recognized through its item binding without a {@code gun_data}
     * component resolves its definition through the binding table and returns
     * the gun definition's base traits; this query never attaches or writes
     * {@code gun_data}.</p>
     */
    public static TraitView getTraits(ItemStack gun, RegistryAccess access) {
        return runtime().getTraits(gun, access);
    }

    public static Optional<GunSoundsView> getGunSounds(ResourceLocation gunId, RegistryAccess access) {
        return runtime().getGunSounds(gunId, access);
    }

    public static double getAttributeValue(LivingEntity entity, ResourceLocation attributeId, RegistryAccess access) {
        return runtime().getAttributeValue(entity, attributeId, access);
    }

    public static long getDefinitionGeneration() {
        return runtime().getDefinitionGeneration();
    }

    public static ApiResult<ItemStack> createGunStack(ResourceLocation gunId, RegistryAccess access) {
        return runtime().createGunStack(gunId, access);
    }

    public static ApiResult<ItemStack> createPluginStack(ResourceLocation pluginId, RegistryAccess access) {
        return runtime().createPluginStack(pluginId, access);
    }


    /** Returns all currently resolvable gun definition ids. */
    public static java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess) {
        return runtime().getAllGunIds(registryAccess);
    }

    /** Returns gun definition ids whose definition comes from the requested source. */
    public static java.util.Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source) {
        return runtime().getAllGunIds(registryAccess, source);
    }

    /** Returns all currently resolvable plugin definition ids. */
    public static java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess) {
        return runtime().getAllPluginIds(registryAccess);
    }

    /** Returns plugin definition ids whose definition comes from the requested source. */
    public static java.util.Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess, org.yanbwe.modularshoot.registry.DefinitionSource source) {
        return runtime().getAllPluginIds(registryAccess, source);
    }
}
