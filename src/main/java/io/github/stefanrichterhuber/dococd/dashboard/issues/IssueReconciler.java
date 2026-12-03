package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The rules for reports that nobody reviews first (alert reactions): one issue per key, findings reported once.
 * <ul>
 * <li>no issue with the key: create one;</li>
 * <li>open, only findings it already reports: nothing;</li>
 * <li>open, new findings: comment with the new ones, remember them;</li>
 * <li>closed, only known findings: nothing (whoever closed it accepted them);</li>
 * <li>closed, new findings: reopen, comment with the new ones, remember them.</li>
 * </ul>
 */
public final class IssueReconciler {

    public enum Decision {
        NOTHING,
        CREATE,
        COMMENT,
        REOPEN
    }

    /** The dashboard's issue for a key, with its state. */
    public record Existing(Issue issue, IssueState state) {
    }

    private IssueReconciler() {
    }

    public static Decision decide(Optional<Existing> existing, List<Finding> findings) {
        if (findings.isEmpty()) {
            return Decision.NOTHING;
        }
        if (existing.isEmpty()) {
            return Decision.CREATE;
        }
        if (fresh(existing.get(), findings).isEmpty()) {
            return Decision.NOTHING;
        }
        return existing.get().issue().open() ? Decision.COMMENT : Decision.REOPEN;
    }

    /** The findings the issue does not report yet. */
    public static List<Finding> fresh(Existing existing, List<Finding> findings) {
        Set<String> seen = Set.copyOf(existing.state().seen());
        return findings.stream().filter(f -> !seen.contains(f.hash())).toList();
    }

    /**
     * The dashboard's issue for the key among the given ones: only issues with a readable marker of that key; open
     * ones win over closed ones, newer (higher number) over older.
     */
    public static Optional<Existing> pickExisting(List<Issue> issues, String key) {
        return issues.stream()
                .map(i -> IssueState.parse(i.body()).filter(s -> key.equals(s.key())).map(s -> new Existing(i, s)))
                .flatMap(Optional::stream)
                .max(Comparator.comparing((Existing e) -> e.issue().open()).thenComparingLong(e -> e.issue().number()));
    }
}
