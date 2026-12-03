package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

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
 * /api/v1/alerts; only those carrying all of the instance's prometheus.labels belong to it.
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
        HttpClient client = clients.computeIfAbsent(def.id(), id -> HttpClients.create(def.timeout(),
                def.tlsInsecure(), def.trustStore(), def.trustStorePassword()));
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
