package org.yanbwe.modularshoot.api;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * Successful plugin removal outcome.
 *
 * @param pluginId     the removed plugin definition id
 * @param instanceUuid the removed plugin instance uuid
 */
public record UninstallOutcome(ResourceLocation pluginId, UUID instanceUuid) {
}
