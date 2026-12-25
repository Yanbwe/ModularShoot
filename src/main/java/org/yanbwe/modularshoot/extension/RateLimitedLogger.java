package org.yanbwe.modularshoot.extension;

import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;

/**
 * Per-key rate-limited logger for failures raised by third-party extension points
 * and by rejected network requests.
 *
 * <p>The first failure for a key in a window is logged with its full stack trace.
 * Further failures for the same key inside the window are counted and not printed;
 * the first failure of a later window reports how many were suppressed since the
 * previous log line. The window length is {@link #WINDOW_MILLIS} milliseconds.
 * This keeps a misbehaving mod (or a spamming client) from flooding the log while
 * still surfacing every distinct failure key once per window.</p>
 */
public final class RateLimitedLogger {

    /** Length of one aggregation window in milliseconds. */
    public static final long WINDOW_MILLIS = 60_000L;

    private static final ConcurrentHashMap<String, Window> WINDOWS = new ConcurrentHashMap<>();

    private RateLimitedLogger() {
    }

    /** Outcome of recording one failure for a key at a given time. */
    public record Decision(boolean log, int suppressed) {
    }

    /** State of one key: the window it belongs to and how many failures were hidden. */
    private static final class Window {
        long bucket;
        int suppressed;

        Window(long bucket) {
            this.bucket = bucket;
        }
    }

    /**
     * Records one failure for {@code key} and returns whether it should be printed.
     * This is the clock-injectable seam used by tests.
     *
     * @param key       stable failure key (e.g. a trait id and hook type)
     * @param nowMillis wall-clock time in milliseconds
     * @return the logging decision and the number of failures suppressed since the
     *         previous log line for this key
     */
    public static Decision record(String key, long nowMillis) {
        long bucket = Math.floorDiv(nowMillis, WINDOW_MILLIS);
        if (WINDOWS.size() > 4096) {
            WINDOWS.entrySet().removeIf(entry -> entry.getValue().bucket < bucket);
        }
        Decision[] decision = new Decision[1];
        WINDOWS.compute(key, (k, existing) -> {
            if (existing == null) {
                decision[0] = new Decision(true, 0);
                return new Window(bucket);
            }
            if (existing.bucket == bucket) {
                existing.suppressed++;
                decision[0] = new Decision(false, 0);
                return existing;
            }
            int suppressed = existing.suppressed;
            existing.bucket = bucket;
            existing.suppressed = 0;
            decision[0] = new Decision(true, suppressed);
            return existing;
        });
        return decision[0];
    }

    /** Logs a warning for {@code key}; first failure of a window includes the stack. */
    public static void warn(String key, String message, @Nullable Throwable error) {
        Decision decision = record(key, System.currentTimeMillis());
        if (!decision.log()) {
            return;
        }
        if (decision.suppressed() > 0) {
            ModularShoot.LOGGER.warn("{} ({} similar failures suppressed in the previous {}s window)",
                    message, decision.suppressed(), WINDOW_MILLIS / 1000L, error);
        } else {
            ModularShoot.LOGGER.warn(message, error);
        }
    }

    /** Logs a warning for {@code key} without an exception. */
    public static void warn(String key, String message) {
        warn(key, message, null);
    }

    /**
     * Clears all rate-limit state. Test isolation only; not part of the public
     * extension contract.
     */
    public static void resetForTests() {
        WINDOWS.clear();
    }
}
