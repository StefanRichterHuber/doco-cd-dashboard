package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.jboss.logging.Logger;

/**
 * Metrics a project declares on its services, as compose labels:
 *
 * <pre>
 * doco-cd-dashboard.metric.messages: sum(rate(ntfy_messages_published_success[$__rate_interval]))
 * doco-cd-dashboard.metric.battery.query: zigbee2mqtt_device_battery
 * doco-cd-dashboard.metric.battery.title: Battery
 * doco-cd-dashboard.metric.battery.unit: percent
 * doco-cd-dashboard.metric.battery.legend: {{device}}
 * doco-cd-dashboard.metric.battery.stack: false
 * </pre>
 *
 * The query runs as written (only $__rate_interval is replaced); a definition that cannot run is kept with an error,
 * so the project page can say what is wrong.
 */
public final class CustomMetrics {

    private static final Logger LOG = Logger.getLogger(CustomMetrics.class);

    public static final String PREFIX = "doco-cd-dashboard.metric.";
    public static final String RATE_INTERVAL = "$__rate_interval";
    public static final int MAX_METRICS = 12;
    public static final int MAX_QUERY = 1000;
    public static final Set<String> UNITS = Set.of("count", "bytes", "bytes/s", "seconds", "percent", "ratio",
            "cores");
    private static final Set<String> FIELDS = Set.of("query", "title", "unit", "legend", "stack");
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]*");

    /**
     * A declared metric; error is set when it cannot be shown (then query may be null). stack: its series add up to a
     * meaningful total (requests by status, log lines by level), so the chart starts as stacked areas.
     */
    public record CustomMetric(String id, String service, String title, String unit, String query, String legend,
            boolean stack, String error) {
    }

    /** One service's labels (without masked ones). */
    public record ServiceLabels(String service, Map<String, String> labels) {
    }

    private CustomMetrics() {
    }

    /**
     * The metrics declared on a project's services, in the order of their ids. When services declare the same id
     * differently, the first service by name wins. At most MAX_METRICS; when there are more, a last entry says so.
     */
    public static List<CustomMetric> parse(List<ServiceLabels> services, Predicate<String> masked) {
        Map<String, CustomMetric> byId = new TreeMap<>();
        services.stream().filter(s -> s.labels() != null)
                .sorted(java.util.Comparator.comparing(s -> s.service() == null ? "" : s.service()))
                .forEach(s -> parse(s.service(), s.labels(), masked).forEach(m -> {
                    CustomMetric before = byId.putIfAbsent(m.id(), m);
                    if (before != null && !sameDefinition(before, m)) {
                        LOG.debugf("Metric %s is declared differently on services %s and %s; using the one of %s",
                                m.id(), before.service(), m.service(), before.service());
                    }
                }));
        List<CustomMetric> all = new ArrayList<>(byId.values());
        if (all.size() <= MAX_METRICS) {
            return List.copyOf(all);
        }
        List<CustomMetric> kept = new ArrayList<>(all.subList(0, MAX_METRICS));
        kept.add(new CustomMetric("more", null, "More metrics", null, null, null, false, "Only " + MAX_METRICS
                + " metrics per project are shown; " + (all.size() - MAX_METRICS) + " more were left out."));
        return List.copyOf(kept);
    }

    /** The metrics declared in one service's labels. */
    static List<CustomMetric> parse(String service, Map<String, String> labels, Predicate<String> masked) {
        Map<String, Map<String, String>> fields = new LinkedHashMap<>();
        labels.forEach((name, value) -> {
            if (name == null || !name.startsWith(PREFIX) || masked.test(name)) {
                return;
            }
            String rest = name.substring(PREFIX.length());
            int dot = rest.lastIndexOf('.');
            String id = rest;
            String field = "query";
            if (dot > 0 && FIELDS.contains(rest.substring(dot + 1))) {
                id = rest.substring(0, dot);
                field = rest.substring(dot + 1);
            }
            fields.computeIfAbsent(id, k -> new LinkedHashMap<>()).putIfAbsent(field, value == null ? "" : value.strip());
        });
        List<CustomMetric> result = new ArrayList<>();
        fields.forEach((id, f) -> result.add(metric(id, service, f)));
        return result;
    }

    private static CustomMetric metric(String id, String service, Map<String, String> f) {
        String title = blankToNull(f.get("title"));
        String unit = blankToNull(f.get("unit"));
        String query = blankToNull(f.get("query"));
        String legend = blankToNull(f.get("legend"));
        String stack = blankToNull(f.get("stack"));
        String shown = title == null ? id : title;
        String error = null;
        if (!ID.matcher(id).matches()) {
            error = "'" + id + "' is not a valid metric id: lower-case letters, digits and dashes";
        } else if (query == null) {
            error = "No query: set " + PREFIX + id + " or " + PREFIX + id + ".query";
        } else if (query.length() > MAX_QUERY) {
            error = "The query is longer than " + MAX_QUERY + " characters";
        } else if (unit != null && !UNITS.contains(unit)) {
            error = "Unknown unit '" + unit + "'; one of " + new java.util.TreeSet<>(UNITS);
        } else if (stack != null && !stack.equalsIgnoreCase("true") && !stack.equalsIgnoreCase("false")) {
            error = "stack is true or false, not '" + stack + "'";
        }
        return new CustomMetric(id, service, shown, unit, error == null ? query : null, legend,
                error == null && "true".equalsIgnoreCase(stack), error);
    }

    private static boolean sameDefinition(CustomMetric a, CustomMetric b) {
        return Objects.equals(a.query(), b.query()) && Objects.equals(a.title(), b.title())
                && Objects.equals(a.unit(), b.unit()) && Objects.equals(a.legend(), b.legend())
                && a.stack() == b.stack() && Objects.equals(a.error(), b.error());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
