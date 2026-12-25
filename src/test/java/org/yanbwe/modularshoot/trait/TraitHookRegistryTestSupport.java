package org.yanbwe.modularshoot.trait;

/**
 * Test-only access to the package-private reset hook of
 * {@link TraitHookRegistry}. Production code has no public clear entry point.
 */
public final class TraitHookRegistryTestSupport {
    private TraitHookRegistryTestSupport() {
    }

    public static void clear() {
        TraitHookRegistry.clear();
    }
}
