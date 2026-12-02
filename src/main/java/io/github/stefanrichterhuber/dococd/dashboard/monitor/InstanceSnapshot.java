package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.time.Instant;
import java.util.List;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;

/** What the dashboard last saw of an instance. Immutable; replaced by every refresh. */
public record InstanceSnapshot(String instance, Instant fetchedAt, Connection connection, boolean swarm,
        Section<List<Run>> runs, Section<List<ProjectRow>> projects, Section<List<StackService>> stacks,
        Section<List<ScheduledJob>> jobs, Section<SyncWindowReport> syncWindows) {

    public static InstanceSnapshot empty(String instance) {
        Section<List<Run>> runs = Section.notApplicable("not fetched yet");
        return new InstanceSnapshot(instance, null, Connection.unknown(), false, runs,
                Section.notApplicable("not fetched yet"), Section.notApplicable("not fetched yet"),
                Section.notApplicable("not fetched yet"), Section.notApplicable("not fetched yet"));
    }
}
