package org.yanbwe.modularshoot.api;

import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

/**
 * Immutable view of a resolved gun definition together with its id and source.
 */
public final class GunView {
    private final ResourceLocation id;
    private final GunDefinition definition;
    private final DefinitionSource source;

    public GunView(ResourceLocation id, GunDefinition definition, DefinitionSource source) {
        this.id = id;
        this.definition = definition;
        this.source = source;
    }

    public ResourceLocation id() {
        return id;
    }

    public DefinitionSource source() {
        return source;
    }

    public GunDefinition definition() {
        return definition;
    }

    public Optional<String> name() {
        return definition.name();
    }

    public ResourceLocation texture() {
        return definition.texture();
    }

    public Optional<ResourceLocation> shootTexture() {
        return definition.shootTexture();
    }

    public ShootTextureMode shootTextureMode() {
        return definition.shootTextureMode();
    }

    public TextureScaleMode textureScale() {
        return definition.textureScale();
    }

    public Map<ResourceLocation, Double> stats() {
        return definition.stats();
    }

    public Map<ResourceLocation, Boolean> traits() {
        return definition.traits();
    }

    public Map<ResourceLocation, Integer> slots() {
        return definition.slots();
    }

    public Map<String, ResourceLocation> sounds() {
        return definition.sounds();
    }

    public Optional<BulletStyle> bulletStyle() {
        return definition.bulletStyle();
    }

    public Map<ResourceLocation, Double> variants() {
        return definition.variants();
    }

    public Map<ResourceLocation, Double> extraValues() {
        return definition.extraValues();
    }

    public Optional<Float> soundRange() {
        return definition.soundRange();
    }

    public AttributeMount attributeMount() {
        return definition.attributeMount();
    }
}
