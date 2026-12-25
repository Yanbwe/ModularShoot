package org.yanbwe.modularshoot.network;

import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.bullet.BulletHitSoundResolver;
import org.yanbwe.modularshoot.network.BulletHitS2CPacket.HitType;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pure tests for the impact-sound carried by the hit packet: configured slots
 * win, penetrating hits without {@code hit_pierce} fall back to the sound of
 * the underlying hit (entity or block), and non-penetrating hits stay silent
 * when their slot is not configured.
 */
class HitFeedbackSoundResolverTest {

    private static final ResourceLocation HIT_ENTITY = ResourceLocation.fromNamespaceAndPath("modularshoot", "entity_hit");
    private static final ResourceLocation HIT_BLOCK = ResourceLocation.fromNamespaceAndPath("modularshoot", "block_hit");
    private static final ResourceLocation HIT_PIERCE = ResourceLocation.fromNamespaceAndPath("modularshoot", "pierce_hit");

    private static GunDefinition gun(Map<String, ResourceLocation> sounds) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", "textures/gun/wp06_sound_test.png"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(),
                Map.copyOf(sounds),
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    @Test
    void configuredSlotsAreUsedForTheirOwnHitType() {
        GunDefinition full = gun(Map.of("hit_entity", HIT_ENTITY, "hit_block", HIT_BLOCK, "hit_pierce", HIT_PIERCE));
        assertEquals(Optional.of(HIT_ENTITY), HitFeedbackSoundResolver.resolve(full, HitType.ENTITY, 12));
        assertEquals(Optional.of(HIT_BLOCK), HitFeedbackSoundResolver.resolve(full, HitType.BLOCK, BulletHitS2CPacket.NO_ENTITY));
        assertEquals(Optional.of(HIT_PIERCE), HitFeedbackSoundResolver.resolve(full, HitType.PIERCE, 12),
                "an explicit hit_pierce sound wins over the fallback");
        assertEquals(Optional.of(HIT_PIERCE), HitFeedbackSoundResolver.resolve(full, HitType.PIERCE, BulletHitS2CPacket.NO_ENTITY));
    }

    @Test
    void penetratingEntityHitFallsBackToTheEntitySound() {
        GunDefinition noPierce = gun(Map.of("hit_entity", HIT_ENTITY, "hit_block", HIT_BLOCK));
        assertEquals(Optional.of(HIT_ENTITY), HitFeedbackSoundResolver.resolve(noPierce, HitType.PIERCE, 12));
        assertTrue(BulletHitSoundResolver.resolve(noPierce, HitType.PIERCE).isEmpty(),
                "the base resolver stays strict; the fallback belongs to the packet resolver");
    }

    @Test
    void penetratingBlockHitFallsBackToTheBlockSound() {
        GunDefinition noPierce = gun(Map.of("hit_entity", HIT_ENTITY, "hit_block", HIT_BLOCK));
        assertEquals(Optional.of(HIT_BLOCK),
                HitFeedbackSoundResolver.resolve(noPierce, HitType.PIERCE, BulletHitS2CPacket.NO_ENTITY));
    }

    @Test
    void fallbackNeedsTheSoundOfTheUnderlyingHit() {
        GunDefinition onlyEntity = gun(Map.of("hit_entity", HIT_ENTITY));
        assertEquals(Optional.of(HIT_ENTITY), HitFeedbackSoundResolver.resolve(onlyEntity, HitType.PIERCE, 3));
        assertTrue(HitFeedbackSoundResolver.resolve(onlyEntity, HitType.PIERCE, BulletHitS2CPacket.NO_ENTITY).isEmpty(),
                "a penetrating block hit without hit_block stays silent");
        GunDefinition onlyBlock = gun(Map.of("hit_block", HIT_BLOCK));
        assertEquals(Optional.of(HIT_BLOCK), HitFeedbackSoundResolver.resolve(onlyBlock, HitType.PIERCE, BulletHitS2CPacket.NO_ENTITY));
        assertTrue(HitFeedbackSoundResolver.resolve(onlyBlock, HitType.PIERCE, 3).isEmpty());
    }

    @Test
    void nonPenetratingHitsStaySilentWithoutTheirOwnSlot() {
        GunDefinition onlyEntity = gun(Map.of("hit_entity", HIT_ENTITY));
        assertTrue(HitFeedbackSoundResolver.resolve(onlyEntity, HitType.BLOCK, BulletHitS2CPacket.NO_ENTITY).isEmpty());
        GunDefinition onlyBlock = gun(Map.of("hit_block", HIT_BLOCK));
        assertTrue(HitFeedbackSoundResolver.resolve(onlyBlock, HitType.ENTITY, 5).isEmpty());
        GunDefinition onlyPierce = gun(Map.of("hit_pierce", HIT_PIERCE));
        assertTrue(HitFeedbackSoundResolver.resolve(onlyPierce, HitType.ENTITY, 5).isEmpty());
        assertTrue(HitFeedbackSoundResolver.resolve(onlyPierce, HitType.BLOCK, BulletHitS2CPacket.NO_ENTITY).isEmpty());
        assertTrue(HitFeedbackSoundResolver.resolve(gun(Map.of()), HitType.ENTITY, 5).isEmpty());
        assertTrue(HitFeedbackSoundResolver.resolve(gun(Map.of()), HitType.PIERCE, 5).isEmpty());
    }
}

