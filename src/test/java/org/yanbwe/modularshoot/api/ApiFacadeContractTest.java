package org.yanbwe.modularshoot.api;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.damage.ModularShootDamageTypes;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.plugin.PluginValidator;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.state.ModularShootAttachmentTypes;
import org.yanbwe.modularshoot.state.PlayerState;
import org.yanbwe.modularshoot.state.PlayerStateData;
import org.yanbwe.modularshoot.state.StateDefinition;
import org.yanbwe.modularshoot.state.StateDisplay;
import org.yanbwe.modularshoot.state.StateDomain;
import org.yanbwe.modularshoot.state.StateValueType;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestPlugin;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Facade-level contract tests for the public result protocol, immutable
 * snapshots and registry-backed queries.
 */
class ApiFacadeContractTest {

    private static final ResourceLocation GUN_ID = id("contract_gun");
    private static final ResourceLocation COMBAT = id("contract_combat_tag");
    private static final ResourceLocation COMBAT_TYPE = id("contract_combat_type");
    private static final ResourceLocation UNMATCHED_TAG = id("contract_unmatched_tag");
    private static final ResourceLocation PLUGIN_A = id("contract_plugin_a");
    private static final ResourceLocation PLUGIN_B = id("contract_plugin_b");
    private static final ResourceLocation PLUGIN_ADDER = id("contract_plugin_adder");
    private static final ResourceLocation PLUGIN_UNMATCHED = id("contract_plugin_unmatched");
    private static final ResourceLocation UNKNOWN = id("contract_unknown");
    private static final ResourceLocation TRAIT = id("contract_trait");
    private static final ResourceLocation G_INT = id("contract_gun_int");
    private static final ResourceLocation G_STRING = id("contract_gun_string");
    private static final ResourceLocation P_INT = id("contract_player_int");
    private static final ResourceLocation P_STRING = id("contract_player_string");
    private static final ResourceLocation STAT = id("contract_stat");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static void assertCode(ApiErrorCode expected, ApiResult<?> result) {
        assertNotNull(result, "a result must always be returned");
        assertTrue(result.isFailure(), () -> "expected failure " + expected + " but was " + result);
        assertEquals(expected, result.errorCode(), () -> "unexpected error code in " + result);
    }

    private static TestRegistryAccess baseAccess(int combatSlots) {
        TestRegistryAccess access = TestRegistryAccess.create();
        TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(TRAIT, true),
                combatSlots < 0 ? Map.of() : Map.of(COMBAT_TYPE, combatSlots))).register(access);
        access.register(ModularShootRegistries.PLUGIN_TYPES_KEY, COMBAT_TYPE,
                new PluginTypeDefinition(List.of(COMBAT), 10, Optional.empty(), Optional.empty()));
        return access;
    }

    private static void registerPlugin(TestRegistryAccess access, ResourceLocation pluginId,
            List<ResourceLocation> tags, int priority, String exclusiveGroup,
            Map<ResourceLocation, Integer> addsSlots) {
        PluginDefinition definition = new PluginDefinition(
                List.copyOf(tags), priority, id("textures/plugin/contract"), TextureScaleMode.AUTO,
                List.of(), Map.of(), Optional.ofNullable(exclusiveGroup), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Map.copyOf(addsSlots), Map.of(), Optional.empty());
        TestPlugin.create(pluginId, definition).register(access);
    }

    private static ItemStack gunStack() {
        return TestGun.create(GUN_ID).stack();
    }

    private static ApiResult<InstallOutcome> install(ItemStack gun, ItemStack plugin, Player player) {
        return ModularShootAPI.installPlugin(gun, plugin, player, null);
    }

    private static void registerState(TestRegistryAccess access, ResourceLocation stateId,
            StateDomain domain, StateValueType type) {
        access.register(ModularShootRegistries.STATES_KEY, stateId, new StateDefinition(
                domain, type, type == StateValueType.INT ? Integer.valueOf(0) : type == StateValueType.STRING ? "" : null,
                StateDisplay.of("contract", Optional.of("#FFFFFF")), List.of()));
    }

    /**
     * Wraps a test registry view with a damage-type registry that also holds
     * the framework default {@code modularshoot:bullet_damage}. The shared
     * headless fixture only mirrors vanilla damage types, while real runtime
     * registries contain the framework entry used by the firing boundary.
     */
    private static RegistryAccess withBulletDamageType(TestRegistryAccess base) {
        MappedRegistry<DamageType> damageTypes = new MappedRegistry<>(
                Registries.DAMAGE_TYPE, Lifecycle.stable());
        Registry<DamageType> vanillaDamageTypes = base.registryOrThrow(Registries.DAMAGE_TYPE);
        for (Map.Entry<ResourceKey<DamageType>, DamageType> entry : vanillaDamageTypes.entrySet()) {
            Registry.register(damageTypes, entry.getKey(), entry.getValue());
        }
        if (!damageTypes.containsKey(ModularShootDamageTypes.BULLET)) {
            Registry.register(damageTypes, ModularShootDamageTypes.BULLET,
                    new DamageType("modularshoot.bullet", DamageScaling.NEVER, 0.0F));
        }
        return new RegistryAccess() {
            @Override
            @SuppressWarnings("unchecked")
            public <E> Optional<Registry<E>> registry(ResourceKey<? extends Registry<? extends E>> key) {
                if (Registries.DAMAGE_TYPE.equals(key)) {
                    return Optional.of((Registry<E>) (Registry<?>) damageTypes);
                }
                return base.registry(key);
            }

            @Override
            public Stream<RegistryAccess.RegistryEntry<?>> registries() {
                return base.registries();
            }
        };
    }

    private static synchronized void ensurePlayerAttachmentBound() {
        TestRegistryAccess.ensurePlayerStateAttachment();
    }

    @Test
    void stateWritesReturnApiResultsAndOnlyGetStateBackfillsGunData() {
        TestRegistryAccess access = TestRegistryAccess.create();
        registerState(access, G_INT, StateDomain.GUN, StateValueType.INT);
        registerState(access, G_STRING, StateDomain.GUN, StateValueType.STRING);
        registerState(access, P_INT, StateDomain.PLAYER, StateValueType.INT);
        registerState(access, P_STRING, StateDomain.PLAYER, StateValueType.STRING);
        Player player = TestPlayer.create(access);

        CompoundTag tag = new CompoundTag();
        org.yanbwe.modularshoot.state.GunState readOnly = org.yanbwe.modularshoot.state.GunState.of(tag, access);
        assertCode(ApiErrorCode.READ_ONLY, readOnly.setInt(G_INT, 1));
        assertCode(ApiErrorCode.READ_ONLY, readOnly.clearState(G_INT));
        assertEquals(0, readOnly.getInt(G_INT), "a read-only write must not change the supplied tag");
        assertTrue(tag.isEmpty(), "a read-only view must never write its backing tag");

        ItemStack plain = new ItemStack(Items.STICK);
        org.yanbwe.modularshoot.state.GunState missingData = org.yanbwe.modularshoot.state.GunState.of(plain, player.level());
        assertCode(ApiErrorCode.MISSING_GUN_DATA, missingData.setInt(G_INT, 1));
        assertCode(ApiErrorCode.MISSING_GUN_DATA, missingData.clearState(G_INT));
        assertFalse(plain.has(ModularShootDataComponents.GUN_DATA.get()));

        ItemStack gun = gunStack();
        org.yanbwe.modularshoot.state.GunState gunState = org.yanbwe.modularshoot.state.GunState.of(gun, player);
        assertCode(ApiErrorCode.STATE_NOT_REGISTERED, gunState.setInt(UNKNOWN, 1));
        assertCode(ApiErrorCode.WRONG_DOMAIN, gunState.setInt(P_INT, 1));
        assertCode(ApiErrorCode.TYPE_MISMATCH, gunState.setInt(G_STRING, 1));
        assertCode(ApiErrorCode.INVALID_VALUE, gunState.setTypedValue(G_INT, StateValueType.INT, "bad"));
        assertTrue(gunState.setInt(G_INT, 7).isSuccess());
        assertEquals(7, gunState.getInt(G_INT));
        assertTrue(gunState.setString(G_STRING, "ok").isSuccess());
        assertEquals("ok", gunState.getString(G_STRING));
        assertTrue(gunState.clearState(G_INT).isSuccess());
        assertEquals(0, gunState.getInt(G_INT));
        assertTrue(gunState.clearState(G_INT).isSuccess(), "clearing an absent key is a successful no-op");

        ensurePlayerAttachmentBound();
        PlayerState playerState = PlayerState.of(player);
        assertCode(ApiErrorCode.STATE_NOT_REGISTERED, playerState.setInt(UNKNOWN, 1));
        assertCode(ApiErrorCode.WRONG_DOMAIN, playerState.setInt(G_INT, 1));
        assertCode(ApiErrorCode.TYPE_MISMATCH, playerState.setInt(P_STRING, 1));
        assertCode(ApiErrorCode.INVALID_VALUE, playerState.setTypedValue(P_INT, StateValueType.INT, "bad"));
        assertTrue(playerState.setInt(P_INT, 5).isSuccess());
        assertEquals(5, playerState.getInt(P_INT));
        assertTrue(playerState.clearState(P_INT).isSuccess());
        assertEquals(0, playerState.getInt(P_INT));
        assertTrue(playerState.clearState(P_INT).isSuccess(), "clearing an absent key is a successful no-op");

        Item boundItem = Items.DIAMOND_HOE;
        ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(boundItem);
        RegistrationHandle binding = GunItemBindingRegistry.registerBinding(itemId,
                new GunItemBinding(itemId, GUN_ID));
        try {
            ItemStack bound = new ItemStack(boundItem);
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()));
            ApiResult<GunState> backfilled = ModularShootAPI.getState(bound, player);
            assertTrue(backfilled.isSuccess(), backfilled::toString);
            GunData data = bound.get(ModularShootDataComponents.GUN_DATA.get());
            assertNotNull(data, "getState must lazily attach gun_data to a bound gun");
            assertEquals(GUN_ID, data.gunId());
            assertTrue(backfilled.orElseThrow().setInt(G_INT, 9).isSuccess());
            assertEquals(9, backfilled.orElseThrow().getInt(G_INT));
            UUID instance = data.gunInstanceUuid();
            ApiResult<GunState> again = ModularShootAPI.getState(bound, player);
            assertTrue(again.isSuccess());
            assertEquals(instance, bound.get(ModularShootDataComponents.GUN_DATA.get()).gunInstanceUuid(),
                    "a repeated getState is stable and does not replace the instance");
        } finally {
            binding.unregister();
        }

        ItemStack notGun = new ItemStack(Items.APPLE);
        assertCode(ApiErrorCode.NOT_A_GUN, ModularShootAPI.getState(notGun, player));
        assertFalse(notGun.has(ModularShootDataComponents.GUN_DATA.get()),
                "a rejected getState must not write gun_data");
    }

    @Test
    void getTraitsMergesBoundGunBaseTraitsWithoutWritingGunData() {
        TestRegistryAccess access = TestRegistryAccess.create();
        TestGun.create(GUN_ID, TestGun.definition(Map.of(), Map.of(TRAIT, true), Map.of())).register(access);
        Item boundItem = Items.DIAMOND_SHOVEL;
        ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(boundItem);
        RegistrationHandle binding = GunItemBindingRegistry.registerBinding(itemId,
                new GunItemBinding(itemId, GUN_ID));
        try {
            ItemStack bound = new ItemStack(boundItem);
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()));
            TraitView view = ModularShootAPI.getTraits(bound, access);
            assertTrue(view.hasTrait(TRAIT), "base traits must be merged from the bound gun definition");
            assertEquals(Boolean.TRUE, view.asMap().get(TRAIT));
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()),
                    "getTraits must not attach gun_data");
            assertThrows(UnsupportedOperationException.class, () -> view.asMap().put(TRAIT, false));
        } finally {
            binding.unregister();
        }
        ItemStack unbound = new ItemStack(Items.APPLE);
        assertTrue(ModularShootAPI.getTraits(unbound, access).asMap().isEmpty());
    }

    @Test
    void gunDefinitionProvidersAreQueryableEnumerableAndUnregisterable() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation providerGun = id("contract_provider_gun_" + UUID.randomUUID().toString().substring(0, 8));
        GunDefinition definition = TestGun.definition(Map.of(), Map.of(TRAIT, true), Map.of());
        GunDefinitionProvider provider = () -> Map.of(providerGun, definition);
        RegistrationHandle handle = ModularShootAPI.registerGunDefinitionProvider(provider);
        try {
            GunView view = ModularShootAPI.getGunDefinition(access, providerGun).orElseThrow();
            assertEquals(providerGun, view.id());
            assertEquals(DefinitionSource.PROVIDER, view.source());
            assertEquals(definition, view.definition());
            assertEquals(Boolean.TRUE, view.traits().get(TRAIT));
            assertThrows(UnsupportedOperationException.class, () -> view.traits().put(TRAIT, false));

            Set<ResourceLocation> all = ModularShootAPI.getAllGunIds(access);
            Set<ResourceLocation> providerIds = ModularShootAPI.getAllGunIds(access, DefinitionSource.PROVIDER);
            assertTrue(all.contains(providerGun), "default enumeration includes provider guns");
            assertTrue(providerIds.contains(providerGun), "provider enumeration includes provider guns");
            assertThrows(UnsupportedOperationException.class, () -> all.add(UNKNOWN));
            assertThrows(UnsupportedOperationException.class, () -> providerIds.add(UNKNOWN));
        } finally {
            handle.unregister();
        }
        assertTrue(ModularShootAPI.getGunDefinition(access, providerGun).isEmpty(),
                "closing the registration handle removes the provider definition");
        assertFalse(ModularShootAPI.getAllGunIds(access).contains(providerGun));
        assertFalse(ModularShootAPI.getAllGunIds(access, DefinitionSource.PROVIDER).contains(providerGun));
    }

    @Test
    void installReturnsSuccessOutcomeAndMapsInstallFailureCodes() {
        TestRegistryAccess access = baseAccess(1);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, null, Map.of());
        registerPlugin(access, PLUGIN_B, List.of(COMBAT), 11, null, Map.of());
        registerPlugin(access, PLUGIN_UNMATCHED, List.of(UNMATCHED_TAG), 5, null, Map.of());
        ItemStack gun = gunStack();
        ItemStack plain = new ItemStack(Items.APPLE);

        assertCode(ApiErrorCode.NOT_A_PLUGIN, install(gun, plain, player));
        assertCode(ApiErrorCode.NOT_A_GUN, install(plain, TestPlugin.create(PLUGIN_A).stack(), player));

        ItemStack unknownPlugin = new ItemStack(Items.STICK);
        unknownPlugin.set(ModularShootDataComponents.PLUGIN_DATA.get(), new PluginData(UNKNOWN));
        assertCode(ApiErrorCode.PLUGIN_NOT_FOUND, install(gun, unknownPlugin, player));
        assertCode(ApiErrorCode.NO_MATCHING_TYPE,
                install(gun, TestPlugin.create(PLUGIN_UNMATCHED).stack(), player));

        ApiResult<InstallOutcome> first = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(first.isSuccess(), first::toString);
        InstallOutcome outcome = first.orElseThrow();
        assertEquals(PLUGIN_A, outcome.pluginId());
        assertEquals(COMBAT_TYPE, outcome.installedTypeId());
        assertEquals(0, ModularShootAPI.getInstalledPlugins(gun).size(),
                "the caller gun is not mutated; the returned copy carries the result");
        ItemStack withA = outcome.installedGun();
        List<PluginInstance> installed = ModularShootAPI.getInstalledPlugins(withA);
        assertEquals(1, installed.size());
        assertEquals(PLUGIN_A, installed.get(0).pluginId());
        assertThrows(UnsupportedOperationException.class, () -> installed.add(installed.get(0)));

        assertCode(ApiErrorCode.ALREADY_INSTALLED, install(withA, TestPlugin.create(PLUGIN_A).stack(), player));
        assertCode(ApiErrorCode.SLOTS_FULL, install(withA, TestPlugin.create(PLUGIN_B).stack(), player));
        assertEquals(1, ModularShootAPI.getInstalledPlugins(withA).size(),
                "failed installs leave the installed list unchanged");

        Map<ResourceLocation, Double> extra = ModularShootAPI.getExtraValueSums(withA, access);
        assertThrows(UnsupportedOperationException.class, () -> extra.put(STAT, 1.0));
        Map<ResourceLocation, Integer> slots = ModularShootAPI.getEffectiveSlots(withA, access);
        assertThrows(UnsupportedOperationException.class, () -> slots.put(COMBAT_TYPE, 0));
        Set<ResourceLocation> pluginIds = ModularShootAPI.getAllPluginIds(access);
        assertTrue(pluginIds.contains(PLUGIN_A));
        assertThrows(UnsupportedOperationException.class, () -> pluginIds.add(UNKNOWN));
    }

    @Test
    void customValidatorsReturnCancelledAndInternalError() {
        TestRegistryAccess access = baseAccess(2);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, null, Map.of());
        ItemStack gun = gunStack();

        RegistrationHandle cancelled = ModularShootAPI.registerPluginValidator(
                (p, stack, pluginId, registries) ->
                        ApiResult.failure(ApiErrorCode.CANCELLED, Component.literal("contract cancelled")));
        try {
            assertCode(ApiErrorCode.CANCELLED, install(gun, TestPlugin.create(PLUGIN_A).stack(), player));
            assertEquals(0, ModularShootAPI.getInstalledPlugins(gun).size());
        } finally {
            cancelled.unregister();
        }

        PluginValidator nullReturning = (p, stack, pluginId, registries) -> null;
        RegistrationHandle internal = ModularShootAPI.registerPluginValidator(nullReturning);
        try {
            assertCode(ApiErrorCode.INTERNAL_ERROR, install(gun, TestPlugin.create(PLUGIN_A).stack(), player));
            assertEquals(0, ModularShootAPI.getInstalledPlugins(gun).size());
        } finally {
            internal.unregister();
        }

        ApiResult<InstallOutcome> success = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(success.isSuccess(), "a validator failure must not poison later installs: " + success);
    }

    @Test
    void lockAndUninstallResultsFollowTheContract() {
        TestRegistryAccess access = baseAccess(2);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, null, Map.of());
        ItemStack gun = gunStack();
        ItemStack plain = new ItemStack(Items.APPLE);
        UUID random = UUID.randomUUID();

        assertCode(ApiErrorCode.NOT_A_GUN, ModularShootAPI.uninstallPlugin(plain, random, player, false, false));
        assertCode(ApiErrorCode.NOT_A_GUN, ModularShootAPI.uninstallRandomPlugin(plain, player, false, false));
        assertCode(ApiErrorCode.NOT_A_GUN,
                ModularShootAPI.uninstallPluginsByType(plain, player, COMBAT_TYPE, false, false));
        assertCode(ApiErrorCode.NOT_A_GUN, ModularShootAPI.uninstallAllPlugins(plain, player, false, false));
        assertCode(ApiErrorCode.NOT_A_GUN, ModularShootAPI.setPluginLocked(plain, random, true, access));
        assertFalse(plain.has(ModularShootDataComponents.GUN_DATA.get()));

        assertCode(ApiErrorCode.INSTANCE_NOT_FOUND, ModularShootAPI.uninstallPlugin(gun, random, player, false, false));
        assertCode(ApiErrorCode.INSTANCE_NOT_FOUND, ModularShootAPI.setPluginLocked(gun, random, true, access));
        assertCode(ApiErrorCode.NO_CANDIDATE, ModularShootAPI.uninstallRandomPlugin(gun, player, false, false));
        ApiResult<List<UninstallItemResult>> empty = ModularShootAPI.uninstallAllPlugins(gun, player, false, false);
        assertTrue(empty.isSuccess());
        assertTrue(empty.orElseThrow().isEmpty(), "no candidates yields an empty successful batch");

        Item boundItem = Items.DIAMOND_PICKAXE;
        ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(boundItem);
        RegistrationHandle binding = GunItemBindingRegistry.registerBinding(itemId,
                new GunItemBinding(itemId, GUN_ID));
        try {
            ItemStack bound = new ItemStack(boundItem);
            assertCode(ApiErrorCode.MISSING_GUN_DATA, ModularShootAPI.setPluginLocked(bound, random, true, access));
            assertCode(ApiErrorCode.MISSING_GUN_DATA,
                    ModularShootAPI.uninstallPlugin(bound, random, player, false, false));
            assertCode(ApiErrorCode.MISSING_GUN_DATA,
                    ModularShootAPI.uninstallAllPlugins(bound, player, false, false));
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()),
                    "failed lock/uninstall operations must not backfill gun_data");
        } finally {
            binding.unregister();
        }

        ApiResult<InstallOutcome> installedResult = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(installedResult.isSuccess(), installedResult::toString);
        ItemStack withA = installedResult.orElseThrow().installedGun();
        UUID instance = ModularShootAPI.getInstalledPlugins(withA).get(0).instanceUuid();

        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, true, access).isSuccess());
        assertTrue(ModularShootAPI.isPluginLocked(withA, instance), "lock state must be readable after success");
        GunData lockedData = withA.get(ModularShootDataComponents.GUN_DATA.get());
        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, true, access).isSuccess(),
                "locking an already locked plugin is an idempotent success");
        assertSame(lockedData, withA.get(ModularShootDataComponents.GUN_DATA.get()),
                "an idempotent lock must not rewrite gun data");
        assertTrue(ModularShootAPI.isPluginLocked(withA, instance));

        assertCode(ApiErrorCode.LOCKED, ModularShootAPI.uninstallPlugin(withA, instance, player, false, false));
        assertEquals(1, ModularShootAPI.getInstalledPlugins(withA).size(), "a locked plugin stays installed");
        assertTrue(ModularShootAPI.isPluginLocked(withA, instance));

        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, false, access).isSuccess());
        assertFalse(ModularShootAPI.isPluginLocked(withA, instance));
        GunData unlockedData = withA.get(ModularShootDataComponents.GUN_DATA.get());
        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, false, access).isSuccess(),
                "unlocking an already unlocked plugin is an idempotent success");
        assertSame(unlockedData, withA.get(ModularShootDataComponents.GUN_DATA.get()));
        assertFalse(ModularShootAPI.isPluginLocked(withA, instance));

        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, true, access).isSuccess());
        assertTrue(ModularShootAPI.isPluginLocked(withA, instance));
        ApiResult<UninstallOutcome> forced = ModularShootAPI.uninstallPlugin(withA, instance, player, true, false);
        assertTrue(forced.isSuccess(), "force ignores the lock");
        assertEquals(PLUGIN_A, forced.orElseThrow().pluginId());
        assertEquals(instance, forced.orElseThrow().instanceUuid());
        assertTrue(ModularShootAPI.getInstalledPlugins(withA).isEmpty());
        assertFalse(ModularShootAPI.isPluginLocked(withA, instance));
    }

    @Test
    void batchUninstallReportsPerItemResultsAndKeepsSuccessfulRemovals() {
        TestRegistryAccess access = baseAccess(2);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, null, Map.of());
        registerPlugin(access, PLUGIN_B, List.of(COMBAT), 11, null, Map.of());
        ItemStack gun = gunStack();
        ApiResult<InstallOutcome> first = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(first.isSuccess(), first::toString);
        gun = first.orElseThrow().installedGun();
        ApiResult<InstallOutcome> second = install(gun, TestPlugin.create(PLUGIN_B).stack(), player);
        assertTrue(second.isSuccess(), second::toString);
        gun = second.orElseThrow().installedGun();

        List<PluginInstance> installed = ModularShootAPI.getInstalledPlugins(gun);
        assertEquals(2, installed.size());
        UUID locked = installed.stream().filter(i -> i.pluginId().equals(PLUGIN_A)).findFirst().orElseThrow().instanceUuid();
        UUID unlocked = installed.stream().filter(i -> i.pluginId().equals(PLUGIN_B)).findFirst().orElseThrow().instanceUuid();
        assertTrue(ModularShootAPI.setPluginLocked(gun, locked, true, access).isSuccess());

        ApiResult<List<UninstallItemResult>> batch = ModularShootAPI.uninstallAllPlugins(gun, player, false, false);
        assertTrue(batch.isSuccess(), "per-item failures do not fail the outer batch result");
        List<UninstallItemResult> items = batch.orElseThrow();
        assertEquals(2, items.size(), "every candidate has exactly one item result");
        assertThrows(UnsupportedOperationException.class, () -> items.add(items.get(0)));
        UninstallItemResult failed = items.stream().filter(i -> i.errorCode() == ApiErrorCode.LOCKED)
                .findFirst().orElseThrow();
        assertFalse(failed.success());
        assertNull(failed.outcome());
        assertNotNull(failed.message(), "a failed item must carry a localizable message");
        assertFalse(failed.message().getString().isBlank());
        UninstallItemResult removed = items.stream().filter(UninstallItemResult::success).findFirst().orElseThrow();
        assertEquals(PLUGIN_B, removed.outcome().pluginId());
        assertEquals(unlocked, removed.outcome().instanceUuid());
        assertNull(removed.errorCode());
        assertNull(removed.message());

        List<PluginInstance> remaining = ModularShootAPI.getInstalledPlugins(gun);
        assertEquals(1, remaining.size(), "the successful removal is preserved despite the failed sibling");
        assertEquals(locked, remaining.get(0).instanceUuid());

        ApiResult<List<UninstallItemResult>> byType =
                ModularShootAPI.uninstallPluginsByType(gun, player, COMBAT_TYPE, false, false);
        assertTrue(byType.isSuccess());
        assertEquals(1, byType.orElseThrow().size());
        assertEquals(ApiErrorCode.LOCKED, byType.orElseThrow().get(0).errorCode());
        assertEquals(1, ModularShootAPI.getInstalledPlugins(gun).size());

        ApiResult<List<UninstallItemResult>> forced = ModularShootAPI.uninstallAllPlugins(gun, player, true, false);
        assertTrue(forced.isSuccess());
        assertEquals(1, forced.orElseThrow().size());
        UninstallItemResult forcedItem = forced.orElseThrow().get(0);
        assertTrue(forcedItem.success());
        assertEquals(locked, forcedItem.outcome().instanceUuid());
        assertTrue(ModularShootAPI.getInstalledPlugins(gun).isEmpty());
    }

    @Test
    void randomAndOverflowUninstallCodesAreMapped() {
        TestRegistryAccess access = baseAccess(1);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_ADDER, List.of(COMBAT), 10, null, Map.of(COMBAT_TYPE, 2));
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 11, null, Map.of());
        registerPlugin(access, PLUGIN_B, List.of(COMBAT), 12, null, Map.of());

        ItemStack gun = gunStack();
        ApiResult<InstallOutcome> adder = install(gun, TestPlugin.create(PLUGIN_ADDER).stack(), player);
        assertTrue(adder.isSuccess(), adder::toString);
        gun = adder.orElseThrow().installedGun();
        ApiResult<InstallOutcome> first = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(first.isSuccess(), "the adder's extra slots must be effective: " + first);
        gun = first.orElseThrow().installedGun();
        ApiResult<InstallOutcome> second = install(gun, TestPlugin.create(PLUGIN_B).stack(), player);
        assertTrue(second.isSuccess(), second::toString);
        gun = second.orElseThrow().installedGun();

        UUID adderUuid = ModularShootAPI.getInstalledPlugins(gun).stream()
                .filter(i -> i.pluginId().equals(PLUGIN_ADDER)).findFirst().orElseThrow().instanceUuid();
        assertCode(ApiErrorCode.WOULD_OVERFLOW, ModularShootAPI.uninstallPlugin(gun, adderUuid, player, false, false));
        assertEquals(3, ModularShootAPI.getInstalledPlugins(gun).size(), "an overflow rejection changes nothing");

        ApiResult<UninstallOutcome> forced = ModularShootAPI.uninstallPlugin(gun, adderUuid, player, true, false);
        assertTrue(forced.isSuccess(), "force bypasses the overflow gate");
        assertEquals(PLUGIN_ADDER, forced.orElseThrow().pluginId());
        assertEquals(2, ModularShootAPI.getInstalledPlugins(gun).size());
    }

    @Test
    void bulletSnapshotsAreIsolatedAndForeignSnapshotsRejected() {
        BulletSnapshotBuilder builder = ModularShootAPI.createBulletSnapshot();
        builder.stat(STAT, 12.5).trait(TRAIT, true);
        BulletSnapshot snapshot = builder.build();
        assertEquals(12.5, snapshot.getStat(STAT));
        assertTrue(snapshot.getTrait(TRAIT));
        builder.stat(STAT, 99.0).trait(TRAIT, false);
        assertEquals(12.5, snapshot.getStat(STAT), "later builder changes must not alter a built snapshot");
        assertTrue(snapshot.getTrait(TRAIT));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.getStats().put(STAT, 3.0));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.getTraits().put(TRAIT, false));
        BulletSnapshot copy = snapshot.copy();
        builder.stat(STAT, -1.0);
        assertEquals(12.5, copy.getStat(STAT), "a copy is independent of the source and of the builder");
        assertTrue(copy.getTrait(TRAIT));

        BulletSnapshot foreign = new BulletSnapshot() {
            @Override public Map<ResourceLocation, Double> getStats() { return Map.of(); }
            @Override public Map<ResourceLocation, Boolean> getTraits() { return Map.of(); }
            @Override public double getStat(ResourceLocation statId) { return 0; }
            @Override public boolean getTrait(ResourceLocation traitId) { return false; }
            @Override public Holder<net.minecraft.world.damagesource.DamageType> getDamageType() { return null; }
            @Override public <T> T getState(ResourceLocation stateId) { return null; }
            @Override public <T> T getState(ResourceLocation stateId, RegistryAccess registryAccess) { return null; }
            @Override public UUID getShooter() { return null; }
            @Override public ResourceLocation getGunId() { return null; }
            @Override public UUID getGunInstanceUuid() { return null; }
            @Override public org.yanbwe.modularshoot.registry.gun.BulletStyle getVariantStyleOverride() { return null; }
            @Override public BulletSnapshot copy() { return this; }
        };
        Player player = TestPlayer.create(TestRegistryAccess.create());
        ApiResult<BulletHandle> result = ModularShootAPI.fireBullet(
                player.level(), Vec3.ZERO, new Vec3(1, 0, 0), foreign, null);
        assertCode(ApiErrorCode.INVALID_ARGUMENT, result);
    }

    @Test
    void traitHookQueriesExposeImmutableSnapshots() {
        ResourceLocation traitId = id("contract_hook_trait_" + UUID.randomUUID().toString().substring(0, 8));
        TraitCallbacks.TraitCallback first = (TraitCallbacks.TraitTickCallback) (bullet, snapshot) -> { };
        TraitCallbacks.TraitCallback second = (TraitCallbacks.TraitTickCallback) (bullet, snapshot) -> { };
        RegistrationHandle firstHandle = ModularShootAPI.registerTraitHook(traitId, TraitHookType.ON_TICK, first);
        RegistrationHandle secondHandle = null;
        try {
            List<TraitCallbacks.TraitCallback> view1 = TraitHookRegistry.getHooks(traitId, TraitHookType.ON_TICK);
            assertEquals(List.of(first), view1);
            assertThrows(UnsupportedOperationException.class, () -> view1.add(second));
            assertThrows(UnsupportedOperationException.class, view1::clear);

            secondHandle = ModularShootAPI.registerTraitHook(traitId, TraitHookType.ON_TICK, second);
            List<TraitCallbacks.TraitCallback> view2 = TraitHookRegistry.getHooks(traitId, TraitHookType.ON_TICK);
            assertEquals(2, view2.size());
            assertEquals(1, view1.size(), "an earlier hook snapshot must not change after later registration");
            assertEquals(first, view1.get(0));
            assertThrows(UnsupportedOperationException.class, () -> view2.add(first));

            Set<ResourceLocation> traitIds = TraitHookRegistry.getRegisteredTraitIds();
            assertTrue(traitIds.contains(traitId));
            assertThrows(UnsupportedOperationException.class, () -> traitIds.add(UNKNOWN));
            Set<ResourceLocation> typedIds = TraitHookRegistry.getTraitIdsForHookType(TraitHookType.ON_TICK);
            assertTrue(typedIds.contains(traitId));
            assertThrows(UnsupportedOperationException.class, typedIds::clear);
        } finally {
            if (secondHandle != null) {
                secondHandle.unregister();
            }
            firstHandle.unregister();
        }
        assertTrue(TraitHookRegistry.getHooks(traitId, TraitHookType.ON_TICK).isEmpty());
    }

    @Test
    void playerStateFacadeProvidesTypedWritesFailuresAndClearState() {
        TestRegistryAccess access = TestRegistryAccess.create();
        registerState(access, P_INT, StateDomain.PLAYER, StateValueType.INT);
        registerState(access, P_STRING, StateDomain.PLAYER, StateValueType.STRING);
        registerState(access, G_INT, StateDomain.GUN, StateValueType.INT);
        ensurePlayerAttachmentBound();
        Player player = TestPlayer.create(access);

        PlayerStateView view = ModularShootAPI.getPlayerState(player);
        assertNotNull(view);
        assertFalse(view.hasState(P_INT));
        assertEquals(0, view.getInt(P_INT));

        assertCode(ApiErrorCode.STATE_NOT_REGISTERED, view.setInt(UNKNOWN, 1));
        assertCode(ApiErrorCode.WRONG_DOMAIN, view.setInt(G_INT, 1));
        assertCode(ApiErrorCode.TYPE_MISMATCH, view.setInt(P_STRING, 1));
        assertCode(ApiErrorCode.INVALID_VALUE, view.setTypedValue(P_INT, StateValueType.INT, "bad"));
        assertFalse(view.hasState(P_INT), "rejected typed writes leave player state unchanged");
        assertEquals(0, view.getInt(P_INT));

        ApiResult<Void> written = view.setInt(P_INT, 7);
        assertTrue(written.isSuccess(), written::toString);
        assertTrue(view.hasState(P_INT));
        assertEquals(7, view.getInt(P_INT));
        assertEquals(7, PlayerState.of(player).getInt(P_INT),
                "a write through the facade view updates the player's persistent state");
        ApiResult<Void> writtenString = view.setString(P_STRING, "ok");
        assertTrue(writtenString.isSuccess(), writtenString::toString);
        assertEquals("ok", view.getString(P_STRING));

        ApiResult<Void> cleared = view.clearState(P_INT);
        assertTrue(cleared.isSuccess(), cleared::toString);
        assertFalse(view.hasState(P_INT));
        assertEquals(0, view.getInt(P_INT));
        ApiResult<Void> clearedAgain = view.clearState(P_INT);
        assertTrue(clearedAgain.isSuccess(), "clearing an absent or default-valued key is a successful no-op");
        assertCode(ApiErrorCode.WRONG_DOMAIN, view.clearState(G_INT));
        assertEquals("ok", view.getString(P_STRING), "a rejected clear leaves other player state unchanged");
    }

    @Test
    void fireBulletFacadeCopiesMutableSnapshotDefaultsDamageTypeAndIsolatesBullets() {
        TestRegistryAccess base = TestRegistryAccess.create();
        RegistryAccess access = withBulletDamageType(base);
        Player player = TestPlayer.create(access);
        Level level = player.level();

        BulletSnapshotBuilder builder = ModularShootAPI.createBulletSnapshot();
        builder.stat(STAT, 12.5).trait(TRAIT, true).state(P_INT, 41);
        BulletSnapshot original = builder.build();
        assertInstanceOf(MutableBulletSnapshot.class, original,
                "the runtime snapshot exposes the public writable view used by pellet effects");
        MutableBulletSnapshot source = (MutableBulletSnapshot) original;

        UUID shooter = UUID.randomUUID();
        ApiResult<BulletHandle> firstResult = ModularShootAPI.fireBullet(
                level, new Vec3(1, 2, 3), new Vec3(1, 0, 0), original, shooter);
        assertTrue(firstResult.isSuccess(), firstResult::toString);
        BulletHandle first = firstResult.orElseThrow();
        BulletSnapshot firstSnapshot = first.getSnapshot();
        assertEquals(shooter, first.getShooter());
        assertEquals(12.5, firstSnapshot.getStat(STAT));
        assertTrue(firstSnapshot.getTrait(TRAIT));
        Integer firstState = firstSnapshot.getState(P_INT);
        assertEquals(41, firstState);
        assertFalse(firstSnapshot instanceof MutableBulletSnapshot,
                "a registered bullet exposes only the read-only snapshot view");
        assertNull(original.getDamageType(),
                "the facade fills the default on its own copy, not on the caller's snapshot");

        Holder<DamageType> defaultDamage = ModularShootDamageTypes.holderOrThrow(access);
        Holder<DamageType> firstDamage = firstSnapshot.getDamageType();
        assertNotNull(firstDamage);
        assertEquals(ModularShootDamageTypes.BULLET, firstDamage.unwrapKey().orElseThrow());
        assertSame(defaultDamage.value(), firstDamage.value(),
                "a missing damage type is defaulted to modularshoot:bullet_damage");

        Holder<DamageType> explicitDamage = Holder.direct(
                new DamageType("contract_explicit", DamageScaling.NEVER, 0.0F));
        source.setStat(STAT, 999.0);
        source.setTrait(TRAIT, false);
        source.setState(P_INT, -7);
        source.setDamageType(explicitDamage);
        builder.stat(STAT, -55.0).trait(TRAIT, false).state(P_INT, 123).damageType(explicitDamage);

        assertEquals(12.5, firstSnapshot.getStat(STAT), "mutating the source snapshot must not change bullet one");
        assertTrue(firstSnapshot.getTrait(TRAIT));
        Integer firstStateAfterMutation = firstSnapshot.getState(P_INT);
        assertEquals(41, firstStateAfterMutation);
        assertSame(defaultDamage.value(), firstSnapshot.getDamageType().value(),
                "mutating the source damage type must not change bullet one");

        ApiResult<BulletHandle> secondResult = ModularShootAPI.fireBullet(
                level, new Vec3(4, 5, 6), new Vec3(0, 0, 1), original, shooter);
        assertTrue(secondResult.isSuccess(), secondResult::toString);
        BulletHandle second = secondResult.orElseThrow();
        BulletSnapshot secondSnapshot = second.getSnapshot();
        assertNotSame(first, second);
        assertNotSame(firstSnapshot, secondSnapshot);
        assertNotSame(firstSnapshot.getStats(), secondSnapshot.getStats());
        assertNotSame(firstSnapshot.getTraits(), secondSnapshot.getTraits());
        assertEquals(999.0, secondSnapshot.getStat(STAT));
        assertFalse(secondSnapshot.getTrait(TRAIT));
        Integer secondState = secondSnapshot.getState(P_INT);
        assertEquals(-7, secondState);
        assertSame(explicitDamage.value(), secondSnapshot.getDamageType().value(),
                "an explicitly supplied damage type is kept by the firing boundary");

        source.setStat(STAT, 1234.0);
        source.setTrait(TRAIT, true);
        source.setState(P_INT, 777);
        assertEquals(12.5, firstSnapshot.getStat(STAT));
        assertEquals(999.0, secondSnapshot.getStat(STAT));
        assertTrue(firstSnapshot.getTrait(TRAIT));
        assertFalse(secondSnapshot.getTrait(TRAIT));
        Integer firstStateFinal = firstSnapshot.getState(P_INT);
        Integer secondStateFinal = secondSnapshot.getState(P_INT);
        assertEquals(41, firstStateFinal);
        assertEquals(-7, secondStateFinal);

        builder.stat(STAT, 2222.0).trait(TRAIT, false).state(P_INT, 888).damageType(defaultDamage);
        assertEquals(12.5, firstSnapshot.getStat(STAT));
        assertEquals(999.0, secondSnapshot.getStat(STAT));
        assertSame(explicitDamage.value(), secondSnapshot.getDamageType().value(),
                "later builder changes must not alter either registered bullet");
        Integer secondStateAfterBuilder = secondSnapshot.getState(P_INT);
        assertEquals(-7, secondStateAfterBuilder);
        assertThrows(UnsupportedOperationException.class, () -> firstSnapshot.getStats().put(STAT, 1.0));
        assertThrows(UnsupportedOperationException.class, () -> secondSnapshot.getTraits().put(TRAIT, true));
    }

    private static synchronized void ensureItemHoldersBound() {
        TestRegistryAccess.ensureFrameworkItemsRegistered();
    }

    @Test
    void stackFactoriesAndGunSoundsCoverSuccessAndMissingDefinitions() {
        gunStack();
        ensureItemHoldersBound();
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation fireSound = id("contract_fire");
        GunDefinition definition = new GunDefinition(
                Optional.empty(), id("textures/gun/contract"), Optional.empty(), ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO, Map.of(), Map.of(TRAIT, true), Map.of(COMBAT_TYPE, 1),
                Map.of("fire", fireSound), Optional.<org.yanbwe.modularshoot.registry.gun.BulletStyle>empty(),
                Map.of(), Map.of(), Optional.of(12.0F));
        TestGun.create(GUN_ID, definition).register(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, null, Map.of());

        assertCode(ApiErrorCode.GUN_NOT_FOUND, ModularShootAPI.createGunStack(UNKNOWN, access));
        assertCode(ApiErrorCode.PLUGIN_NOT_FOUND, ModularShootAPI.createPluginStack(UNKNOWN, access));

        ApiResult<ItemStack> gun = ModularShootAPI.createGunStack(GUN_ID, access);
        assertTrue(gun.isSuccess(), gun::toString);
        assertEquals(GUN_ID, ModularShootAPI.getGunId(gun.orElseThrow()).orElseThrow());
        assertTrue(gun.orElseThrow().has(ModularShootDataComponents.GUN_DATA.get()));

        ApiResult<ItemStack> plugin = ModularShootAPI.createPluginStack(PLUGIN_A, access);
        assertTrue(plugin.isSuccess(), plugin::toString);
        assertEquals(PLUGIN_A, ModularShootAPI.getPluginId(plugin.orElseThrow()).orElseThrow());
        assertTrue(plugin.orElseThrow().has(ModularShootDataComponents.PLUGIN_DATA.get()));

        GunSoundsView sounds = ModularShootAPI.getGunSounds(GUN_ID, access).orElseThrow();
        assertEquals(Optional.of(fireSound), sounds.get("fire"));
        assertEquals(Optional.of(12.0F), sounds.range());
        assertThrows(UnsupportedOperationException.class, () -> sounds.asMap().put("fire", UNKNOWN));
        assertTrue(ModularShootAPI.getGunSounds(UNKNOWN, access).isEmpty());
    }

    @Test
    void exclusiveGroupConflictsReportAlreadyInstalledOrLocked() {
        TestRegistryAccess access = baseAccess(2);
        Player player = TestPlayer.create(access);
        registerPlugin(access, PLUGIN_A, List.of(COMBAT), 10, "contract_group", Map.of());
        registerPlugin(access, PLUGIN_B, List.of(COMBAT), 11, "contract_group", Map.of());
        registerPlugin(access, PLUGIN_ADDER, List.of(COMBAT), 12, null, Map.of());
        ItemStack gun = gunStack();
        ApiResult<InstallOutcome> first = install(gun, TestPlugin.create(PLUGIN_A).stack(), player);
        assertTrue(first.isSuccess(), first::toString);
        ItemStack withA = first.orElseThrow().installedGun();

        assertCode(ApiErrorCode.ALREADY_INSTALLED, install(withA, TestPlugin.create(PLUGIN_B).stack(), player));
        UUID instance = ModularShootAPI.getInstalledPlugins(withA).get(0).instanceUuid();
        assertTrue(ModularShootAPI.setPluginLocked(withA, instance, true, access).isSuccess());
        assertCode(ApiErrorCode.LOCKED, install(withA, TestPlugin.create(PLUGIN_B).stack(), player));

        ApiResult<InstallOutcome> unrelated = install(withA, TestPlugin.create(PLUGIN_ADDER).stack(), player);
        assertTrue(unrelated.isSuccess(), "a plugin outside the exclusive group still installs: " + unrelated);
        assertEquals(2, ModularShootAPI.getInstalledPlugins(unrelated.orElseThrow().installedGun()).size());
    }
}
