package io.github.stefanrichterhuber.dococd.dashboard.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.StubMapping;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.RestAssured;

/** A browser that goes away before its answer is written is not an error. */
@QuarkusTest
@ConnectWireMock
class ClientDisconnectsTest {

    static final String QUARKUS_ERRORS = "io.quarkus.vertx.http.runtime.QuarkusErrorHandler";

    WireMock wiremock;

    @Inject
    InstanceMonitor monitor;

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void aClosedConnectionIsNotLoggedAsError() throws Exception {
        monitor.refreshAll();
        // An answer of a few MB: the browser reads nothing and goes away while the dashboard is still writing it
        StringBuilder lines = new StringBuilder();
        String message = "x".repeat(8000);
        for (int i = 0; i < 400; i++) {
            lines.append("{\"_time\": \"").append(Instant.now().minusSeconds(60 + i)).append("\", \"_msg\": \"")
                    .append(message).append("\", \"host\": \"alpha-host\", \"project\": \"shop-web\", ")
                    .append("\"service\": \"app\", \"container\": \"shop-web-app-1\", \"stream\": \"stdout\"}\n");
        }
        StubMapping large = wiremock.register(get(urlPathEqualTo("/alpha-logs/select/logsql/query")).atPriority(1)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/stream+json")
                        .withBody(lines.toString())));
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger errors = Logger.getLogger(QUARKUS_ERRORS);
        Logger disconnects = Logger.getLogger(ClientDisconnects.class.getName());
        Level level = disconnects.getLevel();
        errors.addHandler(handler);
        disconnects.addHandler(handler);
        disconnects.setLevel(Level.FINE);
        try {
            try (Socket socket = new Socket("localhost", RestAssured.port)) {
                socket.setSoLinger(true, 0); // close with a reset, like a browser cancelling a request
                OutputStream out = socket.getOutputStream();
                out.write(("GET /api/t/acme/i/alpha/projects/shop-web/logs HTTP/1.1\r\nHost: localhost\r\n"
                        + "Accept: application/json\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                Thread.sleep(1000);
            }
            long until = System.currentTimeMillis() + 10_000;
            while (records.stream().noneMatch(r -> r.getLoggerName().equals(ClientDisconnects.class.getName()))
                    && System.currentTimeMillis() < until) {
                Thread.sleep(50);
            }
            assertTrue(records.stream().anyMatch(r -> r.getLoggerName().equals(ClientDisconnects.class.getName())
                    && r.getMessage().contains("/logs")), records.toString());
            assertTrue(records.stream().noneMatch(r -> r.getLoggerName().equals(QUARKUS_ERRORS)),
                    () -> records.stream().map(r -> r.getLevel() + " " + r.getMessage()).toList().toString());
        } finally {
            errors.removeHandler(handler);
            disconnects.removeHandler(handler);
            disconnects.setLevel(level);
            wiremock.removeStubMapping(large);
        }
    }
}
