package org.yanbwe.modularshoot.gametest;

import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.api.BulletSnapshot;
import org.yanbwe.modularshoot.api.BulletSnapshotBuilder;
import org.yanbwe.modularshoot.api.GunState;
import org.yanbwe.modularshoot.api.MutableBulletSnapshot;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.bullet.BulletManager;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.state.StateDefinition;
import org.yanbwe.modularshoot.state.StateDisplay;
import org.yanbwe.modularshoot.state.StateDomain;
import org.yanbwe.modularshoot.state.StateValueType;
import org.yanbwe.modularshoot.trait.RemoveReason;

/**
 * WP-02 public API contract GameTests executed on the real GameTest server:
 * item-binding validation and precedence, state backfill/error codes, typed
 * state writes, and bullet snapshot ownership through the firing boundary.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class ApiContractGameTests {

    private static final ResourceLocation BLOOD_SWORD = id("blood_sword");
    private static final ResourceLocation PEACHWOOD_SWORD = id("peachwood_sword");
    private static final ResourceLocation FRAGMENT_METAL = id("fragment_metal");
    private static final ResourceLocation FRAGMENT_HUNTING = id("fragment_hunting");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static void expectError(GameTestHelper helper, ApiErrorCode expected, ApiResult<?> result, String what) {
        helper.assertTrue(result.isFailure(), what + ": expected failure " + expected + " but got " + result);
        helper.assertTrue(result.errorCode() == expected,
                what + ": expected " + expected + " but got " + result.errorCode() + " (" + result.messageOrNull() + ")");
    }

    private static void expectIllegalArgument(GameTestHelper helper, String what,
            Supplier<? extends RegistrationHandle> registration) {
        RegistrationHandle unexpected = null;
        boolean threw = false;
        try {
            unexpected = registration.get();
        } catch (IllegalArgumentException expected) {
            threw = true;
        } finally {
            if (unexpected != null) {
                unexpected.unregister();
            }
        }
        helper.assertTrue(threw, what + " must throw IllegalArgumentException");
    }

    private static void expectUnsupported(GameTestHelper helper, String what, Runnable mutation) {
        boolean threw = false;
        try {
            mutation.run();
        } catch (UnsupportedOperationException expected) {
            threw = true;
        }
        helper.assertTrue(threw, what + " must reject mutation with UnsupportedOperationException");
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_api_binding")
    public void itemBindingValidatesInputsPrefersComponentsAndRestoresOnUnregister(GameTestHelper helper) {
        RegistryAccess access = helper.getLevel().registryAccess();
        ResourceLocation unknownGun = id("gametest_missing_gun");
        ResourceLocation unknownPlugin = id("gametest_missing_plugin");

        expectIllegalArgument(helper, "gun binding for air",
                () -> ModularShootAPI.registerGunItem(Items.AIR, BLOOD_SWORD));
        expectIllegalArgument(helper, "gun binding for an unknown definition id",
                () -> ModularShootAPI.registerGunItem(Items.STICK, unknownGun));
        expectIllegalArgument(helper, "plugin binding for air",
                () -> ModularShootAPI.registerPluginItem(Items.AIR, FRAGMENT_METAL));
        expectIllegalArgument(helper, "plugin binding for an unknown definition id",
                () -> ModularShootAPI.registerPluginItem(Items.MUSIC_DISC_11, unknownPlugin));

        RegistrationHandle gunBinding = null;
        RegistrationHandle pluginBinding = null;
        try {
            gunBinding = ModularShootAPI.registerGunItem(Items.STICK, BLOOD_SWORD);
            ItemStack bareStick = new ItemStack(Items.STICK);
            helper.assertTrue(!bareStick.has(ModularShootDataComponents.GUN_DATA.get()),
                    "a bare bound item carries no gun_data component");
            helper.assertTrue(BLOOD_SWORD.equals(ModularShootAPI.resolveGunId(bareStick, access).orElse(null)),
                    "a bare bound item resolves through its registered item key to the bound gun id");
            helper.assertTrue(ModularShootAPI.isGun(bareStick, access), "a bare bound item is recognized as a gun");

            ApiResult<ItemStack> peachStack = ModularShootAPI.createGunStack(PEACHWOOD_SWORD, access);
            helper.assertTrue(peachStack.isSuccess(), "peachwood_sword must exist in bundled data: " + peachStack);
            ItemStack componentStack = new ItemStack(Items.STICK);
            componentStack.applyComponents(peachStack.orElseThrow().getComponents());
            helper.assertTrue(componentStack.has(ModularShootDataComponents.GUN_DATA.get()),
                    "the copied component patch carries gun_data");
            helper.assertTrue(PEACHWOOD_SWORD.equals(ModularShootAPI.resolveGunId(componentStack, access).orElse(null)),
                    "gun_data component wins over the item's binding to blood_sword");
            helper.assertTrue(PEACHWOOD_SWORD.equals(ModularShootAPI.getGunId(componentStack).orElse(null)),
                    "the component-only degraded query also reports the component gun id");

            pluginBinding = ModularShootAPI.registerPluginItem(Items.MUSIC_DISC_11, FRAGMENT_METAL);
            ItemStack bareDisc = new ItemStack(Items.MUSIC_DISC_11);
            helper.assertTrue(FRAGMENT_METAL.equals(ModularShootAPI.resolvePluginId(bareDisc, access).orElse(null)),
                    "a bare bound item resolves its plugin id through the real item key");
            ApiResult<ItemStack> huntingStack = ModularShootAPI.createPluginStack(FRAGMENT_HUNTING, access);
            helper.assertTrue(huntingStack.isSuccess(), "fragment_hunting stack must be creatable: " + huntingStack);
            ItemStack componentPlugin = new ItemStack(Items.MUSIC_DISC_11);
            componentPlugin.applyComponents(huntingStack.orElseThrow().getComponents());
            helper.assertTrue(FRAGMENT_HUNTING.equals(ModularShootAPI.resolvePluginId(componentPlugin, access).orElse(null)),
                    "plugin_data component wins over the item's binding to fragment_metal");

            pluginBinding.unregister();
            pluginBinding = null;
            helper.assertTrue(ModularShootAPI.resolvePluginId(new ItemStack(Items.MUSIC_DISC_11), access).isEmpty(),
                    "unregistering the plugin binding restores the plain item");
            gunBinding.unregister();
            gunBinding = null;
            helper.assertTrue(ModularShootAPI.resolveGunId(new ItemStack(Items.STICK), access).isEmpty(),
                    "unregistering the gun binding restores the plain item");
            helper.assertTrue(!ModularShootAPI.isGun(new ItemStack(Items.STICK), access),
                    "an unbound plain item is no longer recognized as a gun");
            helper.succeed();
        } finally {
            if (pluginBinding != null) {
                pluginBinding.unregister();
            }
            if (gunBinding != null) {
                gunBinding.unregister();
            }
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_api_getstate")
    @SuppressWarnings("removal")
    public void getStateBackfillsGunDataAndReportsMissingDefinitionAndNonGunCodes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        RegistrationHandle backfillBinding = null;
        RegistrationHandle staleBinding = null;
        try {
            expectError(helper, ApiErrorCode.GUN_NOT_FOUND,
                    ModularShootAPI.createGunStack(id("gametest_missing_gun"), access), "unknown gun definition");
            expectError(helper, ApiErrorCode.PLUGIN_NOT_FOUND,
                    ModularShootAPI.createPluginStack(id("gametest_missing_plugin"), access), "unknown plugin definition");
            expectError(helper, ApiErrorCode.GUN_NOT_FOUND,
                    ModularShootAPI.createGunStack(BLOOD_SWORD, RegistryAccess.EMPTY), "unavailable registry view");

            ItemStack apple = new ItemStack(Items.APPLE);
            expectError(helper, ApiErrorCode.NOT_A_GUN, ModularShootAPI.getState(apple, player), "non-gun stack");
            helper.assertTrue(!apple.has(ModularShootDataComponents.GUN_DATA.get()),
                    "a failed getState on a non-gun must not attach gun_data");

            backfillBinding = ModularShootAPI.registerGunItem(Items.STICK, BLOOD_SWORD);
            ItemStack gun = new ItemStack(Items.STICK);
            helper.assertTrue(!gun.has(ModularShootDataComponents.GUN_DATA.get()),
                    "setup uses a bound item without gun_data");
            ApiResult<GunState> first = ModularShootAPI.getState(gun, player);
            helper.assertTrue(first.isSuccess(), "a recognized bound gun without gun_data is backfilled: " + first);
            helper.assertTrue(gun.has(ModularShootDataComponents.GUN_DATA.get()),
                    "getState must attach gun_data to the passed stack");
            GunData attached = gun.get(ModularShootDataComponents.GUN_DATA.get());
            helper.assertTrue(BLOOD_SWORD.equals(attached.gunId()), "backfilled gun_data names the bound gun definition");
            long revision = first.orElseThrow().revision();
            ApiResult<GunState> second = ModularShootAPI.getState(gun, player);
            helper.assertTrue(second.isSuccess(), "a repeated getState on the backfilled stack must succeed: " + second);
            helper.assertTrue(second.orElseThrow().revision() == revision,
                    "a repeated getState is stable and does not rewrite the backfilled data");
            helper.assertTrue(gun.get(ModularShootDataComponents.GUN_DATA.get()) == attached,
                    "the second getState keeps the same gun_data instance");

            ResourceLocation featherId = BuiltInRegistries.ITEM.getKey(Items.FEATHER);
            staleBinding = GunItemBindingRegistry.registerBinding(featherId,
                    new GunItemBinding(featherId, id("gametest_stale_gun")));
            ItemStack stale = new ItemStack(Items.FEATHER);
            helper.assertTrue(ModularShootAPI.isGun(stale, access), "a stale binding still recognizes the item as a gun");
            ApiResult<GunState> staleState = ModularShootAPI.getState(stale, player);
            helper.assertTrue(staleState.isSuccess(),
                    "a recognized bound gun without gun_data is backfilled even when its definition is missing: " + staleState);
            GunData staleAttached = stale.get(ModularShootDataComponents.GUN_DATA.get());
            helper.assertTrue(staleAttached != null && id("gametest_stale_gun").equals(staleAttached.gunId()),
                    "the backfilled gun_data names the stale binding's gun id");
            helper.succeed();
        } finally {
            if (staleBinding != null) {
                staleBinding.unregister();
            }
            if (backfillBinding != null) {
                backfillBinding.unregister();
            }
            server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp08_api_client_sync")
    @SuppressWarnings("removal")
    public void syncedClientGunStateIsEmptyOnDedicatedServer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        try {
            ApiResult<ItemStack> created = ModularShootAPI.createGunStack(BLOOD_SWORD, level.registryAccess());
            helper.assertTrue(created.isSuccess(), "setup must create a real gun stack: " + created);
            ItemStack gun = created.orElseThrow();
            GunData before = gun.get(ModularShootDataComponents.GUN_DATA.get());
            player.getInventory().selected = 0;
            player.getInventory().setItem(0, gun);
            helper.assertTrue(!player.isLocalPlayer(), "GameTest uses a server player");
            helper.assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                    "a server-side call must not expose a client-synchronized gun state view");
            helper.assertTrue(gun.get(ModularShootDataComponents.GUN_DATA.get()) == before,
                    "the server-side lookup must not replace or attach gun data");
            helper.succeed();
        } finally {
            server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_api_typed_state")
    @SuppressWarnings("removal")
    public void typedStateWritesValidateInputsAndBecomeVisibleThroughGetState(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
        ResourceLocation intStateId = id("gametest_contract_int");
        ResourceLocation playerStateId = id("gametest_contract_player_flag");
        ResourceLocation unknownStateId = id("gametest_contract_unknown");
        RegistrationHandle intState = null;
        RegistrationHandle playerState = null;
        try {
            StateDisplay display = StateDisplay.of("contract", Optional.of("#FFFFFF"));
            intState = DefinitionResolver.registerJavaApi(DefinitionResolver.STATES, intStateId,
                    StateDefinition.of(StateDomain.GUN, StateValueType.INT, display));
            playerState = DefinitionResolver.registerJavaApi(DefinitionResolver.STATES, playerStateId,
                    StateDefinition.of(StateDomain.PLAYER, StateValueType.BOOLEAN, display));

            ApiResult<ItemStack> created = ModularShootAPI.createGunStack(BLOOD_SWORD, access);
            helper.assertTrue(created.isSuccess(), "blood_sword stack must be creatable: " + created);
            ItemStack gun = created.orElseThrow();
            ApiResult<GunState> opened = ModularShootAPI.getState(gun, player);
            helper.assertTrue(opened.isSuccess(), "getState must succeed on a created gun: " + opened);
            GunState state = opened.orElseThrow();
            helper.assertTrue(state.getInt(intStateId) == 0, "an unwritten registered INT state reads its zero default");
            helper.assertTrue(!state.hasState(intStateId), "the zero default is not stored as an explicit value");

            ApiResult<Void> legal = state.setTypedValue(intStateId, StateValueType.INT, 42);
            helper.assertTrue(legal.isSuccess(), "a legal typed write must succeed: " + legal);
            helper.assertTrue(state.getInt(intStateId) == 42, "the legal write is visible on the same view");
            helper.assertTrue(state.hasState(intStateId), "the legal write is stored");
            ApiResult<GunState> reread = ModularShootAPI.getState(gun, player);
            helper.assertTrue(reread.isSuccess(), "getState after a write must succeed: " + reread);
            helper.assertTrue(reread.orElseThrow().getInt(intStateId) == 42, "the legal write is visible through getState");

            expectError(helper, ApiErrorCode.STATE_NOT_REGISTERED,
                    state.setTypedValue(unknownStateId, StateValueType.INT, 7), "unknown state id");
            expectError(helper, ApiErrorCode.TYPE_MISMATCH,
                    state.setTypedValue(intStateId, StateValueType.STRING, "wrong type"), "registered INT written as STRING");
            expectError(helper, ApiErrorCode.INVALID_VALUE,
                    state.setTypedValue(intStateId, StateValueType.INT, "not-an-int"), "INT state with a String value");
            expectError(helper, ApiErrorCode.INVALID_VALUE,
                    state.setTypedValue(intStateId, StateValueType.INT, null), "INT state with a null value");
            expectError(helper, ApiErrorCode.WRONG_DOMAIN,
                    state.setTypedValue(playerStateId, StateValueType.BOOLEAN, true), "player-domain state on a gun view");
            helper.assertTrue(state.getInt(intStateId) == 42, "rejected writes leave the stored value unchanged");
            helper.assertTrue(reread.orElseThrow().getInt(intStateId) == 42, "rejected writes do not persist changes");
            helper.succeed();
        } finally {
            if (playerState != null) {
                playerState.unregister();
            }
            if (intState != null) {
                intState.unregister();
            }
            server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "wp07_api_snapshot")
    public void bulletSnapshotsAreImmutableIndependentAndCopiedOnFire(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess access = level.registryAccess();
        ResourceLocation statId = id("gametest_snapshot_stat");
        ResourceLocation traitId = id("gametest_snapshot_trait");

        BulletSnapshotBuilder builder = ModularShootAPI.createBulletSnapshot();
        builder.stat(statId, 12.5).trait(traitId, true);
        BulletSnapshot built = builder.build(access);
        helper.assertTrue(built.getStat(statId) == 12.5, "the built snapshot reads the stat set on the builder");
        helper.assertTrue(built.getTrait(traitId), "the built snapshot reads the trait set on the builder");
        builder.stat(statId, 99.0).trait(traitId, false);
        helper.assertTrue(built.getStat(statId) == 12.5, "mutating the builder after build must not change the built snapshot");
        helper.assertTrue(built.getTrait(traitId), "mutating the builder after build must not clear the built trait");
        expectUnsupported(helper, "built snapshot getStats()", () -> built.getStats().put(statId, 1.0));
        expectUnsupported(helper, "built snapshot getTraits()", () -> built.getTraits().put(traitId, false));

        BulletSnapshot copy = built.copy();
        helper.assertTrue(copy instanceof MutableBulletSnapshot, "the concrete copy exposes the controlled writable view");
        MutableBulletSnapshot writableCopy = (MutableBulletSnapshot) copy;
        writableCopy.setStat(statId, 7.5);
        writableCopy.setTrait(traitId, false);
        helper.assertTrue(built.getStat(statId) == 12.5 && built.getTrait(traitId),
                "modifying the copy leaves the original snapshot unchanged");
        helper.assertTrue(copy.getStat(statId) == 7.5 && !copy.getTrait(traitId), "the copy carries its own modified values");

        builder.stat(statId, 20.0).trait(traitId, true);
        BulletSnapshot toFire = builder.build(access);
        BulletHandle handle = null;
        try {
            ApiResult<BulletHandle> fired = ModularShootAPI.fireBullet(level,
                    helper.absoluteVec(new Vec3(0.5, 30.0, 0.5)), new Vec3(0.0, 1.0, 0.0), toFire, null);
            helper.assertTrue(fired.isSuccess(), "firing a snapshot through the public API must succeed: " + fired);
            handle = fired.orElseThrow();
            BulletSnapshot owned = handle.getSnapshot();
            helper.assertTrue(owned.getStat(statId) == 20.0, "the registered bullet carries the snapshot stat at fire time");
            helper.assertTrue(owned.getTrait(traitId), "the registered bullet carries the snapshot trait at fire time");
            builder.stat(statId, 999.0).trait(traitId, false);
            helper.assertTrue(toFire instanceof MutableBulletSnapshot, "the built snapshot concrete type is mutable by its owner");
            MutableBulletSnapshot callerView = (MutableBulletSnapshot) toFire;
            callerView.setStat(statId, -50.0);
            callerView.setTrait(traitId, false);
            helper.assertTrue(owned.getStat(statId) == 20.0,
                    "the in-flight bullet keeps its own stat copy after the caller mutates its snapshot");
            helper.assertTrue(owned.getTrait(traitId),
                    "the in-flight bullet keeps its own trait copy after the caller mutates its snapshot");
            expectUnsupported(helper, "in-flight bullet getStats()", () -> owned.getStats().put(statId, 1.0));
            expectUnsupported(helper, "in-flight bullet getTraits()", () -> owned.getTraits().put(traitId, false));
            helper.succeed();
        } finally {
            if (handle != null) {
                BulletManager.get(level).removeBullet(handle.getBulletId(), RemoveReason.MANUAL);
            }
        }
    }
}
