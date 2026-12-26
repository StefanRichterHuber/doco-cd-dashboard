package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * Containers and Swarm services as Docker reports them: a failing health check, a service that does not run or keeps
 * restarting, a stopped project, services stopped for good (info), Swarm services with fewer tasks than wanted or a rolled back update. Scheduled job
 * containers count only when doco-cd's job list is not available (otherwise see {@link JobSignals}).
 */
@Singleton
@Priority(90)
public class ContainerSignals implements SignalProvider {

    private static final Set<String> UPDATE_PROBLEMS = Set.of("paused", "rollback_started", "rollback_paused",
            "rollback_completed");

    private static final String CLEAN_UP = "; remove its containers when they are no longer needed";

    @Override
    public String id() {
        return "container";
    }

    @Override
    public Found signals(SignalSource s) {
        List<Signal> result = new ArrayList<>();
        boolean jobsKnown = s.snapshot().jobs().data() != null;
        for (ProjectRow p : s.projects()) {
            if (p.state() == ProjectRow.State.STOPPED) {
                result.add(Signal.about(id(), Severity.WARNING, "Stopped").project(p.context(), p.name())
                        .detail("No service of the project runs").subject("stopped").build());
                continue;
            }
            if (p.allRetired()) {
                String reason = p.containers().stream().map(ContainerRow::retired).filter(Objects::nonNull)
                        .findFirst().orElseThrow();
                result.add(Signal.about(id(), Severity.INFO, "Retired").project(p.context(), p.name())
                        .detail("Stopped and " + reason + CLEAN_UP).subject("retired").build());
            }
            for (ContainerRow c : p.containers()) {
                if (c.retired() != null) {
                    if (!p.allRetired()) {
                        result.add(Signal.about(id(), Severity.INFO, "Retired")
                                .detail(name(c) + " is stopped and " + c.retired() + CLEAN_UP)
                                .project(p.context(), p.name()).service(c.service() != null ? c.service() : c.name())
                                .subject(c.name()).build());
                    }
                    continue;
                }
                Signal signal = container(p, c, jobsKnown);
                if (signal != null) {
                    result.add(signal);
                }
            }
        }
        String context = s.instance().contexts().getFirst();
        for (StackService x : s.stacks()) {
            result.addAll(service(context, x));
        }
        return Found.of(result);
    }

    private Signal container(ProjectRow p, ContainerRow c, boolean jobsKnown) {
        String service = c.service() != null ? c.service() : c.name();
        Signal.Builder b;
        if (c.job()) {
            if (jobsKnown || !c.jobFailed()) {
                return null;
            }
            b = Signal.about(id(), Severity.WARNING, "Job failed").detail(name(c) + ": " + state(c));
        } else if ("restarting".equals(c.state())) {
            b = Signal.about(id(), Severity.CRITICAL, "Restarting").detail(name(c) + " keeps restarting"
                    + (c.exitCode() != null && c.exitCode() != 0 ? " (last exit code " + c.exitCode() + ")" : ""));
        } else if (!c.running()) {
            boolean completed = "exited".equals(c.state()) && Integer.valueOf(0).equals(c.exitCode());
            b = completed ? Signal.about(id(), Severity.INFO, "Exited").detail(name(c) + " exited with code 0")
                    : Signal.about(id(), Severity.CRITICAL, "Not running").detail(name(c) + ": " + state(c));
        } else if ("unhealthy".equals(c.health())) {
            b = Signal.about(id(), Severity.CRITICAL, "Health check failing").detail(name(c) + " is unhealthy");
        } else {
            return null;
        }
        return b.project(p.context(), p.name()).service(service).subject(c.name()).build();
    }

    private List<Signal> service(String context, StackService x) {
        List<Signal> result = new ArrayList<>();
        boolean job = x.mode() != null && x.mode().endsWith("-job");
        Long desired = x.desiredTasks() != null ? x.desiredTasks() : x.replicas();
        if (!job && desired != null && x.runningTasks() != null && x.runningTasks() < desired) {
            Severity severity = x.runningTasks() == 0 ? Severity.CRITICAL : Severity.WARNING;
            result.add(Signal.about(id(), severity, x.runningTasks() == 0 ? "Not running" : "Tasks missing")
                    .stack(context, x.stack()).service(x.name())
                    .detail(x.runningTasks() + " of " + desired + " tasks running").subject("tasks").build());
        }
        if (x.updateState() != null && UPDATE_PROBLEMS.contains(x.updateState())) {
            result.add(Signal.about(id(), Severity.WARNING,
                    x.updateState().startsWith("rollback") ? "Update rolled back" : "Update paused")
                    .stack(context, x.stack()).service(x.name()).detail(x.updateMessage()).subject("update").build());
        }
        return result;
    }

    private static String name(ContainerRow c) {
        return c.name() != null && c.name().startsWith("/") ? c.name().substring(1) : c.name();
    }

    private static String state(ContainerRow c) {
        String state = c.state() == null ? "unknown state" : c.state();
        return c.exitCode() != null && "exited".equals(c.state()) ? "exited with code " + c.exitCode() : state;
    }
}
