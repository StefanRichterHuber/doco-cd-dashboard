package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection.State;

class InstanceSnapshotTest {

    static InstanceSnapshot snapshot(Instant at, long latency, String projectStatus, OffsetDateTime windowsTime) {
        Connection c = new Connection(State.UP, null, latency, at, at, "v0.139.0", true, null);
        ProjectRow p = ProjectRow.of("default", "shop", projectStatus, null, null, null, null, null, null, null,
                List.of());
        return new InstanceSnapshot("a", at, c, false, Section.ok(List.of()), Section.ok(List.of(p)),
                Section.notApplicable("not a Swarm instance"), Section.ok(List.of()),
                Section.ok(new SyncWindowReport(windowsTime, List.of(), null)));
    }

    @Test
    void checkTimesAndLatencyAreNotAChange() {
        Instant t = Instant.parse("2026-12-02T10:00:00Z");
        var first = snapshot(t, 12, "running(1)", OffsetDateTime.parse("2026-12-02T10:00:00Z"));
        var second = snapshot(t.plusSeconds(15), 30, "running(1)", OffsetDateTime.parse("2026-12-02T10:00:15Z"));
        assertTrue(second.sameContentAs(first));
    }

    @Test
    void changedDataIsAChange() {
        Instant t = Instant.parse("2026-12-02T10:00:00Z");
        var first = snapshot(t, 12, "running(1)", null);
        assertFalse(snapshot(t, 12, "exited(1)", null).sameContentAs(first));
        assertFalse(first.sameContentAs(null));
        assertFalse(first.sameContentAs(InstanceSnapshot.empty("a")));
    }
}
