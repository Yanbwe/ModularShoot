package org.yanbwe.modularshoot.registry;

import com.mojang.serialization.Codec;
import net.minecraft.resources.ResourceLocation;

/**
 * Codec for framework-semantic identifiers.
 *
 * <p>Decoding follows {@link FrameworkIds}: bare keys receive the
 * {@code modularshoot} namespace, explicit namespaces (including
 * {@code minecraft}) are preserved verbatim, malformed ids produce a codec
 * error. Encoding writes the canonical {@code namespace:path} form, so a
 * decoded value round-trips unchanged.</p>
 *
 * <p>Only framework-semantic fields use this codec. Resource references such
 * as item ids, entity ids, damage types, textures or sound events keep vanilla
 * {@link ResourceLocation#CODEC} rules.</p>
 */
public final class FrameworkIdCodec {

    /** Codec instance for a single framework id. */
    public static final Codec<ResourceLocation> CODEC = Codec.STRING.comapFlatMap(
            FrameworkIds::tryParse, ResourceLocation::toString);

    private FrameworkIdCodec() {
    }
}
