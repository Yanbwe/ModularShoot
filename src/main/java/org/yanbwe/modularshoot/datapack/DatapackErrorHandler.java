package org.yanbwe.modularshoot.datapack;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.ModularShoot;

/**
 * Unified error-handling sink for datapack loading diagnostics.
 *
 * <p>This is the single logging entry point for the two categories of
 * datapack problems:</p>
 *
 * <ul>
 *   <li><b>Parse failure</b> &mdash; a JSON entry failed to parse (syntax
 *       error, missing required field, wrong field type). The registry
 *       loader collects these failures per entry; {@link DatapackLoadErrors}
 *       and the narrow registry mixin drop only the framework registry keys
 *       so the remaining valid entries still load. {@link DatapackValidator}
 *       reports every failure with its file location and field path.</li>
 *   <li><b>Reference invalidation</b> &mdash; the entry registered fine, but
 *       a reference it carries cannot be resolved at runtime (e.g. a
 *       plugin's {@code tags} match no registered category). A {@code WARN}
 *       is logged; the entry stays registered and degrades at runtime.</li>
 * </ul>
 *
 * <p>All methods route through {@link ModularShoot#LOGGER} so operators have
 * one consistent channel for datapack diagnostics. This class never inspects
 * or mutates registry contents &mdash; the decision to skip an entry is made
 * by the caller <em>before</em> invoking
 * {@link #logParseError(String, Throwable)}.
 * {@link #logReferenceWarning(ResourceLocation, String)} additionally records
 * the warning in {@link ValidationReport#global()} under code
 * {@link DiagnosticIssue#CODE_REFERENCE_WARNING}. While a
 * {@linkplain #capture(ValidationReport, String) capture scope} is active on
 * the current thread, warnings are written to that scope's report instead of
 * being logged or added to the global report; {@link DatapackValidator} uses
 * this to build one complete report for validate and reload.</p>
 *
 * <p>The class is not instantiable. Every method is well under 50 lines.</p>
 *
 * @see ModularShoot#LOGGER
 * @see DatapackLoadSummary
 */
public final class DatapackErrorHandler {
    private static final ThreadLocal<Capture> CURRENT = new ThreadLocal<>();

    private DatapackErrorHandler() {
    }

    /**
     * Routes reference warnings emitted on the current thread into the given
     * report, tagged with the given registry/table source, instead of logging
     * them or writing to {@link ValidationReport#global()}.
     *
     * @param report the report that receives warnings
     * @param source the registry or diagnostic table name
     * @return a scope that restores the previous capture when closed
     */
    public static Capture capture(ValidationReport report, String source) {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(source, "source");
        Capture capture = new Capture(report, source, CURRENT.get());
        CURRENT.set(capture);
        return capture;
    }

    /** A thread-local capture scope; closing it restores the enclosing scope. */
    public static final class Capture implements AutoCloseable {
        private final ValidationReport report;
        private final String source;
        private final Capture previous;
        private boolean closed;

        private Capture(ValidationReport report, String source, Capture previous) {
            this.report = report;
            this.source = source;
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (CURRENT.get() == this) {
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
        }
    }

    /**
     * Logs an {@code ERROR} for a single JSON entry that failed to parse.
     *
     * <p>Note: framework tables load through the vanilla
     * {@code RegistryDataLoader}, where a single parse failure aborts the
     * whole registry load &mdash; this method does <em>not</em> mean the
     * entry was skipped while siblings survived. It is used by the
     * framework's own validation paths that can attribute a failure to a
     * specific file. The throwable's stack trace &mdash; which carries
     * source line numbers when locatable &mdash; is attached to the log
     * record so operators can pinpoint the failing line.
     * SLF4J treats a trailing {@link Throwable} argument as the throwable to
     * attach, so the {@code {}} placeholders are filled by {@code filePath}
     * and the exception message while the full stack trace is printed
     * alongside.</p>
     *
     * @param filePath the datapack file path that failed to parse (e.g.
     *                 {@code data/modularshoot/guns/foo.json})
     * @param error    the parse exception; its message and stack trace are
     *                 logged
     * @throws NullPointerException if {@code filePath} or {@code error} is
     *         {@code null}
     */
    public static void logParseError(String filePath, Throwable error) {
        Objects.requireNonNull(filePath, "filePath");
        Objects.requireNonNull(error, "error");
        if (recordParseErrorInCapture(filePath, String.valueOf(error.getMessage()))) {
            return;
        }
        ModularShoot.LOGGER.error("Failed to parse datapack JSON '{}': {}",
                filePath, error.getMessage(), error);
    }

    /**
     * Logs an {@code ERROR} for a single JSON entry that failed to parse,
     * when no throwable is available.
     *
     * <p>Use this overload when the failure was detected by a manual check
     * rather than an exception. When a throwable <em>is</em> available,
     * prefer {@link #logParseError(String, Throwable)} so the stack trace
     * (with line numbers) is recorded.</p>
     *
     * @param filePath the datapack file path that failed to parse
     * @param reason   the human-readable failure reason
     * @throws NullPointerException if {@code filePath} or {@code reason} is
     *         {@code null}
     */
    public static void logParseError(String filePath, String reason) {
        Objects.requireNonNull(filePath, "filePath");
        Objects.requireNonNull(reason, "reason");
        if (recordParseErrorInCapture(filePath, reason)) {
            return;
        }
        ModularShoot.LOGGER.error("Failed to parse datapack JSON '{}': {}",
                filePath, reason);
    }

    private static boolean recordParseErrorInCapture(String filePath, String reason) {
        Capture capture = CURRENT.get();
        if (capture == null) {
            return false;
        }
        ResourceLocation id = idFromDatapackPath(filePath);
        capture.report.record(new DiagnosticIssue(
                DiagnosticIssue.Severity.ERROR, capture.source, id, "",
                DiagnosticIssue.CODE_PARSE_ERROR,
                "Failed to parse datapack JSON '" + filePath + "': " + reason));
        return true;
    }

    private static ResourceLocation idFromDatapackPath(String filePath) {
        String normalized = filePath.replace('\\', '/');
        String[] parts = normalized.split("/");
        String namespace = parts.length > 1 && "data".equals(parts[0]) ? parts[1] : "unknown";
        String marker = "/modularshoot/";
        int markerIndex = normalized.indexOf(marker);
        String path;
        if (markerIndex >= 0) {
            path = normalized.substring(markerIndex + marker.length());
            int slash = path.indexOf('/');
            if (slash >= 0) {
                path = path.substring(slash + 1);
            }
        } else {
            path = parts.length == 0 ? "unknown" : parts[parts.length - 1];
        }
        if (path.endsWith(".json")) {
            path = path.substring(0, path.length() - ".json".length());
        }
        try {
            return ResourceLocation.fromNamespaceAndPath(namespace, path);
        } catch (RuntimeException e) {
            return ResourceLocation.fromNamespaceAndPath(namespace, "unknown");
        }
    }

    /**
     * Logs a {@code WARN} for an entry that registered successfully but
     * whose references cannot be resolved at runtime.
     *
     * <p>Example: a plugin's {@code tags} list references tags that no
     * registered category carries, so the plugin can never be installed
     * onto any gun. The entry stays registered; only a warning is emitted
     * so operators can identify the dangling reference.</p>
     *
     * @param id      the registry id of the entry with the broken reference
     * @param message a human-readable description of which reference could
     *                not be resolved
     * @throws NullPointerException if {@code id} or {@code message} is
     *         {@code null}
     */
    public static void logReferenceWarning(ResourceLocation id, String message) {
        logReferenceWarning(id, "", message);
    }

    /**
     * Logs (or captures) a reference warning tied to a JSON field path.
     *
     * @param id          the registry id of the entry with the broken reference
     * @param jsonPointer RFC 6901 style path of the offending field; empty when
     *                    the whole entry is affected
     * @param message     a human-readable description of the broken reference
     * @throws NullPointerException if {@code id} or {@code message} is
     *                              {@code null}
     */
    public static void logReferenceWarning(
            ResourceLocation id, String jsonPointer, String message) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(message, "message");
        String pointer = jsonPointer == null ? "" : jsonPointer;
        Capture capture = CURRENT.get();
        if (capture != null) {
            capture.report.record(new DiagnosticIssue(
                    DiagnosticIssue.Severity.WARN, capture.source, id, pointer,
                    DiagnosticIssue.CODE_REFERENCE_WARNING, message));
            return;
        }
        ModularShoot.LOGGER.warn("Reference warning for '{}': {}", id, message);
        ValidationReport.global().record(new DiagnosticIssue(
                DiagnosticIssue.Severity.WARN, "datapack", id, pointer,
                DiagnosticIssue.CODE_REFERENCE_WARNING, message));
    }

    /**
     * Records a definition-level diagnostic. Inside a capture scope the issue
     * goes to the scope's report; otherwise it is logged at its severity and
     * recorded in {@link ValidationReport#global()}.
     *
     * @param issue the diagnostic to report
     */
    public static void report(DiagnosticIssue issue) {
        Objects.requireNonNull(issue, "issue");
        Capture capture = CURRENT.get();
        if (capture != null) {
            capture.report.record(issue);
            return;
        }
        String text = issue.format();
        if (issue.severity() == DiagnosticIssue.Severity.ERROR) {
            ModularShoot.LOGGER.error("Datapack definition error: {}", text);
        } else if (issue.severity() == DiagnosticIssue.Severity.WARN) {
            ModularShoot.LOGGER.warn("Datapack definition warning: {}", text);
        } else {
            ModularShoot.LOGGER.info("Datapack definition info: {}", text);
        }
        ValidationReport.global().record(issue);
    }
}
