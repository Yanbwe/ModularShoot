package org.yanbwe.modularshoot.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.plugin.OutlineSpec;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.plugin.TextureOverlay;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

/**
 * Immutable view of a resolved plugin definition together with its id and source.
 */
public final class PluginView {
    private final ResourceLocation id;
    private final PluginDefinition definition;
    private final DefinitionSource source;

    public PluginView(ResourceLocation id, PluginDefinition definition, DefinitionSource source) {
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

    public PluginDefinition definition() {
        return definition;
    }

    public List<ResourceLocation> tags() {
        return definition.tags();
    }

    public int priority() {
        return definition.priority();
    }

    public ResourceLocation itemIcon() {
        return definition.itemIcon();
    }

    public TextureScaleMode textureScale() {
        return definition.textureScale();
    }

    public List<PluginModifier> modifiers() {
        return definition.modifiers();
    }

    public Map<ResourceLocation, Boolean> traits() {
        return definition.traits();
    }

    public Optional<String> exclusiveGroup() {
        return definition.exclusiveGroup();
    }

    public Optional<BulletStyle> bulletStyle() {
        return definition.bulletStyle();
    }

    public Optional<TextureOverlay> textureOverlay() {
        return definition.textureOverlay();
    }

    public Optional<OutlineSpec> gunOutline() {
        return definition.gunOutline();
    }

    public Map<ResourceLocation, Double> extraValues() {
        return definition.extraValues();
    }

    public Optional<String> name() {
        return definition.name();
    }

    public Optional<String> brief() {
        return definition.brief();
    }

    public Optional<String> description() {
        return definition.description();
    }

    public Optional<String> color() {
        return definition.color();
    }

    public Map<ResourceLocation, Integer> addsSlots() {
        return definition.addsSlots();
    }

    public Map<ResourceLocation, Double> addsVariants() {
        return definition.addsVariants();
    }

    public Optional<Integer> visualPriority() {
        return definition.visualPriority();
    }
}
