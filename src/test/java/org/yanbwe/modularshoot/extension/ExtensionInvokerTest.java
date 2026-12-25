package org.yanbwe.modularshoot.extension;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ExtensionInvoker}, the single guard around every
 * third-party extension callback (WP-03 / API-01).
 */
class ExtensionInvokerTest {

    @BeforeEach
    @AfterEach
    void resetWindows() {
        RateLimitedLogger.resetForTests();
    }

    @Test
    void invokeReturnsCallbackValueWhenSuccessful() {
        assertEquals("ok", ExtensionInvoker.invoke("test:ok", () -> "ok", "fallback"));
    }

    @Test
    void invokeReturnsFallbackWhenCallbackReturnsNull() {
        assertEquals("fallback", ExtensionInvoker.invoke("test:null", () -> null, "fallback"));
        assertEquals(Integer.valueOf(7), ExtensionInvoker.invoke("test:nullboxed", () -> null, 7));
    }

    @Test
    void invokeReturnsFallbackWhenCallbackThrowsCheckedException() {
        Callable<String> failing = () -> {
            throw new java.io.IOException("checked failure");
        };
        assertEquals("fallback", ExtensionInvoker.invoke("test:checked", failing, "fallback"));
    }

    @Test
    void invokeReturnsFallbackWhenCallbackThrowsRuntimeException() {
        assertEquals(0.0, ExtensionInvoker.invoke("test:runtime", () -> {
            throw new IllegalStateException("boom");
        }, 0.0));
    }

    @Test
    void failingCallbackDoesNotStopLaterCallbacks() {
        List<String> ran = new ArrayList<>();
        ran.add(ExtensionInvoker.invoke("test:first", () -> {
            throw new RuntimeException("first fails");
        }, "fallback"));
        ran.add(ExtensionInvoker.invoke("test:second", () -> {
            ran.getClass();
            return "second-ok";
        }, "fallback"));
        ran.add(ExtensionInvoker.invoke("test:third", () -> null, "fallback"));

        assertEquals(List.of("fallback", "second-ok", "fallback"), ran,
                "a throwing callback must not block later callbacks");
    }

    @Test
    void errorIsNotSwallowedByInvoke() {
        Error fatal = new AssertionError("fatal error");
        Error thrown = assertThrows(Error.class, () -> ExtensionInvoker.invoke("test:error", () -> {
            throw fatal;
        }, "fallback"));
        assertSame(fatal, thrown, "Error instances must propagate unchanged");
    }

    @Test
    void errorIsNotSwallowedByRun() {
        Error fatal = new StackOverflowError("simulated");
        Error thrown = assertThrows(Error.class, () -> ExtensionInvoker.run("test:run-error", () -> {
            throw fatal;
        }));
        assertSame(fatal, thrown);
    }

    @Test
    void runReportsSuccessAndFailure() {
        AtomicInteger calls = new AtomicInteger();
        assertTrue(ExtensionInvoker.run("test:run-ok", calls::incrementAndGet));
        assertEquals(1, calls.get());
        assertFalse(ExtensionInvoker.run("test:run-fail", () -> {
            throw new IllegalArgumentException("nope");
        }));
    }

    @Test
    void repeatedFailuresForSameKeyAreRateLimitedAfterTheFirstLog() {
        for (int i = 0; i < 5; i++) {
            final int attempt = i;
            assertEquals("fallback", ExtensionInvoker.invoke("test:repeated", () -> {
                throw new RuntimeException("repeat " + attempt);
            }, "fallback"));
        }
        // The invoker logged through the shared RateLimitedLogger under the
        // same key: a probe inside the same window is therefore suppressed.
        RateLimitedLogger.Decision probe = RateLimitedLogger.record("test:repeated", System.currentTimeMillis());
        assertFalse(probe.log(), "the key must already have been logged in this window");
    }

    @Test
    void distinctKeysDoNotSuppressEachOther() {
        ExtensionInvoker.invoke("test:key-a", () -> {
            throw new RuntimeException("a");
        }, null);
        RateLimitedLogger.Decision probe = RateLimitedLogger.record("test:key-b", System.currentTimeMillis());
        assertTrue(probe.log(), "another key has its own window");
    }
}
