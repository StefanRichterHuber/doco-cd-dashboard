package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.NOW;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.container;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.job;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.managed;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.project;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LevelStat;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomChecks;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Matrix;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.TimeSeries;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider.Found;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

class SignalProvidersTest {

    static String line(Signal s) {
        return s.severity().name().toLowerCase() + " " + s.project() + "/" + s.service() + ": " + s.title()
                + (s.detail() == null ? "" : " – " + s.detail());
    }

    static List<String> lines(Found found) {
        return found.signals().stream().map(SignalProvidersTest::line).toList();
    }

    static OffsetDateTime at(String instant) {
        return Instant.parse(instant).atOffset(ZoneOffset.UTC);
    }

    // ---- connection ----

    @Test
    void anInstanceThatIsDownIsCritical() {
        Connection down = new Connection(Connection.State.DOWN, "connection refused", null, NOW, null, null, null,
                null);
        assertEquals(List.of("critical null/null: doco-cd not reachable – connection refused"),
                lines(new ConnectionSignals().signals(snapshot().connection(down).source())));
        assertTrue(new ConnectionSignals().signals(snapshot().source()).signals().isEmpty());
    }

    // ---- containers ----

    @Test
    void unhealthyDownAndRestartingServicesAreCritical() {
        var s = snapshot().projects(project("shop",
                container("shop-app-1", "app", "running", "unhealthy", 0, Map.of()),
                container("shop-db-1", "db", "exited", null, 137, Map.of()),
                container("shop-cache-1", "cache", "restarting", null, 1, Map.of()),
                container("shop-init-1", "init", "exited", null, 0, Map.of()),
                container("shop-web-1", "web", "running", "healthy", 0, Map.of())));
        assertEquals(List.of("critical shop/app: Health check failing – shop-app-1 is unhealthy",
                "critical shop/db: Not running – shop-db-1: exited with code 137",
                "critical shop/cache: Restarting – shop-cache-1 keeps restarting (last exit code 1)",
                "info shop/init: Exited – shop-init-1 exited with code 0"),
                lines(new ContainerSignals().signals(s.source())));
    }

    @Test
    void aStoppedProjectIsOneWarning() {
        var s = snapshot().projects(project("docs", container("docs-web-1", "web", "exited", null, 1, Map.of()),
                container("docs-api-1", "api", "exited", null, 1, Map.of())));
        assertEquals(List.of("warning docs/null: Stopped – No service of the project runs"),
                lines(new ContainerSignals().signals(s.source())));
    }

    @Test
    void retiredServicesAreInfoOncePerProject() {
        var web = container("wiki-web-1", "web", "exited", null, 137, Map.of()).withRetired("no longer in .doco-cd.yml");
        var db = container("wiki-db-1", "db", "exited", null, 2, Map.of()).withRetired("no longer in .doco-cd.yml");
        var s = snapshot().projects(project("wiki", web, db),
                project("traefik", container("traefik", "traefik", "running", null, 0, Map.of()),
                        container("authelia", "authelia", "exited", null, 1, Map.of())
                                .withRetired("listed as retired")));
        assertEquals(List.of("info wiki/null: Retired – Stopped and no longer in .doco-cd.yml; remove its containers"
                + " when they are no longer needed",
                "info traefik/authelia: Retired – authelia is stopped and listed as retired; remove its containers"
                        + " when they are no longer needed"),
                lines(new ContainerSignals().signals(s.source())));
    }

    @Test
    void aFailedJobOfARetiredProjectStillShows() {
        var web = container("wiki-web-1", "web", "exited", null, 0, Map.of()).withRetired("listed as retired");
        var s = snapshot().projects(project("wiki", web, job("wiki-backup-1", "backup", "exited", 1))).jobs(null);
        assertEquals(List.of("info", "warning"), new ContainerSignals().signals(s.source()).signals().stream()
                .map(x -> x.severity().name().toLowerCase()).toList());
    }

    @Test
    void aRetiredProjectIsNotBehindItsBranch() {
        var web = container("shop-web-1", "web", "exited", null, 0, Map.of());
        var stopped = snapshot().projects(
                managed("shop", "git.example.com/acme/shop", "refs/heads/main", OLD, web));
        var retired = snapshot().projects(managed("shop", "git.example.com/acme/shop", "refs/heads/main", OLD,
                web.withRetired("no longer in .doco-cd.yml")));
        assertEquals(1, new DeploySignals().signals(stopped.source(AlertsMonitor.State.NONE,
                n -> head("refs/heads/main"))).signals().size());
        assertTrue(new DeploySignals().signals(retired.source(AlertsMonitor.State.NONE,
                n -> head("refs/heads/main"))).signals().isEmpty());
    }

    @Test
    void jobContainersCountOnlyWithoutDocoCdsJobList() {
        var s = snapshot().projects(project("shop", container("shop-app-1", "app", "running", null, 0, Map.of()),
                job("shop-backup-1", "backup", "exited", 1)));
        assertTrue(new ContainerSignals().signals(s.source()).signals().isEmpty());
        assertEquals(List.of("warning shop/backup: Job failed – shop-backup-1: exited with code 1"),
                lines(new ContainerSignals().signals(s.jobs(null).source())));
    }

    @Test
    void swarmServicesWithMissingTasksOrARolledBackUpdate() {
        var s = snapshot().stacks(
                new StackService("1", "mon_grafana", "mon", "grafana", "replicated", 2L, 1L, 2L, null, null, Map.of(),
                        List.of(), List.of()),
                new StackService("2", "mon_prom", "mon", "prom", "replicated", 1L, 0L, 1L, "rollback_completed",
                        "update failed", Map.of(), List.of(), List.of()),
                new StackService("3", "mon_job", "mon", "job", "replicated-job", null, 0L, 1L, null, null, Map.of(),
                        List.of(), List.of()));
        Found found = new ContainerSignals().signals(s.source());
        assertEquals(List.of("warning mon/mon_grafana: Tasks missing – 1 of 2 tasks running",
                "critical mon/mon_prom: Not running – 0 of 1 tasks running",
                "warning mon/mon_prom: Update rolled back – update failed"), lines(found));
        assertTrue(found.signals().stream().allMatch(Signal::stack));
    }

    // ---- jobs ----

    static ScheduledJob scheduledJob(String name, String stack, Boolean valid, String scheduleError, Run lastRun) {
        return new ScheduledJob(name, "default", stack, "exec", "0 3 * * *", null, null, null, "idle", "repo",
                scheduleError, null, null, true, true, valid, null, null, null, lastRun);
    }

    static Run run(String status, String message, String created, List<Run.RunTarget> deployments) {
        return new Run("r-" + created, "poll", status, "repo", null, null, deployments, message, at(created),
                at(created), at(created), at(created));
    }

    @Test
    void failedAndInvalidJobsAreWarningsOnTheirProject() {
        var s = snapshot().projects(project("shop", container("shop-app-1", "app", "running", null, 0, Map.of()),
                job("shop-backup-1", "backup", "exited", 1)))
                .jobs(List.of(
                        scheduledJob("shop-backup-1", "shop", true, null,
                                run("failed", "exit code 1", "2026-12-09T03:00:00Z", null)),
                        scheduledJob("orphan", null, false, "bad cron", null),
                        scheduledJob("fine", "shop", true, null, run("succeeded", null, "2026-12-09T03:00:00Z", null))));
        Found found = new JobSignals().signals(s.source());
        assertEquals(List.of("warning shop/backup: Job failed – shop-backup-1: exit code 1",
                "warning null/orphan: Job schedule invalid – bad cron"), lines(found));
        assertEquals(Instant.parse("2026-12-09T03:00:00Z"), found.signals().getFirst().since());
    }

    // ---- alerts ----

    static Alert alert(String name, String state, String severity, String project, String service) {
        return new Alert(name, state, severity, name + " summary", null, "2026-12-09T11:00:00Z", project, service,
                Map.of("alertname", name));
    }

    @Test
    void alertsBySeverityAndState() {
        var state = new AlertsMonitor.State(List.of(alert("Down", "firing", "critical", "shop", "app"),
                alert("Slow", "firing", "warning", "shop", null), alert("Soon", "pending", "critical", "shop", null),
                alert("Disk", "firing", "page", null, null), alert("Gone", "firing", "warning", "old-thing", null)),
                null, NOW);
        var s = snapshot().projects(project("shop", container("shop-app-1", "app", "running", null, 0, Map.of())));
        Found found = new AlertSignals().signals(s.source(state, name -> null));
        assertEquals(List.of("critical shop/app: Down – Down summary", "warning shop/null: Slow – Slow summary",
                "info shop/null: Soon (pending) – Soon summary", "critical null/null: Disk – Disk summary",
                "warning null/null: Gone – Gone summary"), lines(found));
        assertEquals(Instant.parse("2026-12-09T11:00:00Z"), found.signals().getFirst().since());
    }

    @Test
    void alertsThatCouldNotBeAskedForAreAnError() {
        var state = new AlertsMonitor.State(List.of(), "Prometheus not reachable", NOW);
        assertEquals("Prometheus not reachable", new AlertSignals().signals(snapshot().source(state, n -> null)).error());
        // not asked yet: nothing to say
        assertNull(new AlertSignals().signals(snapshot().source()).error());
    }

    // ---- deploys ----

    static final List<Run.RunTarget> SHOP = List.of(new Run.RunTarget("shop", "default"));
    static final String HEAD = "1111111111111111111111111111111111111111";
    static final String OLD = "2222222222222222222222222222222222222222";

    static RepoStatus head(String ref) {
        return new RepoStatus("shop", RepoStatus.State.UP, true, "ok", 1L, ref, HEAD, NOW, NOW);
    }

    @Test
    void theNewestDeployOfAProjectFailed() {
        var s = snapshot().projects(managed("shop", "git.example.com/acme/shop", null, null,
                container("shop-app-1", "app", "running", null, 0, Map.of())))
                .runs(run("succeeded", "ok", "2026-12-09T09:00:00Z", SHOP),
                        run("failed", "image not found", "2026-12-09T10:00:00Z", SHOP),
                        run("failed", "other", "2026-12-09T11:00:00Z", List.of(new Run.RunTarget("docs", "default"))));
        assertEquals(List.of("warning shop/null: Deploy failed – image not found"),
                lines(new DeploySignals().signals(s.source())));
        // a later successful deploy clears it
        var fixed = s.runs(run("failed", "image not found", "2026-12-09T10:00:00Z", SHOP),
                run("succeeded", "ok", "2026-12-09T10:30:00Z", SHOP));
        assertTrue(new DeploySignals().signals(fixed.source()).signals().isEmpty());
    }

    @Test
    void aDeployBehindItsBranchIsInfo() {
        var behind = snapshot().projects(managed("shop", "git.example.com/acme/shop", "refs/heads/main", OLD,
                container("shop-app-1", "app", "running", null, 0, Map.of())));
        assertEquals(List.of("info shop/null: Behind its branch – Deployed 2222222, main is at 1111111"),
                lines(new DeploySignals().signals(behind.source(AlertsMonitor.State.NONE,
                        name -> head("refs/heads/main")))));
        // deployed from another branch: not comparable
        assertTrue(new DeploySignals().signals(behind.source(AlertsMonitor.State.NONE,
                name -> head("refs/heads/release"))).signals().isEmpty());
        var current = snapshot().projects(managed("shop", "git.example.com/acme/shop", "refs/heads/main", HEAD,
                container("shop-app-1", "app", "running", null, 0, Map.of())));
        assertTrue(new DeploySignals().signals(current.source(AlertsMonitor.State.NONE,
                name -> head("refs/heads/main"))).signals().isEmpty());
    }

    // ---- logs ----

    static final LogSignals.Thresholds THRESHOLDS = new LogSignals.Thresholds(Duration.ofMinutes(15), 1, 100, 50);

    @Test
    void errorAndWarningLinesByThreshold() {
        var s = snapshot().projects(project("shop",
                container("shop-app-1", "app", "running", null, 0, Map.of()),
                container("shop-db-1", "db", "running", null, 0, Map.of()),
                container("shop-worker-1", "worker", "running", null, 0, Map.of()),
                container("shop-noisy-1", "noisy", "running", null, 0,
                        Map.of(LogSignals.LABEL_PREFIX + "errors", "20"))));
        List<LevelStat> stats = List.of(new LevelStat("shop", "app", "error", 150),
                new LevelStat("shop", "db", "error", 3), new LevelStat("shop", "db", "warn", 7),
                new LevelStat("shop", "worker", "warn", 60), new LevelStat("shop", "noisy", "error", 10),
                new LevelStat("old-thing", "web", "error", 5));
        List<Signal> found = new LogSignals(null, THRESHOLDS).signals(s.source(), stats);
        assertEquals(List.of("critical shop/app: Errors in the logs – 150 errors, 0 warnings in the last 15 minutes",
                "warning shop/db: Errors in the logs – 3 errors, 7 warnings in the last 15 minutes",
                "info shop/worker: Warnings in the logs – 0 errors, 60 warnings in the last 15 minutes"),
                found.stream().map(SignalProvidersTest::line).toList());
    }

    @Test
    void windowsInWords() {
        assertEquals("15 minutes", LogSignals.duration(Duration.ofMinutes(15)));
        assertEquals("minute", LogSignals.duration(Duration.ofMinutes(1)));
        assertEquals("3 hours", LogSignals.duration(Duration.ofHours(3)));
        assertEquals("3 days", LogSignals.duration(Duration.ofDays(3)));
    }

    // ---- checks ----

    /** A Prometheus that answers each query from the map (unknown ones: no series), or fails every query. */
    static PrometheusClient prometheus(Map<String, List<TimeSeries>> answers, String error) {
        return new PrometheusClient(null, null) {
            @Override
            public CompletableFuture<Matrix> query(InstanceDef def, String promql, Instant at) {
                if (error != null) {
                    return CompletableFuture.completedFuture(new Matrix(List.of(), 0, error));
                }
                List<TimeSeries> series = answers.getOrDefault(promql, List.of());
                return CompletableFuture.completedFuture(new Matrix(series, series.size(), null));
            }
        };
    }

    static final Map<String, String> CHECK_LABELS = Map.of(
            "doco-cd-dashboard.check.battery", "min by (device) (battery) < 15",
            "doco-cd-dashboard.check.battery.title", "Battery low",
            "doco-cd-dashboard.check.battery.severity", "critical",
            "doco-cd-dashboard.check.battery.detail", "{{device}} at {{value}} %",
            "doco-cd-dashboard.check.errors", "rate(errors[$__rate_interval]) > 1",
            "doco-cd-dashboard.check.Bad", "up == 0");

    @Test
    void eachSeriesOfACheckIsASignal() {
        var s = snapshot().projects(project("zigbee", container("zigbee-z2m-1", "z2m", "running", null, 0,
                CHECK_LABELS)));
        var prometheus = prometheus(Map.of("min by (device) (battery) < 15",
                List.of(new TimeSeries(Map.of("device", "door"), new Double[] { 9.0 }),
                        new TimeSeries(Map.of("device", "window"), new Double[] { 12.5 }))), null);
        assertEquals(List.of("info zigbee/z2m: Check misdeclared: Bad – 'Bad' is not a valid check id: lower-case "
                + "letters, digits and dashes", "critical zigbee/z2m: Battery low – door at 9 %",
                "critical zigbee/z2m: Battery low – window at 12.5 %"),
                lines(new CheckSignals(prometheus).signals(s.source())));
    }

    @Test
    void checksUseAFixedRateInterval() {
        List<String> asked = new ArrayList<>();
        var s = snapshot().projects(project("app", container("app-web-1", "web", "running", null, 0,
                Map.of("doco-cd-dashboard.check.errors", "rate(errors[$__rate_interval]) > 1"))));
        var prometheus = new PrometheusClient(null, null) {
            @Override
            public CompletableFuture<Matrix> query(InstanceDef def, String promql, Instant at) {
                asked.add(promql);
                return CompletableFuture.completedFuture(new Matrix(List.of(), 0, null));
            }
        };
        assertTrue(new CheckSignals(prometheus).signals(s.source()).signals().isEmpty());
        assertEquals(List.of("rate(errors[5m]) > 1"), asked);
    }

    @Test
    void whenPrometheusFailsForAllChecksTheProviderSaysWhy() {
        var s = snapshot().projects(project("zigbee", container("zigbee-z2m-1", "z2m", "running", null, 0,
                CHECK_LABELS)));
        Found found = new CheckSignals(prometheus(Map.of(), "Prometheus not reachable")).signals(s.source());
        assertEquals("Prometheus not reachable", found.error());
        // the misdeclared one stays: it is not Prometheus' fault
        assertEquals(1, found.signals().size());
    }

    @Test
    void checkDetailsFromTemplates() {
        assertEquals("door at 9 %", CustomChecks.render("{{device}} at {{ value }} %", Map.of("device", "door"), 9.0));
        assertEquals(" at 0.33", CustomChecks.render("{{missing}} at {{value}}", Map.of(), 1.0 / 3));
        assertEquals("device=door: 2", CustomChecks.render(null, Map.of("device", "door", "__name__", "x"), 2.0));
        assertEquals("Value no value", CustomChecks.render(null, Map.of(), null));
        // a replacement with $ or \ is taken literally
        assertEquals("cost $5", CustomChecks.render("cost {{v}}", Map.of("v", "$5"), 1.0));
    }

    @Test
    void checkDefinitions() {
        var checks = CustomChecks.parse(List.of(new io.github.stefanrichterhuber.dococd.dashboard.prometheus
                .CustomMetrics.ServiceLabels("z2m", Map.of(
                        "doco-cd-dashboard.check.a.query", "up == 0",
                        "doco-cd-dashboard.check.b.severity", "fatal",
                        "doco-cd-dashboard.check.b", "up == 0",
                        "doco-cd-dashboard.check.c.title", "No query",
                        "doco-cd-dashboard.check.d", "up == 0",
                        "doco-cd-dashboard.check.d.password", "x"))), name -> name.contains("password"));
        assertEquals(List.of("a", "b", "c", "d"), checks.stream().map(CustomChecks.CustomCheck::id).toList());
        assertNull(checks.get(0).error());
        assertEquals("warning", checks.get(0).severity());
        assertTrue(checks.get(1).error().startsWith("Unknown severity 'fatal'"));
        assertTrue(checks.get(2).error().startsWith("No query"));
        assertNull(checks.get(3).error());
    }
}
