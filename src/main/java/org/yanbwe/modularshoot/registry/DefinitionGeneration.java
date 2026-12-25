package org.yanbwe.modularshoot.registry;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Process-wide monotonic generation of the definition layer.
 *
 * <p>The counter is incremented whenever the set or content of resolved
 * definitions can change: after a datapack reload is applied, when a Java API
 * definition is registered or unregistered, and when a provider registration
 * is refreshed or unregistered. Derived caches (attribute modifiers, merged
 * traits, aggregated extra values) carry the generation in their keys, so
 * entries computed against an older definition set become unreachable the
 * moment the generation advances.</p>
 *
 * <p>Each process (client and server) owns its own counter; the number is
 * never compared across sides. Anti-cheat versioning keeps using
 * {@code modifierVersion}.</p>
 */
public final class DefinitionGeneration {

    private static final AtomicLong CURRENT = new AtomicLong();

    private DefinitionGeneration() {
    }

    /**
     * Returns the current definition generation.
     *
     * @return the current generation, starting at {@code 0}
     */
    public static long current() {
        return CURRENT.get();
    }

    /**
     * Advances the generation by one.
     *
     * @return the new generation
     */
    public static long increment() {
        return CURRENT.incrementAndGet();
    }
}
