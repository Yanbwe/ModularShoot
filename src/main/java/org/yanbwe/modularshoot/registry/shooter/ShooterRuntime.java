package org.yanbwe.modularshoot.registry.shooter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.BulletSnapshotBuilder;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;

/**
 * Runtime helpers for {@link ShooterDefinition}: snapshot construction and
 * shoot-sound playback. Kept in the implementation source set because they
 * depend on attribute resolution and the engine snapshot builder.
 */
public final class ShooterRuntime {
    private ShooterRuntime() {
    }

    public static BulletSnapshot createSnapshot(
            ShooterDefinition definition, @Nullable LivingEntity source, RegistryAccess registryAccess) {
        return buildSnapshot(definition.stats(), definition.traits(), definition.bulletStyle().orElse(null),
                definition.attributeBinds(), id -> readBound(id, source, registryAccess), null);
    }

    public static void playShootSound(ShooterDefinition definition, Level level, Vec3 position) {
        if (definition.shootSound().isEmpty()) {
            return;
        }
        ShooterDefinition.ShootSound sound = definition.shootSound().get();
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.get(sound.id());
        if (event == null) {
            ModularShoot.LOGGER.warn(
                    "Shoot sound {} not found in SOUND_EVENT registry; skipping playback.",
                    sound.id());
            return;
        }
        level.playSound(null, position.x, position.y, position.z,
                event, SoundSource.HOSTILE, sound.volume(), sound.pitch());
    }

    public static BulletSnapshot buildSnapshot(
            Map<ResourceLocation, Double> stats,
            Map<ResourceLocation, Boolean> traits,
            @Nullable BulletStyle style,
            List<ResourceLocation> binds,
            Function<ResourceLocation, Optional<Double>> bindReader,
            @Nullable Holder<DamageType> damageType) {
        Map<ResourceLocation, Double> merged = new LinkedHashMap<>(stats);
        for (ResourceLocation bind : binds) {
            bindReader.apply(bind).ifPresent(value -> merged.put(bind, value));
        }
        BulletSnapshotBuilder builder = new BulletSnapshotBuilder();
        merged.forEach(builder::stat);
        traits.forEach(builder::trait);
        if (style != null) {
            builder.style(style);
        }
        if (damageType != null) {
            builder.damageType(damageType);
        }
        return builder.build();
    }

    private static Optional<Double> readBound(
            ResourceLocation id, @Nullable LivingEntity source, RegistryAccess access) {
        if (source == null) {
            return Optional.empty();
        }
        AttributeMeta meta = AttributeResolver.metaFor(access, id);
        if (meta == null) {
            ModularShoot.LOGGER.warn(
                    "Shooter attribute_binds {} not registered; keeping template value", id);
            return Optional.empty();
        }
        if (!meta.allowsEntity(source.getType())) {
            return Optional.empty();
        }
        Holder<Attribute> holder = AttributeResolver.resolveBoundHolder(meta);
        if (holder == null) {
            return Optional.empty();
        }
        if (source.getAttribute(holder) == null) {
            return Optional.empty();
        }
        return Optional.of(AttributeResolver.readFinalValue(source, id, access));
    }
}
