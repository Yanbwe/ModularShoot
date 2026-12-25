package org.yanbwe.modularshoot.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * Immutable snapshot of a gun definition's sound bindings.
 */
public final class GunSoundsView {
    private final Map<String, ResourceLocation> sounds;
    private final Float soundRange;

    public GunSoundsView(Map<String, ResourceLocation> sounds, Float soundRange) {
        this.sounds = Collections.unmodifiableMap(new LinkedHashMap<>(sounds));
        this.soundRange = soundRange;
    }

    public Map<String, ResourceLocation> asMap() {
        return sounds;
    }

    public Optional<ResourceLocation> get(String slot) {
        return Optional.ofNullable(sounds.get(slot));
    }

    public Optional<Float> range() {
        return Optional.ofNullable(soundRange);
    }
}
