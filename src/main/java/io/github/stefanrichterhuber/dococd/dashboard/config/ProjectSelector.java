package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The projects a tenant is limited to, by their containers' labels (tenants.&lt;id&gt;.projects.labels). Every label
 * name must be present with a value that matches one of its patterns; in a pattern, * stands for any characters and ?
 * for one, everything else is literal (case-sensitive). An empty selector matches everything.
 */
public final class ProjectSelector {

    public static final ProjectSelector NONE = new ProjectSelector(Map.of());

    /** Label name -> patterns, any of which may match its value. */
    private final Map<String, List<Pattern>> labels;

    private ProjectSelector(Map<String, List<Pattern>> labels) {
        this.labels = labels;
    }

    /**
     * The selector of the configured labels; problems are added for empty names or patterns and for masked labels,
     * whose values the dashboard never sees.
     */
    public static ProjectSelector of(Map<String, List<String>> configured, Predicate<String> masked, String where,
            List<String> problems) {
        if (configured == null || configured.isEmpty()) {
            return NONE;
        }
        Map<String, List<Pattern>> labels = new LinkedHashMap<>();
        new java.util.TreeMap<>(configured).forEach((name, patterns) -> {
            String key = name == null ? "" : name.strip();
            if (key.isEmpty()) {
                problems.add(where + ": a label name must not be empty");
                return;
            }
            if (masked.test(key)) {
                problems.add(where + "." + key + ": the label is masked (masked-labels), so the dashboard never sees"
                        + " its value and cannot select projects by it");
                return;
            }
            List<String> values = patterns == null ? List.of() : patterns.stream().map(String::strip).toList();
            if (values.isEmpty() || values.stream().anyMatch(String::isEmpty)) {
                problems.add(where + "." + key + ": a pattern must not be empty (use \"*\" for any value)");
                return;
            }
            labels.put(key, values.stream().map(ProjectSelector::glob).toList());
        });
        return labels.isEmpty() ? NONE : new ProjectSelector(Map.copyOf(labels));
    }

    /** A glob as a regular expression: * any characters, ? one character, the rest literal. */
    static Pattern glob(String pattern) {
        StringBuilder regex = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            if (c == '*' || c == '?') {
                if (!literal.isEmpty()) {
                    regex.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                regex.append(c == '*' ? ".*" : ".");
            } else {
                literal.append(c);
            }
        }
        if (!literal.isEmpty()) {
            regex.append(Pattern.quote(literal.toString()));
        }
        return Pattern.compile(regex.toString(), Pattern.DOTALL);
    }

    public boolean isEmpty() {
        return labels.isEmpty();
    }

    /** Whether one container's (or service's) labels carry every selected label with a matching value. */
    public boolean matches(Map<String, String> containerLabels) {
        if (labels.isEmpty()) {
            return true;
        }
        if (containerLabels == null) {
            return false;
        }
        return labels.entrySet().stream().allMatch(e -> {
            String value = containerLabels.get(e.getKey());
            return value != null && e.getValue().stream().anyMatch(p -> p.matcher(value).matches());
        });
    }

    /** Whether one of the label sets (a project's containers, a stack's services) matches. */
    public boolean matchesAny(Collection<Map<String, String>> labelSets) {
        return labels.isEmpty() || labelSets != null && labelSets.stream().anyMatch(this::matches);
    }

    @Override
    public String toString() {
        return labels.entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue().stream().map(Pattern::pattern).toList())
                .collect(Collectors.joining(", ", "ProjectSelector[", "]"));
    }
}
