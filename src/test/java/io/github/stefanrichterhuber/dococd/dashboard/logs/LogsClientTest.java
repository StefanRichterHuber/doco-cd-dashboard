package io.github.stefanrichterhuber.dococd.dashboard.logs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogFilter;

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
}
