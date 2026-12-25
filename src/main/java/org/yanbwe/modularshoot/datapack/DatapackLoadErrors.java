package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/**
 * Collects datapack registry loading errors that belong to ModularShoot.
 *
 * <p>Vanilla's {@code RegistryDataLoader.load} gathers every entry failure in
 * one map and aborts the whole load when the map is non-empty. The narrow
 * {@code RegistryDataLoaderMixin} redirects the final {@code isEmpty()} check
 * to {@link #filter(Map)}, which removes only entries whose
 * {@link ResourceKey#registry()} is one of the ten framework registries and
 * records them here. Errors of vanilla or other mods' registries stay in the
 * map and keep their original throw semantics.</p>
 *
 * <p>The collected errors are a hand-off buffer between the mixin and the
 * reload/validation pipeline: {@link #peek()} reads them without consuming,
 * {@link #drain()} consumes them once for a reload. Both initial resource
 * loading and network synchronisation pass through the same vanilla method,
 * so both are covered.</p>
 */
public final class DatapackLoadErrors {

    private static final String MODID = "modularshoot";

    /** The ten framework registry ids; element keys of these registries are filtered. */
    private static final Set<ResourceLocation> FRAMEWORK_REGISTRIES = Set.of(
            id("guns"), id("plugins"), id("plugin_types"), id("traits"), id("states"),
            id("attribute_meta"), id("variants"), id("gun_items"), id("plugin_items"),
            id("shooters"));

    private static final List<LoadError> PENDING =
            Collections.synchronizedList(new ArrayList<>());

    private DatapackLoadErrors() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }

    /**
     * One failure collected by the registry loader for a framework entry.
     *
     * @param registry registry id (e.g. {@code modularshoot:guns})
     * @param id       entry id derived from the failing resource key
     * @param message  original exception chain rendered as text
     */
    public record LoadError(ResourceLocation registry, ResourceLocation id, String message) {
        public LoadError {
            Objects.requireNonNull(registry, "registry");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(message, "message");
        }

        /**
         * Returns the resource-relative file location of the entry, e.g.
         * {@code data/modularshoot/modularshoot/guns/broken.json}.
         *
         * @return the datapack file path
         */
        public String filePath() {
            return "data/" + id.getNamespace() + "/" + registry.getNamespace() + "/"
                    + registry.getPath() + "/" + id.getPath() + ".json";
        }
    }

    /**
     * Returns whether the key belongs to one of the ten framework registries.
     * Only element keys qualify: a registry-level failure has the root
     * registry as {@code key.registry()} and is deliberately not matched.
     *
     * @param key the error map key
     * @return {@code true} for an element key of a framework registry
     */
    public static boolean isFrameworkEntryKey(ResourceKey<?> key) {
        return key != null && FRAMEWORK_REGISTRIES.contains(key.registry());
    }

    /** Returns the immutable set of framework registry ids. */
    public static Set<ResourceLocation> frameworkRegistryIds() {
        return FRAMEWORK_REGISTRIES;
    }

    /**
     * Removes framework entry errors from the given loader error map and
     * records them for later diagnostics. Other registries' entries are left
     * untouched.
     *
     * @param errors the mutable error map owned by the vanilla loader
     * @return the removed framework errors in iteration order
     */
    public static List<LoadError> filter(Map<ResourceKey<?>, Exception> errors) {
        Objects.requireNonNull(errors, "errors");
        List<LoadError> removed = new ArrayList<>();
        Iterator<Map.Entry<ResourceKey<?>, Exception>> iterator =
                errors.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<ResourceKey<?>, Exception> entry = iterator.next();
            if (!isFrameworkEntryKey(entry.getKey())) {
                continue;
            }
            removed.add(new LoadError(entry.getKey().registry(), entry.getKey().location(),
                    describe(entry.getValue())));
            iterator.remove();
        }
        // Each loader invocation starts a fresh diagnostic batch: replace the
        // previous batch so an aborted reload or a later clean reload can
        // never surface stale framework errors.
        synchronized (PENDING) {
            PENDING.clear();
            PENDING.addAll(removed);
        }
        return List.copyOf(removed);
    }

    /**
     * Renders an exception and its cause chain without losing the original
     * failure text.
     *
     * @param error the loader failure
     * @return the rendered message
     */
    static String describe(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        StringBuilder builder = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 8) {
            String message = current.getMessage();
            String part = message == null || message.isBlank()
                    ? current.getClass().getSimpleName()
                    : current.getClass().getSimpleName() + ": " + message;
            if (builder.length() > 0) {
                builder.append("; caused by ");
            }
            builder.append(part);
            current = current.getCause();
            depth++;
        }
        return builder.toString();
    }

    /** Returns a snapshot of pending errors without consuming them. */
    public static List<LoadError> peek() {
        synchronized (PENDING) {
            return List.copyOf(PENDING);
        }
    }

    /** Returns the pending errors and clears the buffer. */
    public static List<LoadError> drain() {
        synchronized (PENDING) {
            List<LoadError> copy = List.copyOf(PENDING);
            PENDING.clear();
            return copy;
        }
    }

    /** Drops pending errors; intended for tests and reload resets. */
    public static void clear() {
        synchronized (PENDING) {
            PENDING.clear();
        }
    }
}
