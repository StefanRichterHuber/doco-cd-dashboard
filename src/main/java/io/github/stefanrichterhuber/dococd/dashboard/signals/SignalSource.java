package io.github.stefanrichterhuber.dococd.dashboard.signals;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;

/**
 * What a provider may look at: the instance, its last snapshot (all projects, stacks, jobs and runs, not narrowed to a
 * tenant), its alerts, the state of the configured Git repositories, and the time of the check.
 *
 * @param repositoryHead the probe result of the configured repository a project names (cd.doco.source.name), or null
 * @param masked         whether a label name is masked (dashboard.masked-labels); see {@link #visible(Map)}
 */
public record SignalSource(InstanceDef instance, InstanceSnapshot snapshot, AlertsMonitor.State alerts,
        Function<String, RepoStatus> repositoryHead, Predicate<String> masked, Instant now) {

    public List<ProjectRow> projects() {
        return nonNull(snapshot.projects().data());
    }

    public List<StackService> stacks() {
        return nonNull(snapshot.stacks().data());
    }

    public List<ScheduledJob> jobs() {
        return nonNull(snapshot.jobs().data());
    }

    public List<Run> runs() {
        return nonNull(snapshot.runs().data());
    }

    /** The probe result of the configured repository with this name, or null (not configured, not probed). */
    public RepoStatus repository(String name) {
        return name == null ? null : repositoryHead.apply(name);
    }

    /** The labels without masked ones, so that no secret ends up in a signal. */
    public Map<String, String> visible(Map<String, String> labels) {
        Map<String, String> visible = new LinkedHashMap<>();
        if (labels != null) {
            labels.forEach((k, v) -> {
                if (k != null && v != null && !masked.test(k)) {
                    visible.put(k, v);
                }
            });
        }
        return visible;
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }
}
