package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * doco-cd's scheduled jobs: an invalid schedule, or a last run that failed. Placed on the job's project (its stack, or
 * the project with a container of the job's name); a job of no known project is about the instance.
 */
@Singleton
@Priority(80)
public class JobSignals implements SignalProvider {

    @Override
    public String id() {
        return "jobs";
    }

    @Override
    public Found signals(SignalSource s) {
        List<Signal> result = new ArrayList<>();
        for (ScheduledJob j : s.jobs()) {
            if (!j.failing()) {
                continue;
            }
            boolean invalid = Boolean.FALSE.equals(j.valid())
                    || j.scheduleError() != null && !j.scheduleError().isBlank();
            Signal.Builder b = invalid
                    ? Signal.about(id(), Severity.WARNING, "Job schedule invalid")
                            .detail(j.scheduleError() != null ? j.scheduleError() : "doco-cd reports the job as invalid")
                    : Signal.about(id(), Severity.WARNING, "Job failed").detail(message(j)).since(lastRun(j));
            String service = j.name();
            if (j.stack() != null && !j.stack().isBlank()) {
                boolean compose = s.projects().stream().anyMatch(p -> p.name().equals(j.stack()));
                String context = j.context() != null ? j.context() : s.instance().contexts().getFirst();
                if (compose) {
                    b.project(context, j.stack());
                    service = serviceOf(s, j, service);
                } else {
                    b.stack(context, j.stack());
                }
            } else {
                ProjectRow p = projectOf(s, j);
                if (p != null) {
                    b.project(p.context(), p.name());
                    service = serviceOf(s, j, service);
                }
            }
            result.add(b.service(service).subject("job:" + j.name()).build());
        }
        return Found.of(result);
    }

    private static String message(ScheduledJob j) {
        String m = j.lastRun() == null ? null : j.lastRun().message();
        return m == null || m.isBlank() ? j.name() + ": last run failed" : j.name() + ": " + m;
    }

    private static Instant lastRun(ScheduledJob j) {
        if (j.lastRun() != null && j.lastRun().finishedAt() != null) {
            return j.lastRun().finishedAt().toInstant();
        }
        return j.lastRunAt() == null ? null : j.lastRunAt().toInstant();
    }

    private static ProjectRow projectOf(SignalSource s, ScheduledJob j) {
        return s.projects().stream()
                .filter(p -> j.context() == null || j.context().equals(p.context()))
                .filter(p -> p.containers().stream().anyMatch(c -> named(c, j.name())))
                .findFirst().orElse(null);
    }

    private static String serviceOf(SignalSource s, ScheduledJob j, String fallback) {
        return s.projects().stream().flatMap(p -> p.containers().stream()).filter(c -> named(c, j.name()))
                .map(ContainerRow::service).filter(x -> x != null).findFirst().orElse(fallback);
    }

    private static boolean named(ContainerRow c, String name) {
        String n = c.name() != null && c.name().startsWith("/") ? c.name().substring(1) : c.name();
        return name != null && name.equals(n);
    }
}
