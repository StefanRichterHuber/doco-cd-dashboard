package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;

/**
 * The last known alerts per instance, refreshed with the instance (called by the monitor). Browsers are told only
 * when the alerts changed, not on every refresh.
 */
@Singleton
public class AlertsMonitor {

    /** Alerts of an instance as of checkedAt; error when Prometheus could not be asked (alerts are then empty). */
    public record State(List<Alert> alerts, String error, Instant checkedAt) {

        public static final State NONE = new State(List.of(), null, null);

        boolean sameAs(State other) {
            return other != null && alerts.equals(other.alerts) && java.util.Objects.equals(error, other.error);
        }
    }

    private final PrometheusClient client;
    private final LiveEvents events;
    private final Map<String, State> states = new ConcurrentHashMap<>();

    @Inject
    public AlertsMonitor(PrometheusClient client, LiveEvents events) {
        this.client = client;
        this.events = events;
    }

    /** Asks Prometheus for the instance's alerts, when it has a Prometheus connection. */
    public void refresh(InstanceDef def) {
        if (def.prometheus().isEmpty()) {
            return;
        }
        var answer = client.alerts(def);
        State next = new State(answer.alerts(), answer.error(), Instant.now());
        State previous = states.put(def.id(), next);
        if (!next.sameAs(previous)) {
            events.publish("instance", def.id());
        }
    }

    public State get(String instance) {
        return states.getOrDefault(instance, State.NONE);
    }
}
