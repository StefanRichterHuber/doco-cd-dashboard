package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LevelStat;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LevelStats;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * Error and warning lines in the logs (VictoriaLogs), counted per service over the last window with one query per
 * instance. Errors from a threshold on are a warning (critical from a second one), warnings from theirs info. A service
 * can set its own thresholds with labels ({@value #LABEL_PREFIX}errors, errors-critical, warnings). Only projects of
 * the instance's first Docker context: the log store covers that host.
 */
@Singleton
@Priority(50)
public class LogSignals implements SignalProvider {

    public static final String LABEL_PREFIX = "doco-cd-dashboard.signals.logs.";

    /** Thresholds: lines in the window. */
    public record Thresholds(Duration window, long errors, long errorsCritical, long warnings) {
    }

    private final LogsClient logs;
    private final Thresholds defaults;

    @Inject
    public LogSignals(LogsClient logs, DashboardConfig config) {
        this(logs, new Thresholds(config.signals().logs().window(), config.signals().logs().errors(),
                config.signals().logs().errorsCritical(), config.signals().logs().warnings()));
    }

    public LogSignals(LogsClient logs, Thresholds defaults) {
        this.logs = logs;
        this.defaults = defaults;
    }

    @Override
    public String id() {
        return "logs";
    }

    @Override
    public boolean periodic() {
        return true;
    }

    @Override
    public boolean appliesTo(InstanceDef instance) {
        return instance.logs().isPresent();
    }

    @Override
    public Found signals(SignalSource s) {
        LevelStats stats = logs.levelStats(s.instance(), s.now().minus(defaults.window()), s.now());
        if (stats.error() != null) {
            return Found.failed(stats.error());
        }
        return Found.of(signals(s, stats.stats()));
    }

    List<Signal> signals(SignalSource s, List<LevelStat> stats) {
        String context = s.instance().contexts().getFirst();
        Map<String, ProjectRow> projects = new HashMap<>();
        s.projects().stream().filter(p -> context.equals(p.context())).forEach(p -> projects.put(p.name(), p));
        // project|service -> [errors, warnings]
        Map<String, long[]> counts = new TreeMap<>();
        for (LevelStat x : stats) {
            if (!projects.containsKey(x.project())) {
                continue;
            }
            long[] c = counts.computeIfAbsent(x.project() + "|" + (x.service() == null ? "" : x.service()),
                    k -> new long[2]);
            c["error".equals(x.level()) ? 0 : 1] += x.count();
        }
        List<Signal> result = new ArrayList<>();
        counts.forEach((key, c) -> {
            int bar = key.indexOf('|');
            ProjectRow p = projects.get(key.substring(0, bar));
            String service = key.substring(bar + 1);
            Thresholds t = thresholds(s, p, service);
            Severity severity = c[0] >= t.errorsCritical() ? Severity.CRITICAL
                    : c[0] >= t.errors() ? Severity.WARNING : c[1] >= t.warnings() ? Severity.INFO : null;
            if (severity == null) {
                return;
            }
            String title = severity == Severity.INFO ? "Warnings in the logs" : "Errors in the logs";
            result.add(Signal.about(id(), severity, title).project(p.context(), p.name())
                    .service(service.isEmpty() ? null : service)
                    .detail(lines(c[0], "error") + ", " + lines(c[1], "warning") + " in the last "
                            + duration(t.window()))
                    .subject("logs").build());
        });
        return result;
    }

    /** The service's own thresholds (labels on its containers), or the configured ones. */
    private Thresholds thresholds(SignalSource s, ProjectRow p, String service) {
        Map<String, String> labels = p.containers().stream()
                .filter(c -> service.equals(c.service() != null ? c.service() : c.name()))
                .map(ContainerRow::labels).filter(l -> l != null).findFirst().map(s::visible).orElse(Map.of());
        return new Thresholds(defaults.window(), number(labels, "errors", defaults.errors()),
                number(labels, "errors-critical", defaults.errorsCritical()),
                number(labels, "warnings", defaults.warnings()));
    }

    private static long number(Map<String, String> labels, String name, long fallback) {
        String value = labels.get(LABEL_PREFIX + name);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            long n = Long.parseLong(value.strip());
            return n > 0 ? n : Long.MAX_VALUE; // 0 or less: never
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String lines(long n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    static String duration(Duration d) {
        long minutes = d.toMinutes();
        if (minutes < 120) {
            return minutes == 1 ? "minute" : minutes + " minutes";
        }
        long hours = d.toHours();
        return hours < 48 ? hours + " hours" : d.toDays() + " days";
    }
}
