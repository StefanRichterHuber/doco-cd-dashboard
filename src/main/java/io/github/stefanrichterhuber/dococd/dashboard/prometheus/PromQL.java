package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds PromQL on the server. Label values (from the configuration or from doco-cd) always go into quoted string
 * literals, so they cannot change the query; the browser never sends PromQL.
 */
public final class PromQL {

    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

    private PromQL() {
    }

    /** A PromQL string literal: control characters become spaces, backslash and quote are escaped. */
    public static String quote(String value) {
        String clean = CONTROL.matcher(value == null ? "" : value).replaceAll(" ");
        return '"' + clean.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * A series selector: metric{name="value",...,extra...}. labels are equality matchers (values quoted); extra are
     * matchers written by the dashboard itself, e.g. mode="idle".
     */
    public static String selector(String metric, Map<String, String> labels, String... extra) {
        List<String> matchers = new ArrayList<>();
        labels.forEach((name, value) -> matchers.add(name + "=" + quote(value)));
        matchers.addAll(List.of(extra));
        return metric + "{" + String.join(",", matchers) + "}";
    }

    /** A regular expression (RE2, anchored by PromQL) that matches exactly one of the values. */
    public static String anyOf(Collection<String> values) {
        return values.stream().sorted().map(v -> v.replaceAll("[\\\\.+*?()|\\[\\]{}^$]", "\\\\$0"))
                .collect(Collectors.joining("|"));
    }

    /** A duration as PromQL writes it, in whole seconds, e.g. 120s. */
    public static String duration(Duration d) {
        return Math.max(1, d.toSeconds()) + "s";
    }
}
