package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Process-wide collection of {@link DiagnosticIssue}s.
 *
 * <p>Warnings emitted by the reload pipeline and by the definition resolver
 * are recorded here in addition to being logged, so diagnostic front-ends can
 * list the same issues without re-running any validator. Issues are kept in
 * insertion order and deduplicated by value; recording an issue that is
 * already present is a no-op.</p>
 *
 * <p>{@link #global()} is the single report instance used by the framework.
 * It is thread-safe: every accessor synchronizes on the report.</p>
 */
public final class ValidationReport {

    private static final ValidationReport GLOBAL = new ValidationReport();

    private final Set<DiagnosticIssue> issues = new LinkedHashSet<>();
    private final Map<String, SourceStats> sourceStats = new LinkedHashMap<>();

    /**
     * Load counts for one source (registry path or diagnostic table).
     *
     * @param attempted entries the loader attempted to read
     * @param succeeded entries that decoded and were accepted
     * @param failed entries rejected by decoding
     */
    public record SourceStats(int attempted, int succeeded, int failed) {
        public SourceStats {
            if (attempted < 0 || succeeded < 0 || failed < 0 || succeeded + failed > attempted) {
                throw new IllegalArgumentException("invalid source stats: attempted=" + attempted
                        + ", succeeded=" + succeeded + ", failed=" + failed);
            }
        }
    }

    /**
     * Stores the load counts of one source, replacing earlier counts.
     *
     * @param source    registry path or diagnostic table name
     * @param attempted number of attempted entries
     * @param succeeded number of accepted entries
     * @param failed    number of rejected entries
     */
    public synchronized void recordSourceStats(
            String source, int attempted, int succeeded, int failed) {
        Objects.requireNonNull(source, "source");
        sourceStats.put(source, new SourceStats(attempted, succeeded, failed));
    }

    /**
     * Returns the recorded load counts of one source.
     *
     * @param source registry path or diagnostic table name
     * @return the counts, or empty when the source was not measured
     */
    public synchronized Optional<SourceStats> statsFor(String source) {
        Objects.requireNonNull(source, "source");
        return Optional.ofNullable(sourceStats.get(source));
    }

    /** Returns an immutable snapshot of all recorded source counts in insertion order. */
    public synchronized Map<String, SourceStats> sourceStats() {
        return Map.copyOf(sourceStats);
    }

    /**
     * Returns the process-wide report instance.
     *
     * @return the global report
     */
    public static ValidationReport global() {
        return GLOBAL;
    }

    /**
     * Records an issue if an equal issue is not already present.
     *
     * @param issue the issue to record
     * @return {@code true} when the issue was newly added; {@code false} when
     *         it was already present
     */
    public synchronized boolean record(DiagnosticIssue issue) {
        Objects.requireNonNull(issue, "issue");
        return issues.add(issue);
    }

    /**
     * Records every issue of another report, preserving iteration order.
     *
     * @param other the report whose issues should be merged
     * @return the number of newly added issues
     */
    public synchronized int recordAll(ValidationReport other) {
        Objects.requireNonNull(other, "other");
        int added = 0;
        for (DiagnosticIssue issue : other.issues()) {
            if (issues.add(issue)) {
                added++;
            }
        }
        return added;
    }

    /**
     * Returns the number of recorded issues.
     *
     * @return the issue count
     */
    public synchronized int size() {
        return issues.size();
    }

    /**
     * Removes an issue equal to the given one.
     *
     * @param issue the issue to remove
     * @return {@code true} when the issue was present and removed
     */
    public synchronized boolean remove(DiagnosticIssue issue) {
        Objects.requireNonNull(issue, "issue");
        return issues.remove(issue);
    }

    /**
     * Removes every issue matching the predicate.
     *
     * @param filter the removal predicate
     * @return the number of removed issues
     */
    public synchronized int removeIf(Predicate<DiagnosticIssue> filter) {
        Objects.requireNonNull(filter, "filter");
        int before = issues.size();
        issues.removeIf(filter);
        return before - issues.size();
    }

    /**
     * Removes every recorded issue.
     */
    public synchronized void clear() {
        issues.clear();
    }

    /**
     * Returns all recorded issues in insertion order.
     *
     * @return an immutable snapshot of every issue
     */
    public synchronized List<DiagnosticIssue> issues() {
        return List.copyOf(issues);
    }

    /**
     * Returns the recorded issues of one severity.
     *
     * @param severity the severity to filter by
     * @return an immutable list of matching issues in insertion order
     */
    public synchronized List<DiagnosticIssue> issues(DiagnosticIssue.Severity severity) {
        Objects.requireNonNull(severity, "severity");
        List<DiagnosticIssue> result = new ArrayList<>();
        for (DiagnosticIssue issue : issues) {
            if (issue.severity() == severity) {
                result.add(issue);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the recorded issues of one source/registry.
     *
     * @param source the source name to filter by (e.g. {@code "guns"})
     * @return an immutable list of matching issues in insertion order
     */
    public synchronized List<DiagnosticIssue> issuesForSource(String source) {
        Objects.requireNonNull(source, "source");
        List<DiagnosticIssue> result = new ArrayList<>();
        for (DiagnosticIssue issue : issues) {
            if (issue.source().equals(source)) {
                result.add(issue);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the recorded issues carrying the given code.
     *
     * @param code the machine-readable issue code
     * @return an immutable list of matching issues in insertion order
     */
    public synchronized List<DiagnosticIssue> issuesWithCode(String code) {
        Objects.requireNonNull(code, "code");
        List<DiagnosticIssue> result = new ArrayList<>();
        for (DiagnosticIssue issue : issues) {
            if (issue.code().equals(code)) {
                result.add(issue);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the definition source conflicts recorded so far.
     *
     * @return an immutable list of conflict issues in insertion order
     */
    public List<DiagnosticIssue> conflicts() {
        return issuesWithCode(DiagnosticIssue.CODE_SOURCE_CONFLICT);
    }

    /**
     * Returns the number of recorded issues of one severity.
     *
     * @param severity the severity to count
     * @return the count
     */
    public synchronized int count(DiagnosticIssue.Severity severity) {
        Objects.requireNonNull(severity, "severity");
        int count = 0;
        for (DiagnosticIssue issue : issues) {
            if (issue.severity() == severity) {
                count++;
            }
        }
        return count;
    }
}
