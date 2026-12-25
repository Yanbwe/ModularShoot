package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Immutable summary of one datapack registry's load outcome.
 *
 * <p>Records how many entries were attempted, how many were accepted, how many
 * were rejected, and how many warnings the registry produced. After a reload
 * or a {@code /modularshoot validate} run, {@link DatapackValidator} stores
 * per-registry counts in the {@link ValidationReport}; {@link #fromReport}
 * converts them to summaries and {@link #formatAllSummaries(List)} renders one
 * consolidated line per registry.</p>
 *
 * <p>Decoding is tolerant for framework entries: a broken entry is skipped
 * while its siblings still register, so {@code failed} is a measured value.
 * It counts files that could not be read, decoded, or were rejected by the
 * registry loader. Warnings include unknown fields, invalid modifier
 * attributes, superseded duplicates, and dangling cross-references.</p>
 *
 * @param registryName   human-readable registry name used in the summary line
 * @param totalAttempted number of entries the loader attempted to read
 * @param succeeded      number of entries that decoded and were accepted
 * @param failed         number of entries that were rejected
 * @param warnings       number of WARN diagnostics attributed to this registry
 */
public record DatapackLoadSummary(
        String registryName,
        int totalAttempted,
        int succeeded,
        int failed,
        int warnings
) {
    /**
     * Compact constructor validating the record components.
     *
     * @throws IllegalArgumentException if {@code registryName} is null or
     *         blank, if any count is negative, or if
     *         {@code succeeded + failed} exceeds {@code totalAttempted}
     */
    public DatapackLoadSummary {
        if (registryName == null || registryName.isBlank()) {
            throw new IllegalArgumentException("registryName must not be null or blank");
        }
        if (totalAttempted < 0 || succeeded < 0 || failed < 0 || warnings < 0) {
            throw new IllegalArgumentException("counts must not be negative");
        }
        if (succeeded + failed > totalAttempted) {
            throw new IllegalArgumentException(
                    "succeeded + failed (" + (succeeded + failed)
                            + ") must not exceed totalAttempted (" + totalAttempted + ")");
        }
    }

    /**
     * Factory for a {@link DatapackLoadSummary}.
     *
     * @param registryName   the human-readable registry name
     * @param totalAttempted the total number of attempted entries
     * @param succeeded      the number of successfully accepted entries
     * @param failed         the number of rejected entries
     * @param warnings       the number of WARN diagnostics
     * @return a new immutable {@link DatapackLoadSummary}
     */
    public static DatapackLoadSummary of(
            String registryName, int totalAttempted, int succeeded, int failed, int warnings) {
        return new DatapackLoadSummary(registryName, totalAttempted, succeeded, failed, warnings);
    }

    /**
     * Formats this summary as a single human-readable log line. The
     * {@code Loaded} count is the number of accepted entries ({@link #succeeded}),
     * so a registry with 42 attempted, 41 accepted and 1 rejected entry reads
     * {@code "Loaded 41 gun definitions, 1 failed, 3 warnings"}.
     *
     * @return the formatted summary line
     */
    public String formatSummary() {
        final StringBuilder builder = new StringBuilder();
        builder.append("Loaded ").append(succeeded).append(" ").append(registryName);
        if (failed > 0) {
            builder.append(", ").append(failed).append(" failed");
        }
        if (warnings > 0) {
            builder.append(", ").append(warnings).append(" warnings");
        }
        return builder.toString();
    }

    /**
     * Formats a batch of summaries into a single multi-line string.
     *
     * <p>Each summary occupies one line, separated by a newline. When the
     * list is empty, a placeholder line is returned so the log output is
     * never blank. The input list is not modified (pure function).</p>
     *
     * @param summaries the per-registry summaries to format
     * @return the concatenated summary lines, or a placeholder when the
     *         list is empty
     * @throws IllegalArgumentException if {@code summaries} is {@code null}
     */
    public static String formatAllSummaries(List<DatapackLoadSummary> summaries) {
        if (summaries == null) {
            throw new IllegalArgumentException("summaries must not be null");
        }
        if (summaries.isEmpty()) {
            return "No datapack load summary.";
        }
        return summaries.stream()
                .map(DatapackLoadSummary::formatSummary)
                .collect(Collectors.joining("\n"));
    }

    /**
     * Builds one summary per measured registry from a validation report.
     *
     * <p>All ten framework registries are emitted in canonical order, even
     * when a registry has no files. WARN diagnostics are counted per declaring
     * registry (the issue's {@code source}).</p>
     *
     * @param report the report produced by {@link DatapackValidator}
     * @return an immutable list of summaries in canonical registry order
     */
    public static List<DatapackLoadSummary> fromReport(ValidationReport report) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        Map<String, ValidationReport.SourceStats> stats = report.sourceStats();
        List<DiagnosticIssue> issues = report.issues();
        List<DatapackLoadSummary> summaries = new ArrayList<>();
        for (String registry : DatapackValidator.REGISTRIES) {
            ValidationReport.SourceStats counts = stats.get(registry);
            if (counts == null) {
                continue;
            }
            int warnings = 0;
            for (DiagnosticIssue issue : issues) {
                if (issue.severity() == DiagnosticIssue.Severity.WARN
                        && registry.equals(issue.source())) {
                    warnings++;
                }
            }
            summaries.add(of(displayName(registry), counts.attempted(), counts.succeeded(),
                    counts.failed(), warnings));
        }
        return List.copyOf(summaries);
    }

    private static String displayName(String registry) {
        return switch (registry) {
            case "guns" -> "gun definitions";
            case "plugins" -> "plugin definitions";
            case "plugin_types" -> "plugin type definitions";
            case "traits" -> "trait definitions";
            case "states" -> "state definitions";
            case "attribute_meta" -> "attribute metadata";
            case "variants" -> "variant definitions";
            case "gun_items" -> "gun item bindings";
            case "plugin_items" -> "plugin item bindings";
            case "shooters" -> "shooter definitions";
            default -> registry;
        };
    }
}
