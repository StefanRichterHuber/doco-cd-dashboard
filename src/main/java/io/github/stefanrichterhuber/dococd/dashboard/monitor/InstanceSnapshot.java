package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;

/** What the dashboard last saw of an instance. Immutable; replaced by every refresh. */
public record InstanceSnapshot(String instance, Instant fetchedAt, Connection connection, boolean swarm,
        Section<List<Run>> runs, Section<List<ProjectRow>> projects, Section<List<StackService>> stacks,
        Section<List<ScheduledJob>> jobs, Section<SyncWindowReport> syncWindows) {

    /**
     * Whether a browser would see the same: equal sections and connection state, ignoring when and how fast the
     * instance was checked, the clock reading of the sync window report, and the age in containers' status text
     * ("Up 35 minutes"), which changes by itself.
     */
    public boolean sameContentAs(InstanceSnapshot other) {
        return other != null && swarm == other.swarm && runs.equals(other.runs)
                && projectsWithoutAge(projects).equals(projectsWithoutAge(other.projects))
                && stacks.equals(other.stacks) && jobs.equals(other.jobs)
                && windowsWithoutTime(syncWindows).equals(windowsWithoutTime(other.syncWindows))
                && sameConnection(connection, other.connection);
    }

    private static boolean sameConnection(Connection a, Connection b) {
        return a.state() == b.state() && Objects.equals(a.message(), b.message())
                && Objects.equals(a.version(), b.version()) && Objects.equals(a.metricsUp(), b.metricsUp())
                && Objects.equals(a.metricsError(), b.metricsError());
    }

    private static Section<List<ProjectRow>> projectsWithoutAge(Section<List<ProjectRow>> s) {
        return s.data() == null ? s
                : new Section<>(s.data().stream().map(ProjectRow::withoutAge).toList(), s.error(), s.status(),
                        s.permission());
    }

    private static Section<SyncWindowReport> windowsWithoutTime(Section<SyncWindowReport> s) {
        SyncWindowReport r = s.data();
        return r == null ? s
                : new Section<>(new SyncWindowReport(null, r.windows(), r.decision()), s.error(), s.status(),
                        s.permission());
    }

    public static InstanceSnapshot empty(String instance) {
        Section<List<Run>> runs = Section.notApplicable("not fetched yet");
        return new InstanceSnapshot(instance, null, Connection.unknown(), false, runs,
                Section.notApplicable("not fetched yet"), Section.notApplicable("not fetched yet"),
                Section.notApplicable("not fetched yet"), Section.notApplicable("not fetched yet"));
    }
}
