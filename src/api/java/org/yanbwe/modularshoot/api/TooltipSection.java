package org.yanbwe.modularshoot.api;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Extension point for tooltip content. Sections are sorted by
 * {@link #anchor()}, then {@link #order()}, then {@link #id()}.
 */
public interface TooltipSection {
    ResourceLocation id();

    TooltipAnchor anchor();

    int order();

    List<Component> render(TooltipSectionContext context);
}
