package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.PrometheusDef;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alerts;

class PrometheusClientTest {

    private static final String ANSWER = """
            {"status":"success","data":{"alerts":[
              {"labels":{"alertname":"LogCrash","host":"pi","project":"shop","service":"app","severity":"critical"},
               "annotations":{"summary":"app panicked","description":" "},"state":"pending",
               "activeAt":"2026-12-03T10:00:00Z","value":"3e+00"},
              {"labels":{"alertname":"LogErrors","host":"pi","project":"shop","api_token":"s3cr3t"},
               "annotations":{"summary":"errors"},"state":"firing","activeAt":"2026-12-03T09:00:00Z","value":"1"},
              {"labels":{"alertname":"DiskFull","host":"pi"},"annotations":{},"state":"firing",
               "activeAt":"2026-12-03T08:00:00Z","value":"93"},
              {"labels":{"alertname":"LogErrors","host":"other","project":"shop"},"annotations":{},
               "state":"firing","activeAt":"2026-12-03T09:00:00Z","value":"1"},
              {"labels":{"alertname":"Watchdog","host":"pi"},"annotations":{},"state":"inactive","value":"1"}
            ]}}""";

    static List<Alert> parse(String answer) {
        return PrometheusClient.parse(JsonMapper.builder().build().readTree(answer), Map.of("host", "pi"),
                name -> name.contains("token"));
    }

    @Test
    void keepsActiveAlertsOfTheInstanceFiringFirst() {
        List<Alert> alerts = parse(ANSWER);
        assertEquals(List.of("DiskFull", "LogErrors", "LogCrash"), alerts.stream().map(Alert::name).toList());
        Alert disk = alerts.get(0);
        assertNull(disk.project());
        assertNull(disk.summary());
        Alert errors = alerts.get(1);
        assertTrue(errors.firing());
        assertEquals("shop", errors.project());
        assertNull(errors.service());
        assertFalse(errors.labels().containsKey("api_token"), "masked labels are left out");
        Alert crash = alerts.get(2);
        assertEquals("pending", crash.state());
        assertEquals("app", crash.service());
        assertEquals("critical", crash.severity());
        assertEquals("app panicked", crash.summary());
        assertNull(crash.description(), "blank annotations count as missing");
        assertEquals("2026-12-03T10:00:00Z", crash.activeAt());
    }

    @Test
    void theValueDoesNotMakeAlertsDiffer() {
        assertEquals(parse(ANSWER), parse(ANSWER.replace("3e+00", "4e+00").replace("\"93\"", "\"94\"")));
    }

    @Test
    void anUnreachablePrometheusIsAnError() {
        InstanceDef def = new InstanceDef("pi", "Pi", URI.create("http://127.0.0.1:1"), "k", Optional.empty(),
                Optional.empty(), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1),
                false, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new PrometheusDef(URI.create("http://127.0.0.1:1"), Map.of())));
        Alerts answer = new PrometheusClient(JsonMapper.builder().build(), null).alerts(def);
        assertTrue(answer.alerts().isEmpty());
        assertTrue(answer.error().startsWith("Prometheus not reachable"), answer.error());
    }

    @Test
    void theMonitorTellsBrowsersOnlyAboutChanges() {
        InstanceDef def = new InstanceDef("pi", "Pi", URI.create("http://doco-cd"), "k", Optional.empty(),
                Optional.empty(), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1),
                false, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new PrometheusDef(URI.create("http://prometheus:9090"), Map.of())));
        List<Alerts> answers = new ArrayList<>(List.of(new Alerts(parse(ANSWER), null),
                new Alerts(parse(ANSWER.replace("3e+00", "5")), null), new Alerts(List.of(), "Prometheus answered 503"),
                new Alerts(List.of(), "Prometheus answered 503")));
        PrometheusClient client = new PrometheusClient(null, null) {
            @Override
            public Alerts alerts(InstanceDef d) {
                return answers.removeFirst();
            }
        };
        List<String> published = new ArrayList<>();
        LiveEvents events = new LiveEvents() {
            @Override
            public void publish(String type, String id) {
                published.add(type + ":" + id);
            }
        };
        AlertsMonitor monitor = new AlertsMonitor(client, events);
        assertTrue(monitor.get("pi").alerts().isEmpty());
        monitor.refresh(def);
        monitor.refresh(def);
        assertEquals(List.of("instance:pi"), published, "a new value alone is no change");
        assertEquals(3, monitor.get("pi").alerts().size());
        monitor.refresh(def);
        monitor.refresh(def);
        assertEquals(List.of("instance:pi", "instance:pi"), published);
        assertEquals("Prometheus answered 503", monitor.get("pi").error());

        // an instance without Prometheus is never asked
        InstanceDef without = new InstanceDef("x", "X", URI.create("http://doco-cd"), "k", Optional.empty(),
                Optional.empty(), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1),
                false, Optional.empty(), Optional.empty(), Optional.empty());
        monitor.refresh(without);
        assertEquals(2, published.size());
    }
}
