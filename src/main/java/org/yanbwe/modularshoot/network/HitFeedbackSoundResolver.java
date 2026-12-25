package org.yanbwe.modularshoot.network;

import java.util.Optional;

import net.minecraft.resources.ResourceLocation;

import org.yanbwe.modularshoot.bullet.BulletHitSoundResolver;
import org.yanbwe.modularshoot.network.BulletHitS2CPacket.HitType;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;

/**
 * Resolves the impact sound carried by a hit packet, adding the fallback that
 * penetrating hits need.
 *
 * <p>{@code hit_pierce} is an optional sound slot: only some guns configure
 * it. A penetrating hit is still a real impact, so when the gun declares no
 * {@code hit_pierce} sound the resolver falls back to the slot of the
 * underlying hit — {@code hit_entity} for an entity hit, {@code hit_block}
 * for a block hit. Non-piercing hits keep the strict slot mapping of
 * {@link BulletHitSoundResolver}: an unconfigured slot stays silent.</p>
 *
 * <p>Pure function; no world or registry access.</p>
 */
public final class HitFeedbackSoundResolver {

    private HitFeedbackSoundResolver() {
    }

    /**
     * Resolves the sound for one hit.
     *
     * @param definition  the firing gun's definition
     * @param hitType     kind of hit (ENTITY / BLOCK / PIERCE)
     * @param hitEntityId network id of the hit entity, or
     *                    {@link BulletHitS2CPacket#NO_ENTITY} for non-entity hits
     * @return the sound id to send with the hit packet; empty when the gun
     *         configures neither the matching slot nor a pierce fallback
     */
    public static Optional<ResourceLocation> resolve(GunDefinition definition, HitType hitType, int hitEntityId) {
        Optional<ResourceLocation> configured = BulletHitSoundResolver.resolve(definition, hitType);
        if (configured.isPresent() || hitType != HitType.PIERCE) {
            return configured;
        }
        HitType fallback = hitEntityId != BulletHitS2CPacket.NO_ENTITY ? HitType.ENTITY : HitType.BLOCK;
        return BulletHitSoundResolver.resolve(definition, fallback);
    }
}
