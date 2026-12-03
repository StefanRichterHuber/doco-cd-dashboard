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
}
