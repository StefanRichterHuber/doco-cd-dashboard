package io.github.stefanrichterhuber.dococd.dashboard.logs;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.LogsDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.subscription.BackPressureStrategy;

/**
 * Reads container logs from VictoriaLogs (LogsQL over HTTP): a time window with /select/logsql/query, live lines with
 * /select/logsql/tail. Queries are built here from typed filters, never taken from the browser, so a user only sees
 * the project the caller has checked access to.
 */
@Singleton
public class LogsClient {

    /** Values of the level field, as the log agent sets it. */
    public static final Set<String> LEVELS = Set.of("error", "warn", "info", "debug", "unknown");

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

    /** One project of one host, optionally narrowed to a service, levels and a case-insensitive text. */
    public record LogFilter(String host, String project, String service, List<String> levels, String text) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogLine(String time, String service, String container, String stream, String level,
            String message) {
    }

    /** Lines in time order (oldest first); truncated when there were more than the limit (the newest are kept). */
    public record Result(List<LogLine> lines, boolean truncated, String error) {

        static Result failed(String error) {
            return new Result(List.of(), false, error);
        }
    }

    private final ObjectMapper json;
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();

    @Inject
    public LogsClient(ObjectMapper json) {
        this.json = json;
    }

    /** The LogsQL filter for the given filter, without time range and pipes. */
    public static String logsql(LogFilter f) {
        StringBuilder q = new StringBuilder();
        q.append("host:=").append(quote(f.host())).append(" project:=").append(quote(f.project()));
        if (f.service() != null && !f.service().isBlank()) {
            q.append(" service:=").append(quote(f.service()));
        }
        if (f.levels() != null && !f.levels().isEmpty()) {
            q.append(" level:in(").append(f.levels().stream().map(LogsClient::quote).collect(Collectors.joining(", ")))
                    .append(')');
        }
        if (f.text() != null && !f.text().isBlank()) {
            q.append(" i(").append(quote(f.text().strip())).append(')');
        }
        return q.toString();
    }

    /** The LogsQL of a time window, newest first, at most limit + 1 lines (to tell whether there were more). */
    public static String windowQuery(LogFilter f, Instant start, Instant end, int limit) {
        return "_time:[" + start.truncatedTo(ChronoUnit.SECONDS) + ", " + end.truncatedTo(ChronoUnit.SECONDS) + "] "
                + logsql(f) + " | sort by (_time desc) | limit " + (limit + 1);
    }

    /** A LogsQL string literal; control characters become spaces. */
    static String quote(String value) {
        String clean = CONTROL.matcher(value).replaceAll(" ");
        return '"' + clean.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** The lines of a time window, oldest first; at most limit, the newest ones. */
    public Result query(InstanceDef def, LogFilter f, Instant start, Instant end, int limit) {
        LogsDef logs = def.logs().orElseThrow();
        URI uri = uri(logs, "/select/logsql/query", windowQuery(f, start, end, limit));
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(def.timeout()).GET().build();
            HttpResponse<String> response = client(def).send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Result.failed("VictoriaLogs answered " + response.statusCode() + ": " + abbreviate(response.body()));
            }
            List<LogLine> lines = new ArrayList<>();
            for (String raw : response.body().split("\n")) {
                LogLine line = parse(raw);
                if (line != null) {
                    lines.add(line);
                }
            }
            boolean truncated = lines.size() > limit;
            if (truncated) {
                lines = new ArrayList<>(lines.subList(0, limit));
            }
            Collections.reverse(lines);
            return new Result(lines, truncated, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failed("interrupted");
        } catch (Exception e) {
            return Result.failed("VictoriaLogs not reachable: " + DocoCdClients.rootMessage(e));
        }
    }

    /**
     * Number of lines per level and time bucket. buckets: the start of each bucket, oldest first; levels: one count
     * per bucket for each level that occurs (lines without a known level count as unknown).
     */
    public record LevelCounts(List<Instant> buckets, Map<String, long[]> levels, String error) {

        static LevelCounts failed(List<Instant> buckets, String error) {
            return new LevelCounts(buckets, Map.of(), error);
        }
    }

    /** The bucket starts from start (aligned to the step, as VictoriaLogs aligns them) up to end. */
    public static List<Instant> buckets(Instant start, Instant end, Duration step) {
        long s = step.toMillis();
        long first = Math.floorDiv(start.toEpochMilli(), s) * s;
        List<Instant> result = new ArrayList<>();
        for (long t = first; t < end.toEpochMilli(); t += s) {
            result.add(Instant.ofEpochMilli(t));
        }
        return result;
    }

    /** The /select/logsql/hits request: the filter (no time range, no pipes), grouped by level. */
    public static URI hitsUri(LogsDef logs, LogFilter f, Instant start, Instant end, Duration step) {
        return URI.create(logs.url() + "/select/logsql/hits?query=" + enc(logsql(f)) + "&start=" + enc(start.toString())
                + "&end=" + enc(end.toString()) + "&step=" + step.toSeconds() + "s&field=level&fields_limit=10");
    }

    /** Lines per level in buckets of step between start and end (oldest bucket first). */
    public LevelCounts hits(InstanceDef def, LogFilter f, Instant start, Instant end, Duration step) {
        List<Instant> buckets = buckets(start, end, step);
        LogsDef logs = def.logs().orElseThrow();
        try {
            HttpRequest request = HttpRequest.newBuilder(hitsUri(logs, f, buckets.getFirst(), end, step))
                    .timeout(def.timeout()).GET().build();
            HttpResponse<String> response = client(def).send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return LevelCounts.failed(buckets,
                        "VictoriaLogs answered " + response.statusCode() + ": " + abbreviate(response.body()));
            }
            return new LevelCounts(buckets, counts(json.readTree(response.body()), buckets, step), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LevelCounts.failed(buckets, "interrupted");
        } catch (Exception e) {
            return LevelCounts.failed(buckets, "VictoriaLogs not reachable: " + DocoCdClients.rootMessage(e));
        }
    }

    /**
     * Counts per level from a hits answer. VictoriaLogs leaves out buckets without lines; answers outside the buckets
     * are dropped.
     */
    static Map<String, long[]> counts(JsonNode answer, List<Instant> buckets, Duration step) {
        Map<String, long[]> result = new TreeMap<>();
        if (buckets.isEmpty()) {
            return result;
        }
        long first = buckets.getFirst().toEpochMilli();
        long s = step.toMillis();
        for (JsonNode group : answer.path("hits")) {
            String level = group.path("fields").path("level").asString("");
            if (!LEVELS.contains(level)) {
                level = "unknown";
            }
            long[] counts = result.computeIfAbsent(level, k -> new long[buckets.size()]);
            JsonNode times = group.path("timestamps");
            JsonNode values = group.path("values");
            for (int i = 0; i < times.size() && i < values.size(); i++) {
                Instant t;
                try {
                    t = OffsetDateTime.parse(times.get(i).asString()).toInstant();
                } catch (java.time.format.DateTimeParseException e) {
                    continue;
                }
                long index = Math.floorDiv(t.toEpochMilli() - first, s);
                if (index >= 0 && index < buckets.size()) {
                    counts[(int) index] += values.get(i).asLong();
                }
            }
        }
        return result;
    }

    /** Error or warning lines of one service of a project in a time window. */
    public record LevelStat(String project, String service, String level, long count) {
    }

    /** Lines per project, service and level (error and warn only), or why they are unknown. */
    public record LevelStats(List<LevelStat> stats, String error) {

        static LevelStats failed(String error) {
            return new LevelStats(List.of(), error);
        }
    }

    /** The LogsQL that counts a host's error and warning lines per project, service and level. */
    public static String levelStatsQuery(String host) {
        return "host:=" + quote(host) + " level:in(\"error\", \"warn\") | stats by (project, service, level) count() hits";
    }

    /** The /select/logsql/stats_query request for {@link #levelStatsQuery} over [start, end). */
    public static URI levelStatsUri(LogsDef logs, Instant start, Instant end) {
        return URI.create(logs.url() + "/select/logsql/stats_query?query=" + enc(levelStatsQuery(logs.host()))
                + "&start=" + enc(start.truncatedTo(ChronoUnit.SECONDS).toString()) + "&end="
                + enc(end.truncatedTo(ChronoUnit.SECONDS).toString()));
    }

    /** Error and warning lines per project, service and level of the instance's host between start and end. */
    public LevelStats levelStats(InstanceDef def, Instant start, Instant end) {
        LogsDef logs = def.logs().orElseThrow();
        try {
            HttpRequest request = HttpRequest.newBuilder(levelStatsUri(logs, start, end)).timeout(def.timeout()).GET()
                    .build();
            HttpResponse<String> response = client(def).send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return LevelStats.failed(
                        "VictoriaLogs answered " + response.statusCode() + ": " + abbreviate(response.body()));
            }
            return new LevelStats(levelStats(json.readTree(response.body())), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return LevelStats.failed("interrupted");
        } catch (Exception e) {
            return LevelStats.failed("VictoriaLogs not reachable: " + DocoCdClients.rootMessage(e));
        }
    }

    /** The counts of a stats_query answer (Prometheus instant vector: labels from by(...), value [time, "count"]). */
    static List<LevelStat> levelStats(JsonNode answer) {
        List<LevelStat> result = new ArrayList<>();
        for (JsonNode r : answer.path("data").path("result")) {
            JsonNode metric = r.path("metric");
            long count;
            try {
                count = (long) Double.parseDouble(r.path("value").path(1).asString("0"));
            } catch (NumberFormatException e) {
                continue;
            }
            String project = metric.path("project").asString("");
            String level = metric.path("level").asString("");
            if (count > 0 && !project.isEmpty() && ("error".equals(level) || "warn".equals(level))) {
                String service = metric.path("service").asString("");
                result.add(new LevelStat(project, service.isEmpty() ? null : service, level, count));
            }
        }
        return result;
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * New lines as VictoriaLogs receives them (it holds them back a few seconds for late deliveries). The upstream
     * request ends when the subscriber cancels, e.g. when the browser closes the event stream. Lines are dropped
     * when the subscriber cannot keep up.
     */
    public Multi<LogLine> tail(InstanceDef def, LogFilter f) {
        LogsDef logs = def.logs().orElseThrow();
        URI uri = uri(logs, "/select/logsql/tail", logsql(f));
        return Multi.createFrom().emitter(emitter -> {
            AtomicBoolean terminated = new AtomicBoolean();
            LineSubscriber lines = new LineSubscriber(line -> {
                LogLine parsed = parse(line);
                if (parsed != null && !terminated.get()) {
                    emitter.emit(parsed);
                }
            });
            HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
            var future = client(def).sendAsync(request, info -> info.statusCode() == 200
                    ? BodySubscribers.fromLineSubscriber(lines)
                    : BodySubscribers.discarding());
            // Registered before the outcome is handled: once the subscriber has gone (browser closed the stream,
            // live mode off, filter changed), the request ends with "subscription cancelled", which is no error.
            emitter.onTermination(() -> {
                terminated.set(true);
                lines.cancel();
                future.cancel(true);
            });
            future.whenComplete((response, error) -> {
                if (terminated.get() || emitter.isCancelled()) {
                    return;
                }
                if (error != null) {
                    emitter.fail(new IllegalStateException(
                            "VictoriaLogs not reachable: " + DocoCdClients.rootMessage(error)));
                } else if (response.statusCode() != 200) {
                    emitter.fail(new IllegalStateException("VictoriaLogs answered " + response.statusCode()));
                } else {
                    emitter.complete();
                }
            });
        }, BackPressureStrategy.DROP);
    }

    /** A line of VictoriaLogs' JSON lines output, or null when it is not one. */
    LogLine parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode n = json.readTree(raw);
            if (!n.isObject()) {
                return null;
            }
            String message = text(n, "_msg");
            return new LogLine(text(n, "_time"), text(n, "service"), text(n, "container"), text(n, "stream"),
                    text(n, "level"), message == null ? "" : ANSI.matcher(message).replaceAll(""));
        } catch (Exception e) {
            return null;
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static URI uri(LogsDef logs, String path, String query) {
        return URI.create(logs.url() + path + "?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
    }

    private HttpClient client(InstanceDef def) {
        return clients.computeIfAbsent(def.id(), id -> HttpClients.create(def.timeout(), def.tlsInsecure(),
                def.trustStore(), def.trustStorePassword()));
    }

    private static String abbreviate(String body) {
        String s = body == null ? "" : body.strip();
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    /** Forwards the lines of a response body; cancel() ends the request. */
    private static final class LineSubscriber implements Flow.Subscriber<String> {

        private final java.util.function.Consumer<String> sink;
        private volatile Flow.Subscription subscription;
        private volatile boolean cancelled;

        LineSubscriber(java.util.function.Consumer<String> sink) {
            this.sink = sink;
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            subscription = s;
            if (cancelled) {
                s.cancel();
            } else {
                s.request(Long.MAX_VALUE);
            }
        }

        @Override
        public void onNext(String line) {
            sink.accept(line);
        }

        @Override
        public void onError(Throwable t) {
            // reported through the response future
        }

        @Override
        public void onComplete() {
            // reported through the response future
        }

        void cancel() {
            cancelled = true;
            Flow.Subscription s = subscription;
            if (s != null) {
                s.cancel();
            }
        }
    }
}
