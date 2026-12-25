package org.yanbwe.modularshoot.registry.shooter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.registry.FrameworkIdCodec;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;

/**
 * Immutable definition of an entry in the {@code modularshoot:shooters}
 * registry: a self-contained firing template for non-player-sourced bullets.
 *
 * @param stats          required non-empty base stat template
 * @param traits         optional inherent trait flags
 * @param bulletStyle    optional independent-firing visual style
 * @param shootSound     optional shoot sound
 * @param attributeBinds optional logical attribute ids overlaid from a source entity
 */
public record ShooterDefinition(
        Map<ResourceLocation, Double> stats,
        Map<ResourceLocation, Boolean> traits,
        Optional<BulletStyle> bulletStyle,
        Optional<ShootSound> shootSound,
        List<ResourceLocation> attributeBinds
) {

    private static final Codec<Map<ResourceLocation, Double>> NON_EMPTY_STATS =
            Codec.unboundedMap(FrameworkIdCodec.CODEC, Codec.DOUBLE).flatXmap(
                    ShooterDefinition::validateNonEmptyStats,
                    ShooterDefinition::validateNonEmptyStats);

    public static final Codec<ShooterDefinition> CODEC = RecordCodecBuilder.create(
            instance -> instance.group(
                    NON_EMPTY_STATS.fieldOf("stats").forGetter(ShooterDefinition::stats),
                    Codec.unboundedMap(FrameworkIdCodec.CODEC, Codec.BOOL)
                            .optionalFieldOf("traits", Map.of())
                            .forGetter(ShooterDefinition::traits),
                    BulletStyle.CODEC.optionalFieldOf("bullet_style")
                            .forGetter(ShooterDefinition::bulletStyle),
                    ShootSound.CODEC.optionalFieldOf("shoot_sound")
                            .forGetter(ShooterDefinition::shootSound),
                    FrameworkIdCodec.CODEC.listOf()
                            .optionalFieldOf("attribute_binds", List.of())
                            .forGetter(ShooterDefinition::attributeBinds)
            ).apply(instance, ShooterDefinition::new)
    );

    private static DataResult<Map<ResourceLocation, Double>> validateNonEmptyStats(
            Map<ResourceLocation, Double> map) {
        return map.isEmpty()
                ? DataResult.error(() -> "stats must not be empty")
                : DataResult.success(map);
    }

    /**
     * Shoot sound binding: a required sound event id plus optional volume and
     * pitch, both defaulting to {@code 1.0f}.
     */
    public record ShootSound(ResourceLocation id, float volume, float pitch) {

        public static final Codec<ShootSound> CODEC = RecordCodecBuilder.create(
                instance -> instance.group(
                        ResourceLocation.CODEC.fieldOf("id").forGetter(ShootSound::id),
                        Codec.FLOAT.optionalFieldOf("volume", 1.0f).forGetter(ShootSound::volume),
                        Codec.FLOAT.optionalFieldOf("pitch", 1.0f).forGetter(ShootSound::pitch)
                ).apply(instance, ShootSound::new)
        );
    }
}
