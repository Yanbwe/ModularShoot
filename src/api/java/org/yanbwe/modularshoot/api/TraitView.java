package org.yanbwe.modularshoot.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * Immutable snapshot of the merged boolean traits of a gun stack.
 */
public final class TraitView {
    private final Map<ResourceLocation, Boolean> traits;

    public TraitView(Map<ResourceLocation, Boolean> traits) {
        this.traits = Collections.unmodifiableMap(new LinkedHashMap<>(traits));
    }

    public Map<ResourceLocation, Boolean> asMap() {
        return traits;
    }

    public boolean hasTrait(ResourceLocation traitId) {
        return Boolean.TRUE.equals(traits.get(traitId));
    }

    public boolean getTrait(ResourceLocation traitId) {
        return hasTrait(traitId);
    }
}
