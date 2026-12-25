package org.yanbwe.modularshoot.apiimpl;

import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.GunDataView;
import org.yanbwe.modularshoot.api.GunState;
import org.yanbwe.modularshoot.client.ClientGunDataStore;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;

/**
 * Client-only lookup behind {@link ApiRuntimeImpl#getSyncedClientGunState(Player)}.
 * Kept separate so dedicated-server calls never load the client gun-data store.
 */
final class ClientSyncedGunStateAccess {

    private ClientSyncedGunStateAccess() {
    }

    static Optional<GunState> read(Player player) {
        ClientGunDataStore store = ClientGunDataStore.getInstance();
        if (!store.hasSyncData()) {
            return Optional.empty();
        }
        UUID syncedGun = store.getGunInstanceUuid();
        if (syncedGun == null) {
            return Optional.empty();
        }
        ItemStack mainHand = player.getMainHandItem();
        GunDataView mainHandData = mainHand.get(ModularShootDataComponents.GUN_DATA.get());
        if (mainHandData == null || !syncedGun.equals(mainHandData.gunInstanceUuid())) {
            return Optional.empty();
        }
        if (store.getHotbarSlot() != player.getInventory().selected) {
            return Optional.empty();
        }
        CompoundTag syncedState = store.getState();
        if (syncedState == null) {
            return Optional.empty();
        }
        return Optional.of(org.yanbwe.modularshoot.state.GunState.of(syncedState, player.registryAccess()));
    }
}
