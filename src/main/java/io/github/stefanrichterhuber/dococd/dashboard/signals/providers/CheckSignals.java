package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomChecks;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomChecks.CustomCheck;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.ServiceLabels;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Matrix;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.TimeSeries;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * The checks projects declare with doco-cd-dashboard.check.* labels ({@link CustomChecks}): PromQL that returns series
 * only when something is wrong. Each series is a signal on the service that declares the check. All queries of an
 * instance run at once; when none of them could run, the provider reports why.
 */
@Singleton
@Priority(40)
public class CheckSignals implements SignalProvider {

    /** What $__rate_interval becomes in a check: checks look at the present, not a chart's range. */
    static final String RATE_INTERVAL = "5m";

    private final PrometheusClient prometheus;

    @Inject
    public CheckSignals(PrometheusClient prometheus) {
        this.prometheus = prometheus;
    }

    @Override
    public String id() {
        return "checks";
    }

    @Override
    public boolean periodic() {
        return true;
    }

    @Override
    public boolean appliesTo(InstanceDef instance) {
        return instance.prometheus().isPresent();
    }

    private record Target(String context, String project, boolean stack, CustomCheck check) {

        Signal.Builder on(Signal.Builder b) {
            return (stack ? b.stack(context, project) : b.project(context, project)).service(check.service());
        }
    }

    private record Pending(Target target, CompletableFuture<Matrix> answer) {
    }

    @Override
    public Found signals(SignalSource s) {
        List<Target> targets = targets(s);
        List<Signal> misdeclared = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();
        for (Target t : targets) {
            if (t.check().error() != null) {
                misdeclared.add(t.on(Signal.about(id(), Severity.INFO, "Check misdeclared: " + t.check().id()))
                        .detail(t.check().error()).subject("check:" + t.check().id()).build());
            } else {
                String query = t.check().query().replace(CustomMetrics.RATE_INTERVAL, RATE_INTERVAL);
                pending.add(new Pending(t, prometheus.query(s.instance(), query, s.now())));
            }
        }
        List<Signal> result = new ArrayList<>(misdeclared);
        String firstError = null;
        int failed = 0;
        for (Pending p : pending) {
            Matrix m;
            try {
                m = p.answer().join();
            } catch (RuntimeException e) {
                m = new Matrix(List.of(), 0, DocoCdClients.rootMessage(e));
            }
            CustomCheck c = p.target().check();
            if (m.error() != null) {
                failed++;
                firstError = firstError == null ? m.error() : firstError;
                result.add(p.target().on(Signal.about(id(), Severity.INFO, "Check could not run: " + c.title()))
                        .detail(m.error()).subject("check:" + c.id()).build());
                continue;
            }
            Severity severity = Severity.valueOf(c.severity().toUpperCase());
            m.series().stream().limit(CustomChecks.MAX_SERIES).forEach(series -> result.add(p.target()
                    .on(Signal.about(id(), severity, c.title()))
                    .detail(CustomChecks.render(c.detail(), series.labels(), value(series)))
                    .subject("check:" + c.id() + labels(series)).build()));
        }
        if (!pending.isEmpty() && failed == pending.size()) {
            // Prometheus itself is the problem: one error rather than one per check
            return new Found(misdeclared, firstError);
        }
        return Found.of(result);
    }

    /** Every check of every project and stack of the instance. */
    private static List<Target> targets(SignalSource s) {
        List<Target> targets = new ArrayList<>();
        for (ProjectRow p : s.projects()) {
            List<ServiceLabels> services = p.containers().stream()
                    .map(c -> new ServiceLabels(c.service() == null ? c.name() : c.service(), c.labels())).toList();
            CustomChecks.parse(services, s.masked())
                    .forEach(c -> targets.add(new Target(p.context(), p.name(), false, c)));
        }
        Map<String, List<StackService>> stacks = s.stacks().stream()
                .collect(Collectors.groupingBy(StackService::stack, TreeMap::new, Collectors.toList()));
        String context = s.instance().contexts().getFirst();
        stacks.forEach((stack, services) -> CustomChecks
                .parse(services.stream().map(x -> new ServiceLabels(x.name(), x.labels())).toList(), s.masked())
                .forEach(c -> targets.add(new Target(context, stack, true, c))));
        return targets;
    }

    private static Double value(TimeSeries series) {
        return series.values() == null || series.values().length == 0 ? null : series.values()[0];
    }

    private static String labels(TimeSeries series) {
        Map<String, String> sorted = new TreeMap<>(series.labels() == null ? Map.of() : series.labels());
        return sorted.isEmpty() ? ""
                : sorted.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                        .collect(Collectors.joining(",", "{", "}"));
    }
}
