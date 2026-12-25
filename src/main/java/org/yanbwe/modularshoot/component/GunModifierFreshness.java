package org.yanbwe.modularshoot.component;

import java.util.Objects;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;

/**
 * Generation-based freshness check for a gun stack's stored attribute
 * modifiers.
 *
 * <p>{@link GunData#definitionGeneration()} records the
 * {@link DefinitionGeneration} at which the stack's {@code ATTRIBUTE_MODIFIERS}
 * component was last computed. When the definition layer advanced (datapack
 * reload, Java API registration change) the stored modifiers are stale; the
 * next read recomputes them from the current definitions and records the new
 * generation. Guns sitting in a chest, a shulker box, an item entity or an
 * offline player's inventory therefore refresh naturally on their next read
 * instead of depending on an online-inventory scan at reload time.</p>
 *
 * <p><b>No write when fresh.</b> When the recorded generation equals the
 * current one, nothing is written: neither the {@code ATTRIBUTE_MODIFIERS}
 * component nor the {@link GunData#revision()} changes. A tooltip read of a
 * fresh gun is therefore side-effect free, and the tooltip cache key stays
 * stable.</p>
 *
 * <p><b>Server vs. display refresh.</b> {@link #ensureGunModifiersFresh}
 * is the authoritative server-side refresh: it also increments
 * {@code modifierVersion} (the anti-cheat version the client sends with its
 * shoot packets) so a client holding stale modifiers is forced to resync; the
 * server fire path calls {@code GunSyncService.syncToPlayer} when a refresh
 * happened. {@link #ensureGunModifiersFreshForDisplay} is the client-side
 * tooltip variant: it recomputes the local copy's modifiers for display and
 * records the local generation, but leaves {@code modifierVersion} untouched
 * so the client's shoot packets keep matching the server's gun data.</p>
 */
public final class GunModifierFreshness {

    private GunModifierFreshness() {
    }

    /**
     * Returns whether the given gun data's stored modifiers were computed at
     * the current definition generation.
     *
     * @param gunData the gun data to inspect; must not be {@code null}
     * @return {@code true} when no refresh is needed
     */
    public static boolean isFresh(GunData gunData) {
        Objects.requireNonNull(gunData, "gunData");
        return gunData.definitionGeneration() == DefinitionGeneration.current();
    }

    /**
     * Server-authoritative freshness check: when the stack's gun data is stale
     * relative to {@link DefinitionGeneration#current()}, recompute
     * {@code ATTRIBUTE_MODIFIERS} from the current definitions, increment
     * {@code modifierVersion}, record the current generation and bump
     * {@code revision}.
     *
     * @param stack          the gun stack to check (mutated only when stale)
     * @param registryAccess the runtime registry view
     * @return {@code true} when a refresh was performed; {@code false} when the
     *         stack carries no gun data or was already fresh (no write at all)
     */
    public static boolean ensureGunModifiersFresh(ItemStack stack, RegistryAccess registryAccess) {
        return refreshIfStale(stack, registryAccess, true);
    }

    /**
     * Client-side display variant used by tooltip building: recomputes the
     * local stack copy's {@code ATTRIBUTE_MODIFIERS} when stale and records the
     * local generation, without touching {@code modifierVersion}.
     *
     * @param stack          the gun stack to check (mutated only when stale)
     * @param registryAccess the runtime registry view
     * @return {@code true} when a refresh was performed
     */
    public static boolean ensureGunModifiersFreshForDisplay(ItemStack stack, RegistryAccess registryAccess) {
        return refreshIfStale(stack, registryAccess, false);
    }

    /**
     * Records that the stack's {@code ATTRIBUTE_MODIFIERS} were just recomputed
     * from the current definitions by another refresh path (the login inventory
     * scan of {@code AttributeModifierService.refreshGunModifiersInInventory}),
     * without recomputing them a second time. When the recorded generation is
     * stale the gun data is replaced with the current generation,
     * {@code modifierVersion + 1} and a fresh revision; fresh stacks are not
     * written at all.
     *
     * <p>Callers must only invoke this right after the stack's modifiers were
     * actually refreshed.</p>
     *
     * @param stack the gun stack whose modifiers were just refreshed
     * @return {@code true} when a stale generation stamp was recorded
     */
    public static boolean recordModifiersRefreshed(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        GunData gunData = stack.get(ModularShootDataComponents.GUN_DATA.get());
        if (gunData == null) {
            return false;
        }
        long currentGeneration = DefinitionGeneration.current();
        if (gunData.definitionGeneration() == currentGeneration) {
            return false;
        }
        stack.set(ModularShootDataComponents.GUN_DATA.get(), new GunData(
                gunData.gunId(),
                gunData.gunInstanceUuid(),
                gunData.installedPlugins(),
                gunData.modifierVersion() + 1,
                gunData.state(),
                0L,
                currentGeneration));
        return true;
    }

    /**
     * Re-applies a just-refreshed gun's item attribute modifiers to the entity
     * holding it, without waiting for vanilla's next equipment-change tick.
     *
     * <p>Vanilla mounts {@code ATTRIBUTE_MODIFIERS} from the equipped stack only
     * when it detects an equipment change at the end of the entity tick. A gun
     * whose modifiers were recomputed in place (datapack reload, Java API change)
     * would therefore still contribute its previous values for the rest of that
     * tick, including the shot that triggered the refresh. This helper mirrors
     * vanilla's re-application for one slot: the previous stack's modifiers are
     * removed by their ids and the refreshed stack's modifiers are added as
     * transient modifiers. For {@code AttributeMount.PLAYER} guns both stacks
     * carry no item modifiers, so this is a no-op (their modifiers are mounted by
     * the declaring mod).</p>
     *
     * @param entity the entity whose attributes must reflect the refreshed stack
     * @param slot   the equipment slot the refreshed stack is mounted in
     * @param before a copy of the stack taken before the refresh
     * @param after  the refreshed stack
     */
    public static void reapplyEquipmentModifiers(LivingEntity entity, EquipmentSlot slot,
                                                 ItemStack before, ItemStack after) {
        AttributeMap attributes = entity.getAttributes();
        before.forEachModifier(slot, (attribute, modifier) -> {
            AttributeInstance instance = attributes.getInstance(attribute);
            if (instance != null) {
                instance.removeModifier(modifier);
            }
        });
        after.forEachModifier(slot, (attribute, modifier) -> {
            AttributeInstance instance = attributes.getInstance(attribute);
            if (instance != null) {
                instance.removeModifier(modifier.id());
                instance.addTransientModifier(modifier);
            }
        });
    }

    private static boolean refreshIfStale(ItemStack stack, RegistryAccess registryAccess, boolean bumpModifierVersion) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(registryAccess, "registryAccess");
        GunData gunData = stack.get(ModularShootDataComponents.GUN_DATA.get());
        if (gunData == null) {
            return false;
        }
        long currentGeneration = DefinitionGeneration.current();
        if (gunData.definitionGeneration() == currentGeneration) {
            return false;
        }
        AttributeModifierService.refreshModifiers(stack, registryAccess);
        int newModifierVersion = bumpModifierVersion ? gunData.modifierVersion() + 1 : gunData.modifierVersion();
        GunData refreshed = new GunData(
                gunData.gunId(),
                gunData.gunInstanceUuid(),
                gunData.installedPlugins(),
                newModifierVersion,
                gunData.state(),
                0L,
                currentGeneration);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), refreshed);
        return true;
    }
}
