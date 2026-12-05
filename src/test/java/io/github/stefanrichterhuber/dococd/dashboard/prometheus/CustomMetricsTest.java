package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.CustomMetric;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.ServiceLabels;

class CustomMetricsTest {

    private static List<CustomMetric> parse(ServiceLabels... services) {
        return CustomMetrics.parse(List.of(services), n -> n.contains("token"));
    }

    @Test
    void theShortAndTheLongFormDeclareAMetric() {
        var metrics = parse(new ServiceLabels("app", Map.of(
                "doco-cd-dashboard.metric.messages", "sum(rate(ntfy_messages_published_success[$__rate_interval]))",
                "doco-cd-dashboard.metric.battery.query", "zigbee2mqtt_device_battery",
                "doco-cd-dashboard.metric.battery.title", "Battery",
                "doco-cd-dashboard.metric.battery.unit", "percent",
                "doco-cd-dashboard.metric.battery.legend", "{{device}}",
                "com.docker.compose.service", "app")));
        assertEquals(List.of("battery", "messages"), metrics.stream().map(CustomMetric::id).toList());
        var battery = metrics.getFirst();
        assertEquals(new CustomMetric("battery", "app", "Battery", "percent", "zigbee2mqtt_device_battery",
                "{{device}}", false, null), battery);
        var messages = metrics.get(1);
        assertEquals("messages", messages.title(), "the id is the title when there is none");
        assertNull(messages.unit());
        assertNull(messages.error());
    }

    @Test
    void definitionsThatCannotRunKeepTheirError() {
        Map<String, String> labels = new HashMap<>();
        labels.put("doco-cd-dashboard.metric.Bad_ID", "up");
        labels.put("doco-cd-dashboard.metric.notitle.title", "Only a title");
        labels.put("doco-cd-dashboard.metric.long", "x".repeat(CustomMetrics.MAX_QUERY + 1));
        labels.put("doco-cd-dashboard.metric.weird.query", "up");
        labels.put("doco-cd-dashboard.metric.weird.unit", "furlongs");
        labels.put("doco-cd-dashboard.metric.wobbly.query", "up");
        labels.put("doco-cd-dashboard.metric.wobbly.stack", "yes");
        var metrics = parse(new ServiceLabels("app", labels));
        assertEquals(5, metrics.size());
        metrics.forEach(m -> assertNull(m.query(), m.id() + " must not run"));
        assertTrue(metrics.get(0).error().contains("'Bad_ID' is not a valid metric id"), metrics.get(0).error());
        assertTrue(metrics.get(1).error().contains("longer than 1000"), metrics.get(1).error());
        assertTrue(metrics.get(2).error().contains("No query: set doco-cd-dashboard.metric.notitle"),
                metrics.get(2).error());
        assertTrue(metrics.get(3).error().contains("Unknown unit 'furlongs'"), metrics.get(3).error());
        assertTrue(metrics.get(4).error().contains("stack is true or false, not 'yes'"), metrics.get(4).error());
    }

    @Test
    void aMetricCanBeStacked() {
        var metrics = parse(new ServiceLabels("app", Map.of(
                "doco-cd-dashboard.metric.levels.query", "sum by (level) (rate(log_lines_total[$__rate_interval]))",
                "doco-cd-dashboard.metric.levels.stack", "true",
                "doco-cd-dashboard.metric.flat.query", "up",
                "doco-cd-dashboard.metric.flat.stack", "False")));
        // "stack" is a field, not part of the id (before, levels.stack became a metric of its own)
        assertEquals(List.of("flat", "levels"), metrics.stream().map(CustomMetric::id).toList());
        assertFalse(metrics.get(0).stack());
        assertTrue(metrics.get(1).stack());
        assertNull(metrics.get(1).error());
    }

    @Test
    void theFirstServiceByNameWinsAConflict() {
        var metrics = parse(new ServiceLabels("web", Map.of("doco-cd-dashboard.metric.up", "up{job=\"web\"}")),
                new ServiceLabels("api", Map.of("doco-cd-dashboard.metric.up", "up{job=\"api\"}")));
        assertEquals(1, metrics.size());
        assertEquals("api", metrics.getFirst().service());
        assertEquals("up{job=\"api\"}", metrics.getFirst().query());
    }

    @Test
    void maskedLabelsAreIgnored() {
        assertEquals(List.of(), parse(new ServiceLabels("app", Map.of("doco-cd-dashboard.metric.token", "up"))));
    }

    @Test
    void atMostTwelveMetricsAreShown() {
        Map<String, String> labels = new HashMap<>();
        for (int i = 0; i < 15; i++) {
            labels.put("doco-cd-dashboard.metric.m" + (char) ('a' + i), "up");
        }
        var metrics = parse(new ServiceLabels("app", labels));
        assertEquals(CustomMetrics.MAX_METRICS + 1, metrics.size());
        assertEquals("more", metrics.getLast().id());
        assertTrue(metrics.getLast().error().contains("3 more were left out"), metrics.getLast().error());
    }

    @Test
    void stackIsTrueOrFalse() {
        var metrics = parse(new ServiceLabels("app", Map.of(
                "doco-cd-dashboard.metric.a.query", "up",
                "doco-cd-dashboard.metric.a.stack", "True",
                "doco-cd-dashboard.metric.b", "up",
                "doco-cd-dashboard.metric.c.query", "up",
                "doco-cd-dashboard.metric.c.stack", "yes")));
        assertTrue(metrics.get(0).stack());
        assertTrue(!metrics.get(1).stack(), "not stacked without the label");
        assertNull(metrics.get(2).query());
        assertTrue(metrics.get(2).error().contains("stack is true or false"), metrics.get(2).error());
    }
}
