package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.PrometheusDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;

/**
 * Reads a Prometheus-compatible API (Prometheus, VictoriaMetrics with vmalert, Mimir, Thanos). Alerts come from
 * /api/v1/alerts; only those carrying all of the instance's prometheus.labels belong to it. Metrics come from
 * /api/v1/query_range and /api/v1/query, with PromQL the dashboard built or a project declared (never from the
 * browser).
 */
@Singleton
public class PrometheusClient {

    /** Label that names the Compose project an alert is about, and the service. */
    public static final String PROJECT_LABEL = "project";
    public static final String SERVICE_LABEL = "service";

    /**
     * A firing or pending alert. project and service come from its labels (null when it is about the host); labels
     * are all of them except masked ones. The alert's current value is left out: it changes with every evaluation.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Alert(String name, String state, String severity, String summary, String description,
            String activeAt, String project, String service, Map<String, String> labels) {

        public boolean firing() {
            return "firing".equals(state);
        }
    }

    /** The alerts of an instance, or why they are unknown. */
    public record Alerts(List<Alert> alerts, String error) {

        static Alerts failed(String error) {
            return new Alerts(List.of(), error);
        }
    }

    /** At most this many series of one query are kept: the largest ones (by their average). */
    static final int MAX_SERIES = 20;

    /** A series: its labels and one value per requested step (null where Prometheus has none, or NaN/Inf). */
    public record TimeSeries(Map<String, String> labels, Double[] values) {
    }

    /**
     * The answer to a query: the kept series, how many there were in all (more than series.size() when capped), or
     * why there are none.
     */
    public record Matrix(List<TimeSeries> series, int total, String error) {

        static Matrix failed(String error) {
            return new Matrix(List.of(), 0, error);
        }
    }

    private final ObjectMapper json;
    private final Registry registry;
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();

    @Inject
    public PrometheusClient(ObjectMapper json, Registry registry) {
        this.json = json;
        this.registry = registry;
    }

    /** The firing and pending alerts of the instance's host. */
    public Alerts alerts(InstanceDef def) {
        PrometheusDef p = def.prometheus().orElseThrow();
        HttpClient client = client(def);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(p.url() + "/api/v1/alerts"))
                    .timeout(def.timeout()).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Alerts.failed("Prometheus answered " + response.statusCode());
            }
            JsonNode answer = json.readTree(response.body());
            if (!"success".equals(answer.path("status").asString(""))) {
                return Alerts.failed("Prometheus answered: " + answer.path("error").asString("no alerts"));
            }
            return new Alerts(parse(answer, p.labels(), registry::masked), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Alerts.failed("interrupted");
        } catch (Exception e) {
            return Alerts.failed("Prometheus not reachable: " + DocoCdClients.rootMessage(e));
        }
    }

    /** A range query: values at start, start + step, ... up to end (inclusive), steps() of them. */
    public CompletableFuture<Matrix> queryRange(InstanceDef def, String promql, Instant start, Instant end,
            Duration step) {
        int steps = steps(start, end, step);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("query", promql);
        params.put("start", seconds(start));
        params.put("end", seconds(end));
        params.put("step", PromQL.duration(step));
        return get(def, "/api/v1/query_range", params, answer -> matrix(answer, start, step, steps));
    }

    /** An instant query: one value per series, at time at. */
    public CompletableFuture<Matrix> query(InstanceDef def, String promql, Instant at) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("query", promql);
        params.put("time", seconds(at));
        return get(def, "/api/v1/query", params, PrometheusClient::vector);
    }

    /** How many values a range query from start to end returns. */
    public static int steps(Instant start, Instant end, Duration step) {
        return (int) (Duration.between(start, end).toMillis() / step.toMillis()) + 1;
    }

    private CompletableFuture<Matrix> get(InstanceDef def, String path, Map<String, String> params,
            java.util.function.Function<JsonNode, Matrix> parse) {
        PrometheusDef p = def.prometheus().orElseThrow();
        String query = params.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(p.url() + path + "?" + query))
                .timeout(def.timeout()).header("Accept", "application/json").GET().build();
        return client(def).sendAsync(request, HttpResponse.BodyHandlers.ofString()).handle((response, e) -> {
            if (e != null) {
                return Matrix.failed("Prometheus not reachable: " + DocoCdClients.rootMessage(e));
            }
            try {
                JsonNode answer = json.readTree(response.body());
                if (response.statusCode() != 200 || !"success".equals(answer.path("status").asString(""))) {
                    String error = answer.path("error").asString("");
                    return Matrix.failed("Prometheus answered " + response.statusCode()
                            + (error.isBlank() ? "" : ": " + error));
                }
                return parse.apply(answer);
            } catch (RuntimeException x) {
                return Matrix.failed("Prometheus answered " + response.statusCode() + " with an unreadable body");
            }
        });
    }

    private HttpClient client(InstanceDef def) {
        return clients.computeIfAbsent(def.id(), id -> HttpClients.create(def.timeout(), def.tlsInsecure(),
                def.trustStore(), def.trustStorePassword()));
    }

    private static String seconds(Instant t) {
        return String.format(java.util.Locale.ROOT, "%.3f", t.toEpochMilli() / 1000.0);
    }

    /**
     * The series of a range query answer (resultType matrix), each value put into the step it belongs to (nearest
     * step, within half a step); the MAX_SERIES largest are kept.
     */
    static Matrix matrix(JsonNode answer, Instant start, Duration step, int steps) {
        List<TimeSeries> all = new ArrayList<>();
        double startSeconds = start.toEpochMilli() / 1000.0;
        double stepSeconds = step.toMillis() / 1000.0;
        for (JsonNode r : answer.path("data").path("result")) {
            Double[] values = new Double[steps];
            for (JsonNode v : r.path("values")) {
                double t = number(v.get(0));
                long index = Math.round((t - startSeconds) / stepSeconds);
                if (index >= 0 && index < steps && Math.abs(t - (startSeconds + index * stepSeconds)) <= stepSeconds / 2) {
                    values[(int) index] = finite(number(v.get(1)));
                }
            }
            all.add(new TimeSeries(labels(r.path("metric")), values));
        }
        return capped(all);
    }

    /** The series of an instant query answer (resultType vector; a scalar counts as one series without labels). */
    static Matrix vector(JsonNode answer) {
        JsonNode data = answer.path("data");
        List<TimeSeries> all = new ArrayList<>();
        if ("scalar".equals(data.path("resultType").asString(""))) {
            all.add(new TimeSeries(Map.of(), new Double[] { finite(number(data.path("result").get(1))) }));
        } else {
            for (JsonNode r : data.path("result")) {
                all.add(new TimeSeries(labels(r.path("metric")), new Double[] { finite(number(r.path("value").get(1))) }));
            }
        }
        return capped(all);
    }

    private static Matrix capped(List<TimeSeries> all) {
        if (all.size() <= MAX_SERIES) {
            return new Matrix(List.copyOf(all), all.size(), null);
        }
        List<TimeSeries> kept = all.stream().sorted(Comparator.comparingDouble(PrometheusClient::average).reversed())
                .limit(MAX_SERIES).toList();
        return new Matrix(kept, all.size(), null);
    }

    private static double average(TimeSeries s) {
        double sum = 0;
        int n = 0;
        for (Double v : s.values()) {
            if (v != null) {
                sum += v;
                n++;
            }
        }
        return n == 0 ? Double.NEGATIVE_INFINITY : sum / n;
    }

    private static Map<String, String> labels(JsonNode metric) {
        Map<String, String> labels = new TreeMap<>();
        metric.properties().forEach(e -> labels.put(e.getKey(), e.getValue().asString("")));
        return labels;
    }

    /** A sample's time or value: Prometheus writes times as numbers and values as strings ("NaN", "+Inf" too). */
    private static double number(JsonNode n) {
        if (n == null || n.isNull()) {
            return Double.NaN;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        try {
            return Double.parseDouble(n.asString("").replace("+Inf", "Infinity").replace("-Inf", "-Infinity"));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static Double finite(double v) {
        return Double.isFinite(v) ? v : null;
    }

    /**
     * The alerts of an /api/v1/alerts answer that carry all of match, firing first, then by name, project and
     * service; inactive ones are left out.
     */
    static List<Alert> parse(JsonNode answer, Map<String, String> match, java.util.function.Predicate<String> masked) {
        List<Alert> result = new ArrayList<>();
        for (JsonNode a : answer.path("data").path("alerts")) {
            String state = a.path("state").asString("");
            if (!"firing".equals(state) && !"pending".equals(state)) {
                continue;
            }
            Map<String, String> labels = new TreeMap<>();
            a.path("labels").properties().forEach(e -> labels.put(e.getKey(), e.getValue().asString("")));
            if (!match.entrySet().stream().allMatch(m -> m.getValue().equals(labels.get(m.getKey())))) {
                continue;
            }
            JsonNode annotations = a.path("annotations");
            Map<String, String> shown = new TreeMap<>(labels);
            shown.keySet().removeIf(masked);
            result.add(new Alert(labels.getOrDefault("alertname", "unnamed"), state, labels.get("severity"),
                    text(annotations, "summary"), text(annotations, "description"), text(a, "activeAt"),
                    blankToNull(labels.get(PROJECT_LABEL)), blankToNull(labels.get(SERVICE_LABEL)), shown));
        }
        result.sort(Comparator.comparing((Alert x) -> !x.firing()).thenComparing(Alert::name)
                .thenComparing(x -> x.project() == null ? "" : x.project())
                .thenComparing(x -> x.service() == null ? "" : x.service()));
        return result;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : blankToNull(v.asString(""));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
