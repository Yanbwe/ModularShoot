package org.yanbwe.modularshoot.registry;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * A definition value together with its id and the source that won resolution.
 *
 * @param id     the definition id
 * @param value  the resolved definition value
 * @param source the source the value came from
 * @param <T>    the definition type
 */
public record ResolvedDefinition<T>(ResourceLocation id, T value, DefinitionSource source) {

    public ResolvedDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(source, "source");
    }
}
