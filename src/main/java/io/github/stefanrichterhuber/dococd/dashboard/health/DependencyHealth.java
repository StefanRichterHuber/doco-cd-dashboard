package io.github.stefanrichterhuber.dococd.dashboard.health;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.SnapshotStore;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;

/**
 * Builds the health responses for doco-cd instances and Git repositories from the last background check. Never
 * calls a dependency itself, and never reports keys, tokens or credentials in URLs.
 */
@Singleton
public class DependencyHealth {

    private final Registry registry;
    private final SnapshotStore snapshots;
    private final GitRepoProbe git;
    private final AlertsMonitor alerts;

    @Inject
    public DependencyHealth(Registry registry, SnapshotStore snapshots, GitRepoProbe git, AlertsMonitor alerts) {
        this.alerts = alerts;
        this.registry = registry;
        this.snapshots = snapshots;
        this.git = git;
    }

    /** DOWN when an instance is down; degraded instances (e.g. a missing key permission) stay UP with a warning. */
    public HealthCheckResponse instances() {
        HealthCheckResponseBuilder b = HealthCheckResponse.named("doco-cd instances");
        boolean up = true;
        for (InstanceDef def : registry.instances()) {
            Connection c = snapshots.get(def.id()).connection();
            StringBuilder value = new StringBuilder(c.state().name());
            if (c.latencyMs() != null) {
                value.append(", ").append(c.latencyMs()).append(" ms");
            }
            if (c.version() != null) {
                value.append(", ").append(c.version());
            }
            if (c.state() != Connection.State.UP && c.message() != null) {
                value.append(": ").append(c.message());
            }
            b.withData(def.id(), value.toString());
            b.withData(def.id() + ".url", def.url().toString());
            if (c.lastSuccess() != null) {
                b.withData(def.id() + ".last-success", c.lastSuccess().toString());
            }
            if (Boolean.FALSE.equals(c.metricsUp())) {
                b.withData(def.id() + ".metrics", "DOWN: " + c.metricsError());
            } else if (Boolean.TRUE.equals(c.metricsUp())) {
                b.withData(def.id() + ".metrics", "UP");
            }
            if (def.prometheus().isPresent()) {
                // like the metrics: alerts are an addition, a Prometheus that is down leaves the instance UP
                var a = alerts.get(def.id());
                b.withData(def.id() + ".prometheus", a.checkedAt() == null ? "UNKNOWN (not checked)"
                        : a.error() == null ? "UP" : "DOWN: " + a.error());
            }
            up &= c.state() != Connection.State.DOWN;
        }
        return b.status(up).build();
    }

    /** DOWN when a probed repository is unreachable, rejects the token, or lacks the configured reference. */
    public HealthCheckResponse repositories() {
        HealthCheckResponseBuilder b = HealthCheckResponse.named("Git repositories");
        boolean up = true;
        for (RepoDef repo : registry.repositories()) {
            RepoStatus s = git.status(repo.id());
            StringBuilder value = new StringBuilder(s.state().name());
            if (!s.checked() && s.state() != RepoStatus.State.UNKNOWN) {
                value.append(" (not checked)");
            }
            if (s.latencyMs() != null) {
                value.append(", ").append(s.latencyMs()).append(" ms");
            }
            if (s.sha() != null) {
                value.append(", ").append(s.ref()).append(" @ ").append(s.sha(), 0, Math.min(12, s.sha().length()));
            }
            if (s.state() != RepoStatus.State.UP && s.message() != null) {
                value.append(": ").append(s.message());
            }
            b.withData(repo.id(), value.toString());
            b.withData(repo.id() + ".url", repo.displayUrl());
            up &= s.state() != RepoStatus.State.DOWN;
        }
        return b.status(up).build();
    }
}
