package org.yanbwe.modularshoot.api;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Context passed to {@link TooltipSection#render}.
 */
public record TooltipSectionContext(
        ItemStack stack,
        @Nullable Player player,
        RegistryAccess registryAccess,
        boolean advanced) {
}
