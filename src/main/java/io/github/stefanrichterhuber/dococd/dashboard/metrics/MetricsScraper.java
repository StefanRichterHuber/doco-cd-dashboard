package io.github.stefanrichterhuber.dococd.dashboard.metrics;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;

/** Scrapes doco-cd's Prometheus endpoint (METRICS_PORT) into the {@link MetricsStore}; called by the monitor. */
@Singleton
public class MetricsScraper {

    private final MetricsStore store;
    private final LiveEvents events;
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();

    @Inject
    public MetricsScraper(MetricsStore store, LiveEvents events) {
        this.store = store;
        this.events = events;
    }

    public MetricsStore store() {
        return store;
    }

    /** Scrapes the instance once; returns the error when it failed. */
    public Optional<String> scrape(InstanceDef def) {
        if (def.metricsUrl().isEmpty()) {
            return Optional.empty();
        }
        HttpClient client = clients.computeIfAbsent(def.id(), id -> HttpClients.create(def.timeout(),
                def.tlsInsecure(), def.trustStore(), def.trustStorePassword()));
        try {
            HttpRequest request = HttpRequest.newBuilder(def.metricsUrl().get())
                    .timeout(def.timeout())
                    .header("Accept", "text/plain;version=0.0.4")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Optional.of("metrics endpoint answered " + response.statusCode());
            }
            store.add(def.id(), Instant.now(), PrometheusTextParser.parse(response.body()));
            events.publish("metrics", def.id());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.of("interrupted");
        } catch (Exception e) {
            return Optional.of("metrics endpoint not reachable: " + DocoCdClients.rootMessage(e));
        }
    }
}
