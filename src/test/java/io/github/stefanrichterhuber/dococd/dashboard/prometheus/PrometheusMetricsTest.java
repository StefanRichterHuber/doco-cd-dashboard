package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.PrometheusDef;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.CustomMetric;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Matrix;

class PrometheusMetricsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void labelValuesAreQuotedAndEscaped() {
        assertEquals("\"a\\\"b\\\\c d\"", PromQL.quote("a\"b\\c\nd"));
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("host", "pi");
        labels.put("project", "x\"}or vector(1)");
        assertEquals("up{host=\"pi\",project=\"x\\\"}or vector(1)\",mode=\"idle\"}",
                PromQL.selector("up", labels, "mode=\"idle\""));
        assertEquals("120s", PromQL.duration(Duration.ofMinutes(2)));
    }

    @Test
    void rangesHaveSixtyToNinetyPointsAndARateWindowOfAtLeastTwoMinutes() {
        PrometheusMetrics.RANGES.values().forEach(r -> {
            long points = r.length().dividedBy(r.step()) + 1;
            assertTrue(points >= 60 && points <= 90, r + ": " + points);
        });
        assertEquals(Duration.ofMinutes(2), PrometheusMetrics.RANGES.get("1h").rateWindow());
        assertEquals(Duration.ofMinutes(40), PrometheusMetrics.RANGES.get("24h").rateWindow());
    }

    @Test
    void theInstanceChartsAllComposeProjectsOrOnlyTheGivenOnes() {
        var p = new PrometheusDef(URI.create("http://prometheus:9090"), Map.of("host", "pi"));
        var all = PrometheusMetrics.instanceCharts(p, null, null, Duration.ofMinutes(2));
        assertEquals(List.of("cpu", "memory", "network"), all.stream().map(PrometheusMetrics.ChartSpec::id).toList());
        assertEquals("sum by (container_label_com_docker_compose_project) (rate(container_cpu_usage_seconds_total"
                + "{host=\"pi\",container_label_com_docker_compose_project!=\"\"}[120s]))",
                all.getFirst().parts().getFirst().query());
        assertEquals("{{container_label_com_docker_compose_project}}", all.getFirst().parts().getFirst().legend());
        assertTrue(all.get(2).parts().get(1).query().contains("interface!~"), all.get(2).parts().get(1).query());
        assertEquals(List.of(true, true, false), all.stream().map(PrometheusMetrics.ChartSpec::stacked).toList());
        // a regular expression of exactly these projects; its characters are matched literally
        var some = PrometheusMetrics.instanceCharts(p, java.util.Set.of("web", "a.b+c"), null, Duration.ofMinutes(2));
        assertEquals("sum by (container_label_com_docker_compose_project) (container_memory_working_set_bytes"
                + "{host=\"pi\",container_label_com_docker_compose_project=~\"a\\\\.b\\\\+c|web\"})",
                some.get(1).parts().getFirst().query());
        assertEquals("a\\.b\\+c|web", PromQL.anyOf(List.of("web", "a.b+c")));
    }

    @Test
    void containerQueriesCarryTheInstanceLabelsAndTheProject() {
        var p = new PrometheusDef(URI.create("http://prometheus:9090"), Map.of("host", "pi"));
        var charts = PrometheusMetrics.containerCharts(p, "shop", Duration.ofMinutes(2));
        assertEquals(List.of("cpu", "memory", "network"), charts.stream().map(PrometheusMetrics.ChartSpec::id).toList());
        assertEquals("sum by (container_label_com_docker_compose_service) (rate(container_cpu_usage_seconds_total"
                + "{host=\"pi\",container_label_com_docker_compose_project=\"shop\"}[120s]))",
                charts.getFirst().parts().getFirst().query());
        assertEquals("{{container_label_com_docker_compose_service}}", charts.getFirst().parts().getFirst().legend());
        assertEquals(2, charts.get(2).parts().size());
        // a container on the host network sees the bridges and veths too: they would count traffic twice
        assertTrue(charts.get(2).parts().getFirst().query().contains(
                "interface!~" + PromQL.quote(PrometheusMetrics.PSEUDO_NET)), charts.get(2).parts().getFirst().query());
        // CPU and memory per service add up to the project: stacked; received and sent do not
        assertEquals(List.of(true, true, false),
                charts.stream().map(PrometheusMetrics.ChartSpec::stacked).toList());
    }

    @Test
    void networkSumsCountOnlyInterfacesThatDoNotPassOnOthersTraffic() {
        // PromQL anchors the regular expression; so does matches()
        var pseudo = java.util.regex.Pattern.compile(PrometheusMetrics.PSEUDO_NET);
        for (String passOn : List.of("lo", "veth07e0eb4", "br-1fb35e92aea4", "br0", "bond0", "docker0",
                "docker_gwbridge", "virbr0", "lxcbr0", "lxdbr0", "dummy0")) {
            assertTrue(pseudo.matcher(passOn).matches(), passOn);
        }
        for (String nic : List.of("eth0", "eth2", "enp3s0", "wlan0", "wpan0")) {
            assertFalse(pseudo.matcher(nic).matches(), nic);
        }
    }

    @Test
    void hostQueriesCarryTheInstanceLabels() {
        var p = new PrometheusDef(URI.create("http://prometheus:9090"), Map.of("host", "pi"));
        PrometheusMetrics.hostCharts(p, Duration.ofMinutes(2)).forEach(c -> c.parts()
                .forEach(part -> assertTrue(part.query().contains("{host=\"pi\""), part.query())));
    }

    @Test
    void declaredMetricsGetTheRateWindowOrTheirError() {
        var ok = PrometheusMetrics.customChart(new CustomMetric("rps", "app", "Requests", null,
                "sum(rate(http_requests_total[$__rate_interval]))", null, true, null), Duration.ofMinutes(10));
        assertEquals("custom-rps", ok.id());
        assertTrue(ok.stacked());
        assertEquals("sum(rate(http_requests_total[600s]))", ok.parts().getFirst().query());
        var bad = PrometheusMetrics.customChart(new CustomMetric("x", "app", "x", null, null, null, false, "broken"),
                Duration.ofMinutes(10));
        assertEquals("broken", bad.error());
        assertTrue(bad.parts().isEmpty());
    }

    @Test
    void legendsNameTheSeries() {
        assertEquals("HTTP 500", PrometheusMetrics.legend("HTTP {{ code }}", Map.of("code", "500"), "t"));
        assertEquals("(none)", PrometheusMetrics.legend("{{missing}}", Map.of(), "t"));
        assertEquals("code=500, job=web",
                PrometheusMetrics.legend(null, new java.util.TreeMap<>(Map.of("code", "500", "job", "web",
                        "__name__", "x")), "t"));
        assertEquals("Title", PrometheusMetrics.legend(null, Map.of(), "Title"));
        assertEquals("$1 \\", PrometheusMetrics.legend("{{v}}", Map.of("v", "$1 \\"), "t"),
                "label values are not replacement patterns");
    }

    @Test
    void rangeAnswersAreAlignedToTheSteps() {
        Instant start = Instant.parse("2026-12-03T10:00:00Z");
        long s = start.getEpochSecond();
        String answer = """
                {"status":"success","data":{"resultType":"matrix","result":[
                  {"metric":{"code":"200"},"values":[[%d,"1"],[%d,"2"],[%d.4,"NaN"],[%d,"+Inf"],[%d,"9"]]}
                ]}}""".formatted(s, s + 60, s + 180, s + 240, s + 6000);
        Matrix m = PrometheusClient.matrix(JSON.readTree(answer), start, Duration.ofMinutes(1), 5);
        assertNull(m.error());
        assertEquals(Map.of("code", "200"), m.series().getFirst().labels());
        assertArrayEquals(new Double[] { 1.0, 2.0, null, null, null }, m.series().getFirst().values(),
                "missing, NaN and Inf are null; a point outside the range is dropped");
        assertEquals(5, PrometheusClient.steps(start, start.plus(Duration.ofMinutes(4)), Duration.ofMinutes(1)));
    }

    @Test
    void onlyTheLargestSeriesAreKept() {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < 25; i++) {
            result.append(i == 0 ? "" : ",").append("{\"metric\":{\"i\":\"").append(i).append("\"},\"value\":[1,\"")
                    .append(i).append("\"]}");
        }
        Matrix m = PrometheusClient.vector(JSON.readTree(
                "{\"status\":\"success\",\"data\":{\"resultType\":\"vector\",\"result\":[" + result + "]}}"));
        assertEquals(25, m.total());
        assertEquals(PrometheusClient.MAX_SERIES, m.series().size());
        assertEquals("24", m.series().getFirst().labels().get("i"));
        assertFalse(m.series().stream().anyMatch(x -> x.labels().get("i").equals("0")));
    }

    @Test
    void aScalarIsOneSeriesWithoutLabels() {
        Matrix m = PrometheusClient.vector(JSON.readTree(
                "{\"status\":\"success\",\"data\":{\"resultType\":\"scalar\",\"result\":[1,\"42\"]}}"));
        assertEquals(1, m.series().size());
        assertEquals(42.0, m.series().getFirst().values()[0]);
    }

    @Test
    void theInstanceChartsLeaveOutHiddenProjects() {
        var p = new PrometheusDef(URI.create("http://prometheus:9090"), Map.of("host", "pi"));
        var charts = PrometheusMetrics.instanceCharts(p, null, java.util.Set.of("secret", "a.b"),
                Duration.ofMinutes(2));
        assertEquals("sum by (container_label_com_docker_compose_project) (container_memory_working_set_bytes"
                + "{host=\"pi\",container_label_com_docker_compose_project!=\"\","
                + "container_label_com_docker_compose_project!~\"a\\\\.b|secret\"})",
                charts.get(1).parts().getFirst().query());
        // a tenant's own projects need no exclusion
        var some = PrometheusMetrics.instanceCharts(p, java.util.Set.of("web"), java.util.Set.of("secret"),
                Duration.ofMinutes(2));
        assertTrue(!some.get(1).parts().getFirst().query().contains("secret"));
    }

    @Test
    void onlyChartsWhoseSeriesAddUpAreStackable() {
        var p = new PrometheusDef(URI.create("http://prometheus:9090"), Map.of("host", "pi"));
        PrometheusMetrics.containerCharts(p, "shop", Duration.ofMinutes(2))
                .forEach(c -> assertTrue(c.stackable(), c.id()));
        PrometheusMetrics.instanceCharts(p, null, null, Duration.ofMinutes(2))
                .forEach(c -> assertTrue(c.stackable(), c.id()));
        // host: CPU in %, memory used vs total and the load averages do not add up; the network does
        Map<String, Boolean> host = new java.util.LinkedHashMap<>();
        PrometheusMetrics.hostCharts(p, Duration.ofMinutes(2)).forEach(c -> host.put(c.id(), c.stackable()));
        assertEquals(Map.of("cpu", false, "memory", false, "load", false, "network", true), host);
        var declared = PrometheusMetrics.customChart(new CustomMetric("rps", "app", "Requests", null, "up", null,
                true, null), Duration.ofMinutes(10));
        assertTrue(declared.stackable());
        assertTrue(declared.stacked());
        // the network may be stacked but starts as lines; CPU and memory start stacked
        assertEquals(List.of(true, true, false), PrometheusMetrics.containerCharts(p, "shop", Duration.ofMinutes(2))
                .stream().map(PrometheusMetrics.ChartSpec::stacked).toList());
    }
}
