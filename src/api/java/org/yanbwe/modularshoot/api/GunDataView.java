package org.yanbwe.modularshoot.api;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.component.PluginInstance;

/**
 * Read-only view of the per-gun data component.
 */
public interface GunDataView {
    ResourceLocation gunId();

    UUID gunInstanceUuid();

    List<PluginInstance> installedPlugins();

    int modifierVersion();

    CompoundTag state();

    long revision();
}
