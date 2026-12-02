package io.github.stefanrichterhuber.dococd.dashboard.metrics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.metrics.PrometheusTextParser.Sample;

class MetricsTest {

    @Test
    void parsesTheExpositionFormat() {
        List<Sample> samples = PrometheusTextParser.parse("""
                # HELP doco_cd_info Information
                # TYPE doco_cd_info gauge
                doco_cd_info{log_level="info",start_time="2026-12-01T08:00:00Z",version="v0.139.0"} 1
                doco_cd_polls_total{repository="github.com/acme/app"} 42 1700000000000
                weird_label{msg="a \\"quoted\\" value, with comma",x="y"} 1.5e3
                plain_metric 7
                infinite{le="+Inf"} +Inf
                """);
        assertEquals(5, samples.size());
        assertEquals("v0.139.0", samples.get(0).label("version"));
        assertEquals(42, samples.get(1).value());
        assertEquals("a \"quoted\" value, with comma", samples.get(2).label("msg"));
        assertEquals(1500, samples.get(2).value());
        assertEquals(7, samples.get(3).value());
        assertEquals(Double.POSITIVE_INFINITY, samples.get(4).value());
    }

    @Test
    void chartsCounterIncreasesAndFiltersRepositories() {
        MetricsStore store = new MetricsStore(Duration.ofHours(1));
        Instant t0 = Instant.parse("2026-12-02T10:00:00Z");
        store.add("a", t0, samples(10, 5));
        store.add("a", t0.plusSeconds(60), samples(13, 5));
        store.add("a", t0.plusSeconds(120), samples(2, 6)); // doco-cd restarted: counter reset
        store.add("a", t0.plusSeconds(180), samples(4, 6));

        var view = store.view("a", Duration.ofMinutes(4), 4, r -> true, t0.plusSeconds(240));
        var deployments = view.series().stream().filter(s -> s.key().equals("DEPLOYMENTS")).findFirst().orElseThrow();
        // one-minute buckets from t0: the first scrape has no increase; then +3; after the reset the whole new
        // value (2 + 6) counts; then +2
        assertNull(deployments.points().get(0).v());
        assertEquals(3.0, deployments.points().get(1).v());
        assertEquals(8.0, deployments.points().get(2).v());
        assertEquals(2.0, deployments.points().get(3).v());

        var onlyApp = store.view("a", Duration.ofMinutes(4), 4, r -> r.equals("github.com/acme/app"),
                t0.plusSeconds(240));
        var appDeployments = onlyApp.series().stream().filter(s -> s.key().equals("DEPLOYMENTS")).findFirst()
                .orElseThrow();
        assertEquals(3.0, appDeployments.points().get(1).v());
        assertEquals(1, onlyApp.repositories().size());
        assertEquals("github.com/acme/app", onlyApp.repositories().getFirst().repository());
        assertEquals("v1", store.version("a").orElseThrow());
    }

    private static List<Sample> samples(double app, double other) {
        return PrometheusTextParser.parse("""
                doco_cd_info{version="v1"} 1
                doco_cd_deployments_total{repository="github.com/acme/app"} %s
                doco_cd_deployments_total{repository="github.com/acme/other"} %s
                """.formatted(app, other));
    }
}
