package io.github.stefanrichterhuber.dococd.dashboard.logs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.LogsDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogFilter;
import io.smallrye.mutiny.infrastructure.Infrastructure;

class LogsClientTest {

    @Test
    void theQueryIsBuiltFromTypedFiltersOnly() {
        assertEquals("host:=\"pi\" project:=\"shop\"",
                LogsClient.logsql(new LogFilter("pi", "shop", null, List.of(), null)));
        assertEquals("host:=\"pi\" project:=\"shop\" service:=\"app\" level:in(\"error\", \"warn\") i(\"time out\")",
                LogsClient.logsql(new LogFilter("pi", "shop", "app", List.of("error", "warn"), " time out ")));
    }

    @Test
    void userTextCannotLeaveItsStringLiteral() {
        // a quote, a backslash and a line break must not end the literal or start a new filter or pipe
        assertEquals("host:=\"pi\" project:=\"shop\" i(\"a\\\" OR project:* | delete \\\\ x y\")",
                LogsClient.logsql(new LogFilter("pi", "shop", "", List.of(), "a\" OR project:* | delete \\ x\ny")));
    }

    @Test
    void aWindowIsNewestFirstWithOneLineMore() {
        assertEquals("_time:[2026-12-02T10:00:00Z, 2026-12-02T11:00:00Z] host:=\"pi\" project:=\"shop\""
                + " | sort by (_time desc) | limit 101",
                LogsClient.windowQuery(new LogFilter("pi", "shop", null, null, null),
                        Instant.parse("2026-12-02T10:00:00.123Z"), Instant.parse("2026-12-02T11:00:00.999Z"), 100));
    }

    @Test
    void bucketsAreAlignedToTheStep() {
        List<Instant> b = LogsClient.buckets(Instant.parse("2026-12-02T10:01:30Z"), Instant.parse("2026-12-02T10:07:00Z"),
                Duration.ofMinutes(2));
        assertEquals(List.of(Instant.parse("2026-12-02T10:00:00Z"), Instant.parse("2026-12-02T10:02:00Z"),
                Instant.parse("2026-12-02T10:04:00Z"), Instant.parse("2026-12-02T10:06:00Z")), b);
    }

    @Test
    void theHitsRequestGroupsByLevelWithTheEscapedFilter() {
        URI uri = LogsClient.hitsUri(new LogsDef(URI.create("http://vl:9428"), "pi"),
                new LogFilter("pi", "shop", null, List.of(), "a\" b"), Instant.parse("2026-12-02T10:00:00Z"),
                Instant.parse("2026-12-02T11:00:00Z"), Duration.ofMinutes(2));
        assertEquals("/select/logsql/hits", uri.getPath());
        String q = java.net.URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8);
        assertTrue(q.contains("query=host:=\"pi\" project:=\"shop\" i(\"a\\\" b\")"), q);
        assertTrue(q.contains("start=2026-12-02T10:00:00Z") && q.contains("end=2026-12-02T11:00:00Z"), q);
        assertTrue(q.contains("step=120s") && q.contains("field=level"), q);
    }

    @Test
    void missingBucketsAreZeroAndUnknownLevelsCountAsUnknown() {
        LogsClient client = new LogsClient(JsonMapper.builder().build());
        List<Instant> buckets = LogsClient.buckets(Instant.parse("2026-12-02T10:00:00Z"),
                Instant.parse("2026-12-02T10:06:00Z"), Duration.ofMinutes(2));
        var answer = JsonMapper.builder().build().readTree("""
                {"hits": [
                  {"fields": {"level": "error"}, "timestamps": ["2026-12-02T10:02:00Z"], "values": [3], "total": 3},
                  {"fields": {"level": "info"}, "timestamps": ["2026-12-02T09:58:00Z", "2026-12-02T10:00:00Z",
                    "2026-12-02T10:04:00Z"], "values": [100, 5, 7], "total": 112},
                  {"fields": {"level": ""}, "timestamps": ["2026-12-02T10:04:00Z"], "values": [1], "total": 1},
                  {"fields": {"level": "TRACE"}, "timestamps": ["2026-12-02T10:04:00Z"], "values": [2], "total": 2}
                ]}""");
        var counts = LogsClient.counts(answer, buckets, Duration.ofMinutes(2));
        assertEquals(List.of("error", "info", "unknown"), List.copyOf(counts.keySet()));
        assertEquals(List.of(0L, 3L, 0L), boxed(counts.get("error")));
        assertEquals(List.of(5L, 0L, 7L), boxed(counts.get("info"))); // 09:58 lies before the window
        assertEquals(List.of(0L, 0L, 3L), boxed(counts.get("unknown")));
        assertNull(client.parse("not json"));
    }

    static List<Long> boxed(long[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    @Test
    void linesAreParsedWithoutColourCodes() {
        LogsClient client = new LogsClient(JsonMapper.builder().build());
        var line = client.parse("{\"_time\":\"2026-12-02T10:00:00Z\",\"_msg\":\"\\u001b[32minfo\\u001b[39m: ready\","
                + "\"service\":\"app\",\"container\":\"shop-app-1\",\"stream\":\"stdout\",\"level\":\"info\"}");
        assertEquals(new LogsClient.LogLine("2026-12-02T10:00:00Z", "app", "shop-app-1", "stdout", "info", "info: ready"),
                line);
        assertNull(client.parse("not json"));
        assertNull(client.parse(""));
    }

    @Test
    void closingTheLiveStreamIsNoError() throws Exception {
        // VictoriaLogs' tail: one line, then the connection stays open
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CountDownLatch closed = new CountDownLatch(1);
        server.createContext("/select/logsql/tail", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                for (int i = 0; i < 100; i++) {
                    out.write(("{\"_time\":\"2026-12-02T10:00:00Z\",\"_msg\":\"line " + i + "\"}\n")
                            .getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    Thread.sleep(100);
                }
            } catch (Exception e) {
                closed.countDown(); // the client went away
            }
        });
        server.start();
        List<Throwable> dropped = new CopyOnWriteArrayList<>();
        Infrastructure.setDroppedExceptionHandler(dropped::add);
        try {
            URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            InstanceDef def = new InstanceDef("tail-test", "Tail", url, "k", Optional.empty(),
                    Optional.of(new LogsDef(url, "pi")), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(2),
                    Duration.ofSeconds(2), false, Optional.empty(), Optional.empty(), Optional.empty());
            LogsClient client = new LogsClient(JsonMapper.builder().build());
            List<Throwable> failures = new CopyOnWriteArrayList<>();

            var first = client.tail(def, new LogFilter("pi", "shop", null, List.of(), null))
                    .onFailure().invoke(failures::add)
                    .toUni().await().atMost(Duration.ofSeconds(5)); // takes one line, then cancels

            assertEquals("line 0", first.message());
            assertTrue(closed.await(5, TimeUnit.SECONDS), "the upstream request was not ended");
            Thread.sleep(300); // the request future completes after the cancellation
            assertEquals(List.of(), failures);
            assertEquals(List.of(), dropped);
        } finally {
            Infrastructure.resetDroppedExceptionHandler();
            server.stop(0);
        }
    }

    @Test
    void levelStatsCountErrorsAndWarningsPerProjectAndService() {
        assertEquals("host:=\"alpha \\\"x\\\"\" level:in(\"error\", \"warn\") | stats by (project, service, level) count() hits",
                LogsClient.levelStatsQuery("alpha \"x\""));
        URI uri = LogsClient.levelStatsUri(new LogsDef(URI.create("http://logs:9428"), "alpha-host"),
                Instant.parse("2026-12-09T11:45:00.123Z"), Instant.parse("2026-12-09T12:00:00.456Z"));
        assertTrue(uri.toString().startsWith("http://logs:9428/select/logsql/stats_query?query=host%3A%3D%22alpha-host%22"),
                uri.toString());
        assertTrue(uri.toString().endsWith("&start=2026-12-09T11%3A45%3A00Z&end=2026-12-09T12%3A00%3A00Z"),
                uri.toString());
    }

    @Test
    void levelStatsFromAStatsQueryAnswer() {
        var answer = JsonMapper.builder().build().readTree("""
                {"status":"success","data":{"resultType":"vector","result":[
                  {"metric":{"__name__":"hits","project":"shop","service":"app","level":"error"},"value":[1765000000,"12"]},
                  {"metric":{"__name__":"hits","project":"shop","level":"warn"},"value":[1765000000,"3"]},
                  {"metric":{"__name__":"hits","project":"","service":"x","level":"error"},"value":[1765000000,"1"]},
                  {"metric":{"__name__":"hits","project":"shop","service":"app","level":"info"},"value":[1765000000,"9"]},
                  {"metric":{"__name__":"hits","project":"shop","service":"db","level":"error"},"value":[1765000000,"0"]}]}}
                """);
        assertEquals(List.of(new LogsClient.LevelStat("shop", "app", "error", 12),
                new LogsClient.LevelStat("shop", null, "warn", 3)), LogsClient.levelStats(answer));
    }
}
