package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.ServiceLabels;

/**
 * Checks a project declares on its services, as compose labels. A check is a PromQL query that returns series only
 * when something is wrong, like the expression of an alert rule; each series it returns is one signal on the service.
 *
 * <pre>
 * doco-cd-dashboard.check.battery: min by (friendly_name) (zigbee2mqtt_device_battery) &lt; 15
 * doco-cd-dashboard.check.battery.severity: warning
 * doco-cd-dashboard.check.battery.title: Battery low
 * doco-cd-dashboard.check.battery.detail: {{friendly_name}} at {{value}} %
 * </pre>
 *
 * A definition that cannot run is kept with an error, so that the overview can say what is wrong.
 */
public final class CustomChecks {

    public static final String PREFIX = "doco-cd-dashboard.check.";
    public static final int MAX_CHECKS = 12;
    public static final int MAX_SERIES = 10;
    public static final Set<String> SEVERITIES = Set.of("critical", "warning", "info");
    private static final Set<String> FIELDS = Set.of("query", "severity", "title", "detail");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*}}");

    /** A declared check of a service; error is set when it cannot run (then query is null). */
    public record CustomCheck(String id, String service, String title, String severity, String query, String detail,
            String error) {
    }

    private CustomChecks() {
    }

    /**
     * The checks declared on a project's services, by service and id. At most MAX_CHECKS; when there are more, a last
     * entry says so (with an error).
     */
    public static List<CustomCheck> parse(List<ServiceLabels> services, Predicate<String> masked) {
        List<CustomCheck> all = new ArrayList<>();
        services.stream().filter(s -> s.labels() != null)
                .sorted(Comparator.comparing(s -> s.service() == null ? "" : s.service()))
                .forEach(s -> LabelGroups.group(PREFIX, s.labels(), FIELDS, masked).entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(e -> all.add(check(e.getKey(), s.service(), e.getValue()))));
        if (all.size() <= MAX_CHECKS) {
            return List.copyOf(all);
        }
        List<CustomCheck> kept = new ArrayList<>(all.subList(0, MAX_CHECKS));
        kept.add(new CustomCheck("more", null, "More checks", "info", null, null, "Only " + MAX_CHECKS
                + " checks per project run; " + (all.size() - MAX_CHECKS) + " more were left out."));
        return List.copyOf(kept);
    }

    private static CustomCheck check(String id, String service, Map<String, String> f) {
        String query = blankToNull(f.get("query"));
        String title = blankToNull(f.get("title"));
        String severity = blankToNull(f.get("severity"));
        String detail = blankToNull(f.get("detail"));
        String error = null;
        if (!CustomMetrics.ID.matcher(id).matches()) {
            error = "'" + id + "' is not a valid check id: lower-case letters, digits and dashes";
        } else if (query == null) {
            error = "No query: set " + PREFIX + id + " or " + PREFIX + id + ".query";
        } else if (query.length() > CustomMetrics.MAX_QUERY) {
            error = "The query is longer than " + CustomMetrics.MAX_QUERY + " characters";
        } else if (severity != null && !SEVERITIES.contains(severity.toLowerCase())) {
            error = "Unknown severity '" + severity + "'; one of " + new TreeSet<>(SEVERITIES);
        }
        return new CustomCheck(id, service, title == null ? id : title,
                severity == null || error != null ? "warning" : severity.toLowerCase(), error == null ? query : null,
                detail, error);
    }

    /**
     * The detail of one series: the template with {{label}} replaced by the series' label values and {{value}} by its
     * value; without a template, the labels as name=value and the value.
     */
    public static String render(String template, Map<String, String> labels, Double value) {
        String shown = value == null ? "no value" : number(value);
        if (template == null) {
            String text = labels.entrySet().stream().filter(e -> !"__name__".equals(e.getKey()))
                    .sorted(Map.Entry.comparingByKey()).map(e -> e.getKey() + "=" + e.getValue())
                    .reduce((a, b) -> a + ", " + b).orElse("");
            return text.isEmpty() ? "Value " + shown : text + ": " + shown;
        }
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String replacement = "value".equals(name) ? shown : labels.getOrDefault(name, "");
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** A value as people read it: integers without decimals, others with up to 2. */
    static String number(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return new java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
                .toPlainString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
