package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * The alerts Prometheus raises for the instance's host. Firing alerts are critical when their severity label says
 * critical, page, error or high, otherwise a warning; pending ones are info. Placed on their project (label project)
 * and service; alerts of no project doco-cd runs are about the host.
 */
@Singleton
@Priority(70)
public class AlertSignals implements SignalProvider {

    private static final Set<String> CRITICAL = Set.of("critical", "page", "error", "high");

    @Override
    public String id() {
        return "alerts";
    }

    @Override
    public boolean appliesTo(InstanceDef instance) {
        return instance.prometheus().isPresent();
    }

    @Override
    public Found signals(SignalSource s) {
        AlertsMonitor.State state = s.alerts();
        if (state == null || state.checkedAt() == null) {
            return Found.of(List.of());
        }
        List<Signal> result = new ArrayList<>();
        for (Alert a : state.alerts()) {
            Severity severity = !a.firing() ? Severity.INFO
                    : a.severity() != null && CRITICAL.contains(a.severity().toLowerCase()) ? Severity.CRITICAL
                            : Severity.WARNING;
            String detail = a.summary() != null && !a.summary().isBlank() ? a.summary() : a.description();
            Signal.Builder b = Signal.about(id(), severity, a.firing() ? a.name() : a.name() + " (pending)")
                    .detail(detail).since(time(a.activeAt())).subject("alert:" + a.name() + labels(a));
            ProjectRow p = a.project() == null ? null
                    : s.projects().stream().filter(x -> x.name().equals(a.project())).findFirst().orElse(null);
            StackService stack = a.project() == null || p != null ? null
                    : s.stacks().stream().filter(x -> x.stack().equals(a.project())).findFirst().orElse(null);
            if (p != null) {
                b.project(p.context(), p.name()).service(a.service());
            } else if (stack != null) {
                b.stack(s.instance().contexts().getFirst(), stack.stack()).service(a.service());
            }
            result.add(b.build());
        }
        return state.error() == null ? Found.of(result) : new Found(result, state.error());
    }

    /** The alert's labels, so that alerts of the same name (e.g. one per device) stay apart. */
    private static String labels(Alert a) {
        Map<String, String> sorted = new TreeMap<>(a.labels() == null ? Map.of() : a.labels());
        return sorted.isEmpty() ? ""
                : sorted.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                        .collect(Collectors.joining(",", "{", "}"));
    }

    static Instant time(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
