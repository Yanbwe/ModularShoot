package org.yanbwe.modularshoot.extension;

import java.util.concurrent.Callable;

/**
 * Single guard used for every third-party extension callback (trait hooks, shoot
 * effects and predicates, variant contributors, damage handlers, attribute
 * providers, bullet sync extras and visual tick hooks).
 *
 * <p>A callback that throws an {@link Exception} is logged through
 * {@link RateLimitedLogger} (first stack trace per key per window, then an
 * aggregated count) and treated as absent: the caller receives its fallback and
 * later callbacks still run. A {@code null} return value is treated the same way.
 * {@link Error}s are never caught, so virtual-machine failures and test
 * assertions propagate unchanged.</p>
 */
public final class ExtensionInvoker {

    private ExtensionInvoker() {
    }

    /**
     * Invokes {@code callback}, returning {@code fallback} when it throws an
     * {@link Exception} or returns {@code null}.
     *
     * @param key      stable failure key used for rate-limited logging
     * @param callback the third-party callback
     * @param fallback value used when the callback fails or returns {@code null}
     * @return the callback result, or {@code fallback}
     */
    public static <T> T invoke(String key, Callable<T> callback, T fallback) {
        try {
            T value = callback.call();
            return value != null ? value : fallback;
        } catch (Exception e) {
            RateLimitedLogger.warn(key, "Extension callback failed; skipping it (key=" + key + ")", e);
            return fallback;
        }
    }

    /**
     * Invokes a void callback, catching and logging any {@link Exception}.
     *
     * @param key    stable failure key used for rate-limited logging
     * @param action the third-party callback
     * @return {@code true} when the callback completed normally
     */
    public static boolean run(String key, Runnable action) {
        try {
            action.run();
            return true;
        } catch (Exception e) {
            RateLimitedLogger.warn(key, "Extension callback failed; skipping it (key=" + key + ")", e);
            return false;
        }
    }
}
