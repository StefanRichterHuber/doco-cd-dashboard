package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection.State;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;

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

    static InstanceSnapshot withContainer(String state, String status, String health) {
        Instant t = Instant.parse("2026-12-02T10:00:00Z");
        Connection c = new Connection(State.UP, null, 12L, t, t, "v0.139.0", true, null);
        ContainerRow container = new ContainerRow("c1", "shop-app-1", "app", "shop:1", state, status, health,
                0, List.of(), java.util.Map.of(), false, List.of(), List.of());
        ProjectRow p = ProjectRow.of("default", "shop", "running(1)", null, null, null, null, null, null, null,
                List.of(container));
        return new InstanceSnapshot("a", t, c, false, Section.ok(List.of()), Section.ok(List.of(p)),
                Section.notApplicable("not a Swarm instance"), Section.ok(List.of()),
                Section.ok(new SyncWindowReport(null, List.of(), null)));
    }

    @Test
    void theAgeInDockersStatusIsNotAChange() {
        var first = withContainer("running", "Up 35 minutes (healthy)", "healthy");
        assertTrue(withContainer("running", "Up 36 minutes (healthy)", "healthy").sameContentAs(first));
        assertTrue(withContainer("running", "Up About an hour (healthy)", "healthy").sameContentAs(first));
        var exited = withContainer("exited", "Exited (1) 3 hours ago", null);
        assertTrue(withContainer("exited", "Exited (1) 4 hours ago", null).sameContentAs(exited));
    }

    @Test
    void whatTheStatusSaysBesidesTheAgeIsAChange() {
        var first = withContainer("running", "Up 35 minutes (healthy)", "healthy");
        assertFalse(withContainer("running", "Up 36 minutes (unhealthy)", "unhealthy").sameContentAs(first));
        assertFalse(withContainer("exited", "Exited (1) 2 seconds ago", null).sameContentAs(first));
        assertFalse(withContainer("running", "Up 35 minutes (Paused)", "healthy").sameContentAs(first));
    }

    @Test
    void agePhrases() {
        for (String status : List.of("Up 35 minutes", "Up About a minute", "Up About an hour", "Up 2 days",
                "Up Less than a second", "Up 1 second", "Up 3 weeks", "Up 2 months", "Up 1 year")) {
            assertEquals("Up", strip(status), status);
        }
        assertEquals("Exited (137) ago", strip("Exited (137) ago")); // no age, nothing to strip
        assertEquals("Exited (1)", strip("Exited (1) 3 hours ago"));
        assertEquals("Restarting (1)", strip("Restarting (1) 5 seconds ago"));
        assertEquals("Up (healthy)", strip("Up 35 minutes (healthy)"));
        assertEquals("Created", strip("Created"));
    }

    static String strip(String status) {
        return new ContainerRow("c", "n", "s", "i", "running", status, null, null, List.of(), java.util.Map.of(),
                false, List.of(), List.of()).withoutAge().status();
    }
}
