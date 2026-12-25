package org.yanbwe.modularshoot.datapack;

import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * One diagnostic entry shared by log output, {@code /modularshoot validate}
 * and the reload summary.
 *
 * <p>Every issue carries a severity, the registry/table it belongs to
 * ({@code source}), the resource id it is about, an optional JSON field path
 * ({@code jsonPointer}, empty when the issue is not tied to one field), a
 * stable machine-readable {@code code} and a human-readable message.</p>
 *
 * @param severity    how severe the issue is
 * @param source      the registry or diagnostic table the issue belongs to
 *                    (e.g. {@code "guns"})
 * @param id          the resource id the issue is about
 * @param jsonPointer JSON field path within the entry; empty when not
 *                    applicable
 * @param code        stable machine-readable issue code
 * @param message     human-readable description
 */
public record DiagnosticIssue(
        Severity severity,
        String source,
        ResourceLocation id,
        String jsonPointer,
        String code,
        String message) {

    /** Severity of a diagnostic issue, ordered from least to most severe. */
    public enum Severity {
        INFO,
        WARN,
        ERROR
    }

    /** Code for a definition id supplied by more than one source. */
    public static final String CODE_SOURCE_CONFLICT = "definition_source_conflict";

    /** Code for a reference warning emitted through the datapack error handler. */
    public static final String CODE_REFERENCE_WARNING = "reference_warning";

    /** Code for a registry entry whose JSON could not be read or decoded. */
    public static final String CODE_PARSE_ERROR = "parse_error";

    /** Code for an exception collected by the registry loader for a framework entry. */
    public static final String CODE_LOAD_ERROR = "load_error";

    /** Code for a JSON object key that no codec declares. */
    public static final String CODE_UNKNOWN_FIELD = "unknown_field";

    /** Code for a modifier whose {@code attribute} is not a legal framework id. */
    public static final String CODE_INVALID_MODIFIER_ATTRIBUTE = "invalid_modifier_attribute";

    /** Code for a {@code fire_rate} value that is not a finite positive number. */
    public static final String CODE_INVALID_FIRE_RATE = "invalid_fire_rate";

    /** Code for an earlier modifier superseded by a later declaration with the same key. */
    public static final String CODE_DUPLICATE_MODIFIER = "duplicate_modifier";

    public DiagnosticIssue {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(id, "id");
        jsonPointer = jsonPointer == null ? "" : jsonPointer;
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }

    /**
     * Formats this issue as one human-readable log line.
     *
     * @return the formatted line
     */
    public String format() {
        StringBuilder builder = new StringBuilder();
        builder.append('[').append(severity).append("] ").append(source)
                .append(" '").append(id).append("'");
        if (!jsonPointer.isEmpty()) {
            builder.append(" at ").append(jsonPointer);
        }
        builder.append(" (").append(code).append("): ").append(message);
        return builder.toString();
    }
}
