package org.yanbwe.modularshoot.api;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Successful plugin installation outcome. Both stacks are detached copies:
 * {@code installedGun} carries the new gun data and {@code consumedPlugin}
 * is the plugin stack after consuming one item.
 */
public record InstallOutcome(
        ItemStack installedGun,
        ItemStack consumedPlugin,
        ResourceLocation pluginId,
        ResourceLocation installedTypeId) {
    public InstallOutcome {
        Objects.requireNonNull(installedGun, "installedGun");
        Objects.requireNonNull(consumedPlugin, "consumedPlugin");
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(installedTypeId, "installedTypeId");
    }
}
