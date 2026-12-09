package io.github.stefanrichterhuber.dococd.dashboard.signals;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.LogsDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.PrometheusDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Section;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;

/** Instances, snapshots and sources for the signal tests. */
public final class SignalFixtures {

    public static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");

    private SignalFixtures() {
    }

    /** An instance with a log store and a Prometheus connection, context "default". */
    public static InstanceDef instance() {
        return new InstanceDef("alpha", "Alpha", URI.create("http://doco-cd"), "k", Optional.empty(),
                Optional.of(new LogsDef(URI.create("http://logs"), "alpha-host")), List.of("default"),
                SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1), false, Optional.empty(),
                Optional.empty(), Optional.empty(),
                Optional.of(new PrometheusDef(URI.create("http://prometheus"), Map.of("host", "alpha-host"))));
    }

    public static ContainerRow container(String name, String service, String state, String health, Integer exitCode,
            Map<String, String> labels) {
        return new ContainerRow(name, name, service, "img", state, state, health, exitCode, List.of(), labels, false,
                List.of(), List.of());
    }

    public static ContainerRow job(String name, String service, String state, Integer exitCode) {
        return new ContainerRow(name, name, service, "img", state, state, null, exitCode, List.of(), Map.of(), true,
                List.of(), List.of());
    }

    public static ProjectRow project(String name, ContainerRow... containers) {
        return ProjectRow.of("default", name, "running", null, null, null, null, null, null, null,
                List.of(containers));
    }

    public static ProjectRow managed(String name, String repository, String reference, String revision,
            ContainerRow... containers) {
        return ProjectRow.of("default", name, "running", null, null, repository, revision, reference, name, null,
                List.of(containers));
    }

    public static Snapshot snapshot() {
        return new Snapshot(new Connection(Connection.State.UP, "healthy", 1L, NOW, NOW, null, null, null),
                List.of(), List.of(), List.of(), List.of());
    }

    /** A snapshot to build up; jobs null: doco-cd's job list is not known. */
    public record Snapshot(Connection connection, List<ProjectRow> projects, List<ScheduledJob> jobs, List<Run> runs,
            List<StackService> stacks) {

        public Snapshot projects(ProjectRow... p) {
            return new Snapshot(connection, List.of(p), jobs, runs, stacks);
        }

        public Snapshot jobs(List<ScheduledJob> j) {
            return new Snapshot(connection, projects, j, runs, stacks);
        }

        public Snapshot runs(Run... r) {
            return new Snapshot(connection, projects, jobs, List.of(r), stacks);
        }

        public Snapshot stacks(StackService... s) {
            return new Snapshot(connection, projects, jobs, runs, List.of(s));
        }

        public Snapshot connection(Connection c) {
            return new Snapshot(c, projects, jobs, runs, stacks);
        }

        public InstanceSnapshot build() {
            return new InstanceSnapshot("alpha", NOW, connection, !stacks.isEmpty(), Section.ok(runs),
                    Section.ok(projects), Section.ok(stacks),
                    jobs == null ? Section.notApplicable("no jobs:read") : Section.ok(jobs), Section.ok(null));
        }

        public SignalSource source() {
            return source(AlertsMonitor.State.NONE, name -> null);
        }

        public SignalSource source(AlertsMonitor.State alerts, Function<String, RepoStatus> repos) {
            return new SignalSource(instance(), build(), alerts, repos, name -> name.contains("password"), NOW);
        }
    }
}
