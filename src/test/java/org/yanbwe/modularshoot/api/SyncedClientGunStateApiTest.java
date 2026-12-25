package org.yanbwe.modularshoot.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.client.ClientGunDataStore;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.network.GunSyncS2CPacket;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.state.StateDefinition;
import org.yanbwe.modularshoot.state.StateDisplay;
import org.yanbwe.modularshoot.state.StateDomain;
import org.yanbwe.modularshoot.state.StateValueType;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Headless contract tests for {@link ModularShootAPI#getSyncedClientGunState(Player)}.
 * The real client gun-data store and the real API runtime are used with a local
 * client-side player fixture; no rendering client or network connection is needed.
 */
class SyncedClientGunStateApiTest {

    private static final ResourceLocation GUN_ID = id("client_sync_gun");
    private static final ResourceLocation S_INT = id("client_sync_int");
    private static final ResourceLocation S_LONG = id("client_sync_long");
    private static final ResourceLocation S_DOUBLE = id("client_sync_double");
    private static final ResourceLocation S_FLOAT = id("client_sync_float");
    private static final ResourceLocation S_BOOLEAN = id("client_sync_boolean");
    private static final ResourceLocation S_STRING = id("client_sync_string");
    private static final ResourceLocation S_UUID = id("client_sync_uuid");
    private static final ResourceLocation UNKNOWN_STATE = id("client_sync_unknown");
    private static final UUID STATE_UUID = UUID.fromString("00000000-0000-0000-0000-000000000123");
    private static final UUID OTHER_STATE_UUID = UUID.fromString("00000000-0000-0000-0000-000000000456");
    private static final int SELECTED_SLOT = 4;
    private static final int FIRST_SLOT = 2;
    private static final int COPIED_TWIN_SLOT = 6;

    private TestRegistryAccess access;
    private Player player;
    private TestGun gunFixture;
    private ItemStack gun;
    private UUID gunUuid;
    private ClientGunDataStore store;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static void registerState(TestRegistryAccess access, ResourceLocation stateId,
            StateValueType type, Object defaultValue) {
        access.register(ModularShootRegistries.STATES_KEY, stateId, new StateDefinition(
                StateDomain.GUN, type, defaultValue,
                StateDisplay.of("client_sync", Optional.of("#FFFFFF")), List.of()));
    }

    @BeforeEach
    void setUp() {
        store = ClientGunDataStore.getInstance();
        store.clear();
        access = TestRegistryAccess.create();
        registerState(access, S_INT, StateValueType.INT, 0);
        registerState(access, S_LONG, StateValueType.LONG, 0L);
        registerState(access, S_DOUBLE, StateValueType.DOUBLE, 0.0d);
        registerState(access, S_FLOAT, StateValueType.FLOAT, 0.0f);
        registerState(access, S_BOOLEAN, StateValueType.BOOLEAN, false);
        registerState(access, S_STRING, StateValueType.STRING, "");
        registerState(access, S_UUID, StateValueType.UUID, null);
        gunFixture = TestGun.create(GUN_ID).register(access);
        player = TestPlayer.createLocalClient(access);
        gun = createGun();
        gunUuid = gunUuid(gun);
    }

    @AfterEach
    void tearDown() {
        store.clear();
    }

    private ItemStack createGun() {
        return gunFixture.stack();
    }

    private static UUID gunUuid(ItemStack stack) {
        return ModularShootAPI.getGunData(stack).orElseThrow().gunInstanceUuid();
    }

    private static void hold(Player target, ItemStack stack, int slot) {
        target.getInventory().selected = slot;
        target.getInventory().setItem(slot, stack);
    }

    private void sync(UUID snapshotGun, int snapshotSlot, CompoundTag state) {
        store.handleSync(GunSyncS2CPacket.full(snapshotGun, snapshotSlot, List.of(), 3, state));
    }

    /** Seeds every supported state type through the writable API and returns a detached snapshot copy. */
    private CompoundTag writeSyncedState() {
        GunState writable = ModularShootAPI.getState(gun, player).orElseThrow();
        assertTrue(writable.setInt(S_INT, 37).isSuccess(), "seed int state");
        assertTrue(writable.setLong(S_LONG, 8_000_000_000L).isSuccess(), "seed long state");
        assertTrue(writable.setDouble(S_DOUBLE, 1.25d).isSuccess(), "seed double state");
        assertTrue(writable.setFloat(S_FLOAT, 2.5f).isSuccess(), "seed float state");
        assertTrue(writable.setBoolean(S_BOOLEAN, true).isSuccess(), "seed boolean state");
        assertTrue(writable.setString(S_STRING, "synced-value").isSuccess(), "seed string state");
        assertTrue(writable.setUuid(S_UUID, STATE_UUID).isSuccess(), "seed uuid state");
        return ModularShootAPI.getGunData(gun).orElseThrow().state().copy();
    }

    private static void assertSyncedValues(GunState view) {
        assertEquals(37, view.getInt(S_INT), "int getter reads the synchronized state");
        assertEquals(8_000_000_000L, view.getLong(S_LONG), "long getter reads the synchronized state");
        assertEquals(1.25d, view.getDouble(S_DOUBLE), "double getter reads the synchronized state");
        assertEquals(2.5f, view.getFloat(S_FLOAT), "float getter reads the synchronized state");
        assertTrue(view.getBoolean(S_BOOLEAN), "boolean getter reads the synchronized state");
        assertEquals("synced-value", view.getString(S_STRING), "string getter reads the synchronized state");
        assertEquals(STATE_UUID, view.getUuid(S_UUID), "uuid getter reads the synchronized state");
    }

    private static void assertReadOnly(ApiResult<?> result, String operation) {
        assertTrue(result.isFailure(), operation + " must fail on a synchronized snapshot view");
        assertEquals(ApiErrorCode.READ_ONLY, result.errorCode(), operation + " must report READ_ONLY");
    }

    private static GunState requireView(Player target) {
        Optional<GunState> view = ModularShootAPI.getSyncedClientGunState(target);
        assertTrue(view.isPresent(), "a matching synchronized snapshot must be readable");
        return view.orElseThrow();
    }

    @Test
    void matchingSnapshotIsReadableAndReturnsSyncedValuesInsteadOfLocalState() {
        CompoundTag synced = writeSyncedState();
        hold(player, gun, SELECTED_SLOT);
        sync(gunUuid, SELECTED_SLOT, synced.copy());

        GunState view = requireView(player);
        assertSyncedValues(view);

        GunState local = ModularShootAPI.getState(gun, player).orElseThrow();
        assertTrue(local.setInt(S_INT, 999).isSuccess(), "diverge the local stack after the sync");
        assertEquals(999, local.getInt(S_INT));
        assertEquals(37, view.getInt(S_INT), "the captured view must not read the diverged stack");
        assertSyncedValues(requireView(player));
    }

    @Test
    void everyTypedWriteAndClearReturnsReadOnlyWithoutChangingSnapshotOrStack() {
        CompoundTag synced = writeSyncedState();
        hold(player, gun, SELECTED_SLOT);
        sync(gunUuid, SELECTED_SLOT, synced.copy());
        GunState view = requireView(player);

        GunData stackDataBefore = gun.get(ModularShootDataComponents.GUN_DATA.get());
        CompoundTag stackStateBefore = stackDataBefore.state().copy();
        CompoundTag storeTag = store.getState();
        CompoundTag storeStateBefore = storeTag.copy();
        UUID snapshotGunBefore = store.getGunInstanceUuid();
        int snapshotSlotBefore = store.getHotbarSlot();

        assertReadOnly(view.setInt(S_INT, 100), "setInt");
        assertReadOnly(view.setLong(S_LONG, 100L), "setLong");
        assertReadOnly(view.setDouble(S_DOUBLE, 9.5d), "setDouble");
        assertReadOnly(view.setFloat(S_FLOAT, 9.5f), "setFloat");
        assertReadOnly(view.setBoolean(S_BOOLEAN, false), "setBoolean");
        assertReadOnly(view.setString(S_STRING, "changed"), "setString");
        assertReadOnly(view.setUuid(S_UUID, OTHER_STATE_UUID), "setUuid");
        assertReadOnly(view.setTypedValue(S_INT, StateValueType.INT, 100), "setTypedValue");
        assertReadOnly(view.setTypedValue(S_UUID, StateValueType.UUID, null), "setTypedValue(null UUID)");
        assertReadOnly(view.clearState(S_INT), "clearState");
        assertReadOnly(view.clearState(UNKNOWN_STATE), "clearState(unknown)");

        assertSame(storeTag, store.getState(), "rejected writes must not replace the synchronized state tag");
        assertEquals(storeStateBefore, store.getState(), "rejected writes must not change synchronized values");
        assertSame(stackDataBefore, gun.get(ModularShootDataComponents.GUN_DATA.get()),
                "rejected writes must not replace the item stack's gun data");
        assertEquals(stackStateBefore, stackDataBefore.state(), "rejected writes must not change the item stack");
        assertEquals(snapshotGunBefore, store.getGunInstanceUuid());
        assertEquals(snapshotSlotBefore, store.getHotbarSlot());
        assertTrue(store.hasSyncData(), "rejected writes must keep the snapshot active");
        assertSyncedValues(view);
        assertSyncedValues(requireView(player));
    }

    @Test
    void noFullSyncReturnsEmptyInsteadOfLocalState() {
        CompoundTag synced = writeSyncedState();
        hold(player, gun, SELECTED_SLOT);
        assertFalse(store.hasSyncData());

        assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                "without a synchronized snapshot the local stack state must not be returned");

        store.handleSync(GunSyncS2CPacket.statePatch(gunUuid, SELECTED_SLOT, synced.copy(), List.of()));
        assertFalse(store.hasSyncData(), "a patch without a full baseline must not establish a snapshot");
        assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                "a patch without a full baseline must not produce a view");
    }

    @Test
    void uuidMismatchAfterSwitchingToAnotherGunReturnsEmptyNotThePreviousGun() {
        CompoundTag synced = writeSyncedState();
        hold(player, gun, SELECTED_SLOT);
        sync(gunUuid, SELECTED_SLOT, synced.copy());
        assertSyncedValues(requireView(player));

        ItemStack replacement = createGun();
        UUID replacementUuid = gunUuid(replacement);
        assertNotEquals(gunUuid, replacementUuid, "a newly created gun must have its own instance UUID");
        hold(player, replacement, SELECTED_SLOT);

        assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                "the snapshot of the previous gun must not be returned for a different gun UUID");
        assertTrue(store.hasSyncData(), "a mismatched lookup must not clear the synchronized snapshot");

        hold(player, gun, SELECTED_SLOT);
        assertSyncedValues(requireView(player));
    }

    @Test
    void hotbarSlotMismatchReturnsEmptyForACopiedGunWithTheSameUuid() {
        CompoundTag synced = writeSyncedState();
        hold(player, gun, FIRST_SLOT);
        sync(gunUuid, FIRST_SLOT, synced.copy());
        assertSyncedValues(requireView(player));

        ItemStack copiedTwin = gun.copy();
        assertEquals(gunUuid, gunUuid(copiedTwin), "a copied gun shares its instance UUID");
        hold(player, copiedTwin, COPIED_TWIN_SLOT);

        assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                "the same UUID in another selected hotbar slot must not reuse the snapshot");
        assertTrue(store.hasSyncData(), "a slot mismatch must not clear the synchronized snapshot");

        hold(player, gun, FIRST_SLOT);
        assertSyncedValues(requireView(player));
    }

    @Test
    void gunInOffhandDoesNotMatchTheMainHandSnapshot() {
        CompoundTag synced = writeSyncedState();
        ItemStack apple = new ItemStack(Items.APPLE);
        hold(player, apple, SELECTED_SLOT);
        player.setItemSlot(EquipmentSlot.OFFHAND, gun);
        sync(gunUuid, SELECTED_SLOT, synced.copy());

        assertSame(apple, player.getMainHandItem(), "the main hand must hold the non-gun item");
        assertSame(gun, player.getOffhandItem(), "the matching gun must only be in the offhand");
        assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                "an offhand gun must not be read as the main-hand gun");
        assertFalse(apple.has(ModularShootDataComponents.GUN_DATA.get()),
                "a rejected lookup must not attach gun_data to the main-hand item");
    }

    @Test
    void boundMainHandWithoutGunDataReturnsEmptyWithoutAttachingData() {
        CompoundTag synced = writeSyncedState();
        ItemStack bound = new ItemStack(Items.WOODEN_SHOVEL);
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(bound.getItem());
        RegistrationHandle binding = GunItemBindingRegistry.registerBinding(itemId,
                new GunItemBinding(itemId, GUN_ID));
        try {
            hold(player, bound, SELECTED_SLOT);
            sync(gunUuid, SELECTED_SLOT, synced.copy());
            assertTrue(ModularShootAPI.isGun(bound, access), "the bound item must be recognized as a gun");
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()));

            assertTrue(ModularShootAPI.getSyncedClientGunState(player).isEmpty(),
                    "a main-hand gun without gun data has no UUID to match the snapshot");
            assertFalse(bound.has(ModularShootDataComponents.GUN_DATA.get()),
                    "the read-only lookup must not lazily attach gun_data");
        } finally {
            binding.unregister();
        }
    }

    @Test
    void serverPlayerReturnsEmptyEvenWhenTheClientStoreHoldsAMatchingSnapshot() {
        CompoundTag synced = writeSyncedState();
        Player serverPlayer = TestPlayer.create(access);
        assertFalse(serverPlayer.isLocalPlayer(), "the server player fixture is not a local client player");
        assertFalse(serverPlayer.level().isClientSide(), "the server player fixture uses a server-side level");
        hold(serverPlayer, gun, SELECTED_SLOT);
        sync(gunUuid, SELECTED_SLOT, synced.copy());
        assertTrue(store.hasSyncData());

        assertTrue(ModularShootAPI.getSyncedClientGunState(serverPlayer).isEmpty(),
                "a server-side call must never read the client synchronized snapshot");
        assertTrue(store.hasSyncData(), "a server-side call must not consume the client snapshot");
    }

    @Test
    void nullPlayerIsRejected() {
        assertThrows(NullPointerException.class, () -> ModularShootAPI.getSyncedClientGunState(null));
    }
}
