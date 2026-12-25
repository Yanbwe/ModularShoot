package org.yanbwe.modularshoot.plugin;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.ApiResult;

/**
 * Functional interface for custom plugin installation validators.
 *
 * <p>Third-party mods register implementations of this interface via
 * {@link PluginValidationService#registerPluginValidator(PluginValidator)}
 * to append bespoke installation rules on top of the framework's default
 * checks (tag intersection, slot capacity, exclusive group). All registered
 * validators run <strong>after</strong> the framework default validation
 * passes; the first validator that returns a failing
 * {@link ApiResult} aborts the installation and its error message is
 * shown to the player.</p>
 *
 * <p>Implementations should be pure and side-effect free: they receive the
 * player, the gun stack, the candidate plugin id and the registry view as
 * read-only inputs and must return an {@link ApiResult} without
 * mutating the stack or any global state. The install path runs once on the
 * client side and once on the server side (each side validates
 * independently), so validators execute twice per install attempt — read
 * only synced state (e.g. persisted components) and never write any state
 * from inside a validator. Heavy work (registry lookups, NBT reads) should
 * be minimised since validators run on the server install path.</p>
 */
@FunctionalInterface
public interface PluginValidator {

    /**
     * Checks whether the given plugin may be installed on the given gun.
     *
     * @param player         the player performing (or requesting) the
     *                       installation; supplies player-state context such
     *                       as currency, permissions or cooldowns that a
     *                       validator may want to gate on
     * @param gun            the target gun item stack; carries {@code gun_data} when
     *                       it is a {@code modularshoot:gun} stack
     * @param pluginId       the candidate plugin definition id in the
     *                       {@code modularshoot:plugins} registry
     * @param registryAccess the runtime registry view; enables data-driven
     *                       validation against the plugin/type/gun
     *                       definitions
     * @return a successful {@link ApiResult} to allow installation, or a failure
     *         with an {@link org.yanbwe.modularshoot.api.ApiErrorCode} and a
     *         player-facing message to abort it
     */
    ApiResult<Void> validate(
            Player player, ItemStack gun, ResourceLocation pluginId, RegistryAccess registryAccess);
}
