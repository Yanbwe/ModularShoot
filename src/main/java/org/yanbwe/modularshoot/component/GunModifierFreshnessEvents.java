package org.yanbwe.modularshoot.component;

import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.network.GunSyncService;

/**
 * Event hooks that refresh generation-bound gun modifiers when a gun enters a
 * player's inventory from the world.
 *
 * <p>A gun lying as an item entity may have been issued before the latest
 * definition reload. On pickup the picked stack (now somewhere in the player's
 * inventory) is checked against the current definition generation through
 * {@link GunModifierFreshness#ensureGunModifiersFresh}; only stale guns are
 * recomputed and the shooter's gun data is re-synced so its next shoot packet
 * carries the matching modifier version.</p>
 *
 * <p>Guns inside chests or shulker boxes have no pickup event of their own.
 * Taking one out and equipping it in a hand posts
 * {@link LivingEquipmentChangeEvent}, handled by
 * {@link #onLivingEquipmentChange}: the stale stack is refreshed before vanilla
 * applies its item modifiers, so the first tick with the gun already uses the
 * new definition. Guns that are never equipped before being read are refreshed
 * lazily at the next read (tooltip build on the client, fire path or login scan
 * on the server).</p>
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class GunModifierFreshnessEvents {

    private GunModifierFreshnessEvents() {
    }

    /**
     * Refreshes stale guns carried by the picking player after an item entity
     * was picked up.
     *
     * @param event the post-pickup event
     */
    /**
     * Refreshes a stale gun the moment it is equipped in a hand (for example
     * taken out of a chest or a shulker box and placed in the main hand).
     *
     * <p>Vanilla posts this event before it applies the new stack's item
     * modifiers to the entity, so refreshing the live stack here makes the same
     * tick already use the new definition's values. Guns mounted on the player
     * side carry no item modifiers; refreshing them still bumps the modifier
     * version and re-syncs the gun data to the shooter.</p>
     *
     * @param event the equipment-change event
     */
    @SubscribeEvent
    public static void onLivingEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        EquipmentSlot slot = event.getSlot();
        if (slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) {
            return;
        }
        ItemStack to = event.getTo();
        if (to.isEmpty() || to.get(ModularShootDataComponents.GUN_DATA.get()) == null) {
            return;
        }
        if (GunModifierFreshness.ensureGunModifiersFresh(to, player.registryAccess())) {
            GunSyncService.syncToPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onItemEntityPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        RegistryAccess access = player.registryAccess();
        boolean refreshed = false;
        for (ItemStack stack : player.getInventory().items) {
            refreshed |= GunModifierFreshness.ensureGunModifiersFresh(stack, access);
        }
        refreshed |= GunModifierFreshness.ensureGunModifiersFresh(player.getOffhandItem(), access);
        if (refreshed) {
            GunSyncService.syncToPlayer(player);
        }
    }
}
