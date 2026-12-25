package org.yanbwe.modularshoot.registry;

import com.mojang.serialization.DataResult;
import net.minecraft.resources.ResourceLocation;

/**
 * Parser for framework-semantic identifiers (stats, traits, slots, variants,
 * extra values, logical attributes, state references and modifier targets).
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>A bare key (no {@code ':'}) is placed in the {@code modularshoot}
 *       namespace: {@code auto_fire} &rarr; {@code modularshoot:auto_fire}.</li>
 *   <li>A key with an explicit namespace is parsed verbatim and keeps that
 *       namespace: {@code minecraft:auto_fire} stays {@code minecraft:auto_fire},
 *       {@code mypack:combat} stays {@code mypack:combat}.</li>
 *   <li>Malformed input (empty string, empty namespace, empty path, upper-case
 *       letters, whitespace or any other character outside the vanilla
 *       {@code [a-z0-9/._-]} path / {@code [a-z0-9_.-]} namespace alphabet)
 *       produces a {@link DataResult} error instead of being silently
 *       rewritten.</li>
 * </ul>
 *
 * <p>Unlike vanilla {@link ResourceLocation#tryParse(String)}, an empty
 * namespace ({@code ":path"}) is rejected rather than folded into
 * {@code minecraft}, and an empty path ({@code "ns:"}) is rejected rather than
 * accepted. {@link #parse(String)} never fills in a namespace at runtime for
 * an already-typed value: callers that hold a {@link ResourceLocation} already
 * own the resolved id.</p>
 */
public final class FrameworkIds {

    /** Namespace assigned to bare framework keys. */
    public static final String DEFAULT_NAMESPACE = "modularshoot";

    private FrameworkIds() {
    }

    /**
     * Parses a raw framework id string.
     *
     * @param raw the id text, possibly a bare key without namespace
     * @return success with the resolved id, or an error describing why the
     *         text is not a valid framework id
     */
    public static DataResult<ResourceLocation> tryParse(String raw) {
        if (raw == null) {
            return DataResult.error(() -> "Framework id must not be null");
        }
        int separator = raw.indexOf(':');
        if (separator < 0) {
            if (raw.isEmpty()) {
                return DataResult.error(() -> "Framework id must not be empty");
            }
            if (!ResourceLocation.isValidPath(raw)) {
                return DataResult.error(() -> "Invalid framework id '" + raw
                        + "': bare key must match [a-z0-9/._-]+");
            }
            return DataResult.success(ResourceLocation.fromNamespaceAndPath(DEFAULT_NAMESPACE, raw));
        }
        String namespace = raw.substring(0, separator);
        String path = raw.substring(separator + 1);
        if (namespace.isEmpty()) {
            return DataResult.error(() -> "Invalid framework id '" + raw + "': namespace must not be empty");
        }
        if (!ResourceLocation.isValidNamespace(namespace)) {
            return DataResult.error(() -> "Invalid framework id '" + raw
                    + "': namespace must match [a-z0-9_.-]+");
        }
        if (path.isEmpty()) {
            return DataResult.error(() -> "Invalid framework id '" + raw + "': path must not be empty");
        }
        if (!ResourceLocation.isValidPath(path)) {
            return DataResult.error(() -> "Invalid framework id '" + raw
                    + "': path must match [a-z0-9/._-]+");
        }
        return DataResult.success(ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    /**
     * Parses a raw framework id string, throwing on malformed input.
     *
     * @param raw the id text, possibly a bare key without namespace
     * @return the resolved id
     * @throws IllegalArgumentException when the text is not a valid framework id
     */
    public static ResourceLocation parse(String raw) {
        return tryParse(raw).getOrThrow(
                message -> new IllegalArgumentException(message));
    }

    /**
     * Parses a raw framework id string, returning {@code null} on malformed
     * input.
     *
     * @param raw the id text
     * @return the resolved id, or {@code null} when invalid
     */
    public static ResourceLocation tryParseOrNull(String raw) {
        return tryParse(raw).result().orElse(null);
    }
}
