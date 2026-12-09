package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.TenantDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.RepoUrls;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ComposeProject;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogFilter;
import io.github.stefanrichterhuber.dococd.dashboard.metrics.MetricsStore;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Section;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.SnapshotStore;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.CustomMetric;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusMetrics.ChartSpec;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Can;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.AlertSource;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ConnectionRow;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Connections;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.DeployTarget;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.InstanceRef;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.InstanceSummary;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.InstanceView;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Kpis;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Attention;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ProviderRow;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signals;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Deploy;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.LogHistogram;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.LogPage;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.InstanceAlerts;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ProjectAlerts;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Me;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Metrics;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Overview;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ProjectView;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ProjectMetricsInfo;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.HostMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Resources;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.RepoView;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Repos;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.RunRow;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Runs;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.StackView;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.TenantRef;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.WindowRow;
import io.github.stefanrichterhuber.dococd.dashboard.security.NoLoginAuthenticationMechanism;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Builds the views of a tenant from the snapshots. A tenant with repositories only sees runs, projects, stacks,
 * jobs and sync windows of those repositories; everything else of its instances stays hidden.
 */
@Singleton
public class TenantViews {

    private final Registry registry;
    private final TenantAccess access;
    private final SnapshotStore snapshots;
    private final GitRepoProbe git;
    private final MetricsStore metrics;
    private final DocoCdClients clients;
    private final InstanceMonitor monitor;
    private final LogsClient logs;
    private final AlertsMonitor alerts;
    private final PrometheusMetrics prometheus;
    private final Signals signals;

    @Inject
    public TenantViews(Registry registry, TenantAccess access, SnapshotStore snapshots, GitRepoProbe git,
            MetricsStore metrics, DocoCdClients clients, InstanceMonitor monitor, LogsClient logs,
            AlertsMonitor alerts, PrometheusMetrics prometheus, Signals signals) {
        this.alerts = alerts;
        this.signals = signals;
        this.prometheus = prometheus;
        this.registry = registry;
        this.access = access;
        this.snapshots = snapshots;
        this.git = git;
        this.metrics = metrics;
        this.clients = clients;
        this.monitor = monitor;
        this.logs = logs;
    }

    public Me me(SecurityIdentity identity) {
        List<TenantRef> tenants = access.tenants(identity).entrySet().stream()
                .map(e -> ref(e.getKey(), e.getValue())).toList();
        String user = identity.getPrincipal() == null ? "anonymous" : identity.getPrincipal().getName();
        return new Me(user, access.globalAdmin(identity), tenants, NoLoginAuthenticationMechanism.noLogin(identity));
    }

    static TenantRef ref(TenantDef t, Role role) {
        return new TenantRef(t.id(), t.name(), role.name().toLowerCase());
    }

    static TenantRef ref(Access a) {
        return ref(a.tenant(), a.role());
    }

    static Can can(Access a) {
        return new Can(a.can(Role.OPERATOR), a.can(Role.ADMIN));
    }

    // ---- filters: what of an instance belongs to the tenant ----

    /**
     * What a tenant limited by labels sees of an instance: the names of its projects and stacks, and the repositories
     * they come from (normalized). Runs, jobs and sync windows belong to repositories, so they are narrowed to these.
     */
    record Scope(Set<String> names, Set<String> repositories) {

        boolean coversRepository(String repository) {
            return repository != null && !repository.isBlank()
                    && repositories.contains(RepoUrls.normalize(repository));
        }
    }

    static Scope scope(TenantDef t, InstanceSnapshot s) {
        Set<String> names = new LinkedHashSet<>();
        Set<String> repos = new LinkedHashSet<>();
        projects(t, s).forEach(p -> {
            names.add(p.name());
            if (p.repository() != null) {
                repos.add(RepoUrls.normalize(p.repository()));
            }
        });
        stacks(t, s).forEach(x -> {
            names.add(x.stack());
            String repo = x.labels().get(InstanceMonitor.LABEL_REPOSITORY);
            if (repo != null) {
                repos.add(RepoUrls.normalize(repo));
            }
        });
        return new Scope(names, repos);
    }

    /**
     * Runs of the tenant's repositories. A tenant limited by labels sees the runs of its projects' repositories, and
     * of those that name what they deployed only the ones that deployed one of its projects.
     */
    static List<Run> runs(TenantDef t, InstanceSnapshot s) {
        List<Run> runs = nonNull(s.runs().data()).stream().filter(r -> t.coversRepository(r.repository())).toList();
        if (!t.labelScoped()) {
            return runs;
        }
        Scope scope = scope(t, s);
        return runs.stream().filter(r -> scope.coversRepository(r.repository())
                && (r.deployments() == null || r.deployments().isEmpty()
                        || r.deployments().stream().anyMatch(d -> scope.names().contains(d.stack()))))
                .toList();
    }

    static List<ProjectRow> projects(TenantDef t, InstanceSnapshot s) {
        return nonNull(s.projects().data()).stream().filter(p -> covers(t, p)).toList();
    }

    /** Whether the project belongs to the tenant: its repository, and its containers' labels. */
    static boolean covers(TenantDef t, ProjectRow p) {
        return t.coversProject(p.repository(), p.containerLabels());
    }

    /**
     * The repositories a tenant sees: its configured ones, or those its instances may deploy; for a tenant limited by
     * labels only, those of its projects and stacks on its instances.
     */
    public List<RepoDef> repositories(TenantDef t) {
        List<RepoDef> all = registry.repositoriesOf(t);
        if (t.repositoryActions()) {
            return all;
        }
        Set<String> ofProjects = t.instances().stream()
                .flatMap(id -> scope(t, snapshots.get(id)).repositories().stream()).collect(Collectors.toSet());
        return all.stream().filter(r -> ofProjects.contains(r.repoName())).toList();
    }

    /**
     * The projects the dashboard shows the tenant: those it may see, without the ones hidden by label
     * (doco-cd-dashboard.hidden) or, with hide-unmanaged-projects, those doco-cd did not deploy. Actions, issues and
     * reactions still reach hidden projects; only the views leave them out.
     */
    static List<ProjectRow> shownProjects(TenantDef t, InstanceDef def, InstanceSnapshot s) {
        return projects(t, s).stream().filter(p -> shown(def, p)).toList();
    }

    static boolean shown(InstanceDef def, ProjectRow p) {
        return !p.hidden() && (p.managed() || !def.hideUnmanagedProjects());
    }

    static List<StackService> stacks(TenantDef t, InstanceSnapshot s) {
        return covered(t, nonNull(s.stacks().data()));
    }

    /**
     * The services of the tenant's repositories; for a tenant limited by labels, only of the stacks that have a
     * service whose labels match (then all their services of those repositories).
     */
    static List<StackService> covered(TenantDef t, List<StackService> services) {
        List<StackService> ofRepos = services.stream()
                .filter(x -> t.coversRepository(x.labels().get(InstanceMonitor.LABEL_REPOSITORY))).toList();
        if (!t.labelScoped()) {
            return ofRepos;
        }
        Set<String> matching = ofRepos.stream().filter(x -> t.projects().matches(x.labels()))
                .map(StackService::stack).collect(Collectors.toSet());
        return ofRepos.stream().filter(x -> matching.contains(x.stack())).toList();
    }

    /**
     * Scheduled jobs of the tenant's repositories; for a tenant limited by labels, the jobs of its projects (or, for
     * jobs that do not name their project, of its projects' repositories).
     */
    public static List<ScheduledJob> jobs(TenantDef t, InstanceSnapshot s) {
        List<ScheduledJob> jobs = nonNull(s.jobs().data()).stream().filter(j -> t.coversRepository(j.repository()))
                .toList();
        if (!t.labelScoped()) {
            return jobs;
        }
        Scope scope = scope(t, s);
        return jobs.stream().filter(j -> j.stack() != null && !j.stack().isBlank() ? scope.names().contains(j.stack())
                : scope.coversRepository(j.repository())).toList();
    }

    static SyncWindowReport windows(TenantDef t, InstanceSnapshot s) {
        SyncWindowReport report = s.syncWindows().data();
        if (report == null || !t.restricted()) {
            return report;
        }
        Predicate<String> covers = t.labelScoped() ? scope(t, s)::coversRepository : t::coversRepository;
        List<SyncWindowReport.Window> windows = nonNull(report.windows()).stream()
                .filter(w -> w.repositories() == null || w.repositories().isEmpty()
                        || w.repositories().stream().anyMatch(covers))
                .toList();
        return new SyncWindowReport(report.time(), windows, report.decision());
    }

    private static <T> Section<T> narrowed(Section<?> original, T data) {
        return new Section<>(data, original.error(), original.status(), original.permission());
    }

    // ---- views ----

    InstanceSummary summary(TenantDef t, InstanceDef def) {
        InstanceSnapshot s = snapshots.get(def.id());
        List<ProjectRow> projects = shownProjects(t, def, s);
        List<ScheduledJob> jobs = jobs(t, s);
        List<Run> runs = runs(t, s);
        Instant dayAgo = Instant.now().minus(Duration.ofDays(1));
        int failed24h = (int) runs.stream()
                .filter(r -> "failed".equals(r.status()) && r.createdAt() != null
                        && r.createdAt().toInstant().isAfter(dayAgo))
                .count();
        Run last = runs.stream().max(Comparator.comparing(TenantViews::runTime)).orElse(null);
        boolean hasProjects = s.projects().data() != null;
        boolean hasJobs = s.jobs().data() != null;
        return new InstanceSummary(def.id(), def.name(), def.url().toString(), s.connection(), s.swarm(),
                s.fetchedAt() == null ? null : s.fetchedAt().toString(), hasProjects ? projects.size() : null,
                hasProjects ? (int) projects.stream().filter(ProjectRow::healthy).count() : null,
                s.stacks().data() == null ? null : stacks(t, s).size(), hasJobs ? jobs.size() : null,
                hasJobs ? (int) jobs.stream().filter(ScheduledJob::failing).count() : null, failed24h, last,
                def.metricsUrl().isPresent(), def.prometheus().isPresent() && !t.restricted(),
                def.prometheus().isPresent());
    }

    private static int zeroIfNull(Integer value) {
        return value == null ? 0 : value;
    }

    private static OffsetDateTime runTime(Run r) {
        return r.createdAt() == null ? OffsetDateTime.MIN : r.createdAt();
    }

    private List<RunRow> runRows(TenantDef t) {
        List<RunRow> rows = new ArrayList<>();
        for (String id : t.instances()) {
            InstanceDef def = registry.instance(id).orElseThrow();
            runs(t, snapshots.get(id)).forEach(r -> rows.add(new RunRow(id, def.name(), r)));
        }
        rows.sort(Comparator.comparing((RunRow r) -> runTime(r.run())).reversed());
        return rows;
    }

    public Overview overview(Access a) {
        TenantDef t = a.tenant();
        List<InstanceSummary> instances = t.instances().stream()
                .map(id -> summary(t, registry.instance(id).orElseThrow())).toList();
        List<RunRow> runs = runRows(t);
        Instant dayAgo = Instant.now().minus(Duration.ofDays(1));
        List<RunRow> lastDay = runs.stream().filter(r -> r.run().createdAt() != null
                && r.run().createdAt().toInstant().isAfter(dayAgo)).toList();
        int succeeded = (int) lastDay.stream().filter(r -> "succeeded".equals(r.run().status())).count();
        int failed = (int) lastDay.stream().filter(r -> "failed".equals(r.run().status())).count();
        int running = (int) runs.stream()
                .filter(r -> "running".equals(r.run().status()) || "accepted".equals(r.run().status())).count();
        List<WindowRow> activeWindows = new ArrayList<>();
        for (String id : t.instances()) {
            InstanceDef def = registry.instance(id).orElseThrow();
            SyncWindowReport w = windows(t, snapshots.get(id));
            if (w != null) {
                nonNull(w.windows()).stream().filter(x -> Boolean.TRUE.equals(x.active()))
                        .forEach(x -> activeWindows.add(new WindowRow(id, def.name(), x)));
            }
        }
        Attention attention = attention(a);
        Kpis kpis = new Kpis(
                (int) instances.stream().filter(i -> i.connection().state() == Connection.State.UP).count(),
                instances.size(), instances.stream().mapToInt(i -> zeroIfNull(i.projectsHealthy())).sum(),
                instances.stream().mapToInt(i -> zeroIfNull(i.projects())).sum(), lastDay.size(), succeeded, failed,
                succeeded + failed == 0 ? null : (double) succeeded / (succeeded + failed), running,
                instances.stream().mapToInt(i -> zeroIfNull(i.jobsFailing())).sum(),
                (int) attention.signals().stream().filter(x -> x.severity() == Severity.CRITICAL).count(),
                (int) attention.signals().stream().filter(x -> x.severity() == Severity.WARNING).count());
        List<String> runTimes = runs.stream().map(r -> r.run().createdAt()).filter(Objects::nonNull)
                .map(OffsetDateTime::toString).toList();
        return new Overview(ref(a), can(a), instances, kpis, attention.signals(), attention.providers(), runTimes,
                activeWindows);
    }

    /** What needs attention in the tenant: the signals of all its instances, worst first. */
    public Attention attention(Access a) {
        TenantDef t = a.tenant();
        List<Signal> all = new ArrayList<>();
        List<ProviderRow> providers = new ArrayList<>();
        for (String id : t.instances()) {
            InstanceDef def = registry.instance(id).orElseThrow();
            all.addAll(signals(t, def, snapshots.get(id)));
            signals.get(id).providers().stream().filter(p -> visibleProvider(t, p.provider()))
                    .forEach(p -> providers.add(new ProviderRow(id, p.provider(), p.ok(), p.error(),
                            p.checkedAt() == null ? null : p.checkedAt().toString())));
        }
        return new Attention(ref(a), all.stream().sorted(Signals.ORDER).toList(), providers);
    }

    /**
     * The instance's signals the tenant may see: those of its shown projects and stacks, and those about the instance
     * or its host only when it sees whole instances (as with alerts). Checks declared in labels can query anything in
     * Prometheus, so like the metrics projects declare, they are not shown to limited tenants.
     */
    List<Signal> signals(TenantDef t, InstanceDef def, InstanceSnapshot s) {
        List<Signal> all = signals.get(def.id()).signals();
        if (all.isEmpty()) {
            return all;
        }
        Set<String> projects = shownProjects(t, def, s).stream().map(p -> p.context() + "|" + p.name())
                .collect(Collectors.toSet());
        Set<String> stackNames = stacks(t, s).stream().map(StackService::stack).collect(Collectors.toSet());
        return all.stream().filter(x -> visibleProvider(t, x.provider())).filter(x -> {
            if (x.project() == null) {
                return !t.restricted();
            }
            return x.stack() ? stackNames.contains(x.project()) : projects.contains(x.context() + "|" + x.project());
        }).toList();
    }

    private static boolean visibleProvider(TenantDef t, String provider) {
        return !t.restricted() || !"checks".equals(provider);
    }

    public Runs runs(Access a) {
        TenantDef t = a.tenant();
        List<RunRow> rows = runRows(t);
        List<String> repos = rows.stream().map(r -> r.run().repository()).filter(Objects::nonNull).distinct()
                .sorted().toList();
        return new Runs(ref(a), rows, repos, instanceRefs(t));
    }

    private List<InstanceRef> instanceRefs(TenantDef t) {
        return t.instances().stream().map(id -> new InstanceRef(id, registry.instance(id).orElseThrow().name()))
                .toList();
    }

    public InstanceView instance(Access a, String instanceId) {
        TenantDef t = a.tenant();
        InstanceDef def = access.instance(instanceId);
        InstanceSnapshot s = snapshots.get(instanceId);
        return new InstanceView(ref(a), can(a), summary(t, def), narrowed(s.projects(), s.projects().data() == null ? null : shownProjects(t, def, s)),
                narrowed(s.stacks(), s.stacks().data() == null ? null : stacks(t, s)),
                narrowed(s.jobs(), s.jobs().data() == null ? null : jobs(t, s)),
                narrowed(s.syncWindows(), windows(t, s)), narrowed(s.runs(), s.runs().data() == null ? null : runs(t, s)),
                alerts(t, def, s), signals(t, def, s));
    }

    /** The instance's alerts the tenant may see; see {@link InstanceAlerts}. */
    InstanceAlerts alerts(TenantDef t, InstanceDef def, InstanceSnapshot s) {
        if (def.prometheus().isEmpty()) {
            return InstanceAlerts.NONE;
        }
        var state = alerts.get(def.id());
        Set<String> known = nonNull(s.projects().data()).stream().map(ProjectRow::name)
                .collect(Collectors.toSet());
        Set<String> visible = shownProjects(t, def, s).stream().map(ProjectRow::name)
                .collect(Collectors.toSet());
        List<Alert> host = t.restricted() ? List.of()
                : state.alerts().stream().filter(x -> x.project() == null || !known.contains(x.project())).toList();
        Map<String, List<Alert>> projects = new java.util.TreeMap<>();
        state.alerts().stream().filter(x -> x.project() != null && visible.contains(x.project()))
                .forEach(x -> projects.computeIfAbsent(x.project(), k -> new ArrayList<>()).add(x));
        return new InstanceAlerts(true, state.error(), host, projects);
    }

    /** A project, fetched live from doco-cd; falls back to the snapshot when that fails. 404 when not visible. */
    public ProjectView project(Access a, String instanceId, String name, String context) {
        TenantDef t = a.tenant();
        InstanceDef def = access.instance(instanceId);
        InstanceSnapshot s = snapshots.get(instanceId);
        String ctx = context == null || context.isBlank() ? def.contexts().getFirst() : context;
        ProjectRow cached = shownProjects(t, def, s).stream()
                .filter(p -> p.name().equals(name) && p.context().equals(ctx))
                .findFirst().orElse(null);
        ProjectRow row = cached;
        boolean live = false;
        String error = null;
        try {
            var containers = DocoCdClients.call(def.name(),
                    () -> clients.read(instanceId).project(name, ctx).content());
            ComposeProject project = new ComposeProject(name, name,
                    cached == null ? null : cached.status(), cached == null ? null : cached.configFiles(),
                    cached == null ? null : cached.reason());
            row = monitor.row(def, ctx, project, containers == null ? List.of() : containers, s.jobs().data());
            live = true;
        } catch (DocoCdException e) {
            error = e.status() == 404 ? "doco-cd does not know this project (anymore)" : e.getMessage();
        }
        if (row == null || !covers(t, row) || !shown(def, row)) {
            throw new NotFoundException();
        }
        String repo = row.repository();
        List<RunRow> runs = repo == null ? List.of()
                : runs(t, s).stream()
                        .filter(r -> r.repository() != null
                                && RepoUrls.normalize(r.repository()).equals(RepoUrls.normalize(repo)))
                        .map(r -> new RunRow(instanceId, def.name(), r)).limit(20).toList();
        InstanceAlerts all = alerts(t, def, s);
        return new ProjectView(ref(a), can(a), new InstanceRef(def.id(), def.name()), row, live, error, runs,
                logsAvailable(def, ctx),
                new ProjectAlerts(all.configured(), all.error(), all.projects().getOrDefault(name, List.of())),
                registry.repositoryNamed(row.repository()).flatMap(RepoDef::issues).isPresent(),
                metricsInfo(t, def, row), signals(t, def, s).stream()
                        .filter(x -> !x.stack() && name.equals(x.project()) && ctx.equals(x.context())).toList());
    }

    // ---- metrics from the instance's Prometheus connection ----

    /** What metrics the project page offers; see {@link ProjectMetricsInfo}. */
    ProjectMetricsInfo metricsInfo(TenantDef t, InstanceDef def, ProjectRow row) {
        if (def.prometheus().isEmpty()) {
            return ProjectMetricsInfo.NONE;
        }
        return new ProjectMetricsInfo(def.contexts().getFirst().equals(row.context()),
                customMetrics(t, row).stream().map(CustomMetric::id).toList());
    }

    /** The metrics the project declares in its labels; none for limited tenants (by repositories or labels). */
    private List<CustomMetric> customMetrics(TenantDef t, ProjectRow row) {
        if (t.restricted()) {
            return List.of();
        }
        return CustomMetrics.parse(row.containers().stream()
                .map(c -> new CustomMetrics.ServiceLabels(c.service() == null ? c.name() : c.service(), c.labels()))
                .toList(), registry::masked);
    }

    static PrometheusMetrics.Range metricsRange(String range) {
        String r = range == null || range.isBlank() ? "6h" : range;
        PrometheusMetrics.Range result = PrometheusMetrics.RANGES.get(r);
        if (result == null) {
            throw new BadRequestException("Unknown range " + range + "; one of " + PrometheusMetrics.RANGES.keySet());
        }
        return result;
    }

    /** A project's container charts and the charts it declares; 404 when the tenant cannot see it or it has none. */
    public PrometheusMetrics.Charts projectMetrics(Access a, String instanceId, String project, String context,
            String range) {
        TenantDef t = a.tenant();
        InstanceDef def = access.instance(instanceId);
        String ctx = context == null || context.isBlank() ? def.contexts().getFirst() : context;
        ProjectRow row = shownProjects(t, def, snapshots.get(instanceId)).stream()
                .filter(p -> p.name().equals(project) && p.context().equals(ctx)).findFirst()
                .orElseThrow(NotFoundException::new);
        ProjectMetricsInfo info = metricsInfo(t, def, row);
        if (!info.containers() && info.custom().isEmpty()) {
            throw new NotFoundException();
        }
        PrometheusMetrics.Range r = metricsRange(range);
        List<ChartSpec> specs = new ArrayList<>();
        if (info.containers()) {
            specs.addAll(PrometheusMetrics.containerCharts(def.prometheus().get(), project, r.rateWindow()));
        }
        customMetrics(t, row).forEach(m -> specs.add(PrometheusMetrics.customChart(m, r.rateWindow())));
        return prometheus.charts(def, specs, r, Instant.now());
    }

    /** The Docker host's charts, uptime and filesystems; 404 for limited tenants (by repositories or labels). */
    public HostMetrics hostMetrics(Access a, String instanceId, String range) {
        InstanceDef def = access.instance(instanceId);
        if (def.prometheus().isEmpty() || a.tenant().restricted()) {
            throw new NotFoundException();
        }
        PrometheusMetrics.Range r = metricsRange(range);
        Instant now = Instant.now();
        return new HostMetrics(prometheus.charts(def, PrometheusMetrics.hostCharts(def.prometheus().get(),
                r.rateWindow()), r, now), prometheus.hostNow(def, now));
    }

    /** Current CPU and memory of the tenant's projects in the instance's first context. */
    public Resources resources(Access a, String instanceId) {
        InstanceDef def = access.instance(instanceId);
        String ctx = def.contexts().getFirst();
        if (def.prometheus().isEmpty()) {
            return new Resources(ctx, Map.of(), null, null);
        }
        var usage = prometheus.usage(def, visibleProjects(a.tenant(), def, ctx), Instant.now());
        return new Resources(ctx, usage.projects(), total(usage.projects().values()), usage.error());
    }

    /** The sum of the projects' usage; a part none of them reports stays null. */
    static PrometheusMetrics.Usage total(Collection<PrometheusMetrics.Usage> usages) {
        if (usages.isEmpty()) {
            return null;
        }
        Double cpu = usages.stream().map(PrometheusMetrics.Usage::cpu).filter(Objects::nonNull)
                .reduce(Double::sum).orElse(null);
        Double memory = usages.stream().map(PrometheusMetrics.Usage::memory).filter(Objects::nonNull)
                .reduce(Double::sum).orElse(null);
        return new PrometheusMetrics.Usage(cpu, memory);
    }

    /** Names of the projects the dashboard shows the tenant in the given context of the instance. */
    private Set<String> visibleProjects(TenantDef t, InstanceDef def, String ctx) {
        return shownProjects(t, def, snapshots.get(def.id())).stream().filter(p -> p.context().equals(ctx))
                .map(ProjectRow::name).collect(Collectors.toSet());
    }

    /** Names of the projects in the given context of the instance that the dashboard does not show (hidden). */
    private Set<String> hiddenProjects(InstanceDef def, String ctx) {
        return nonNull(snapshots.get(def.id()).projects().data()).stream()
                .filter(p -> p.context().equals(ctx) && !shown(def, p)).map(ProjectRow::name)
                .collect(Collectors.toSet());
    }

    /**
     * CPU and memory per project and the network of the instance's containers over time. A tenant limited to
     * repositories gets its projects only; others all containers of Compose projects except the hidden ones.
     */
    public PrometheusMetrics.Charts containerMetrics(Access a, String instanceId, String range) {
        InstanceDef def = access.instance(instanceId);
        if (def.prometheus().isEmpty()) {
            throw new NotFoundException();
        }
        PrometheusMetrics.Range r = metricsRange(range);
        String ctx = def.contexts().getFirst();
        Set<String> projects = a.tenant().restricted() ? visibleProjects(a.tenant(), def, ctx) : null;
        if (projects != null && projects.isEmpty()) {
            return prometheus.charts(def, List.of(), r, Instant.now());
        }
        Set<String> hidden = projects == null ? hiddenProjects(def, ctx) : Set.of();
        return prometheus.charts(def, PrometheusMetrics.instanceCharts(def.prometheus().get(), projects, hidden,
                r.rateWindow()), r, Instant.now());
    }

    // ---- logs of a project (VictoriaLogs) ----

    /** Time ranges of the log view. */
    static final Map<String, Duration> LOG_RANGES = Map.of("15m", Duration.ofMinutes(15), "1h",
            Duration.ofHours(1), "6h", Duration.ofHours(6), "24h", Duration.ofHours(24), "7d", Duration.ofDays(7),
            "14d", Duration.ofDays(14));
    private static final int LOG_LIMIT_MAX = 2000;

    /** The log store holds the host of the instance's default context only. */
    static boolean logsAvailable(InstanceDef def, String context) {
        return def.logs().isPresent() && def.contexts().getFirst().equals(context);
    }

    /** A project's log filter, after checking that the tenant sees the project and that it has logs (404). */
    public LogScope logScope(Access a, String instanceId, String project, String context, String service,
            List<String> levels, String text) {
        InstanceDef def = access.instance(instanceId);
        String ctx = context == null || context.isBlank() ? def.contexts().getFirst() : context;
        boolean visible = shownProjects(a.tenant(), def, snapshots.get(instanceId)).stream()
                .anyMatch(p -> p.name().equals(project) && p.context().equals(ctx));
        if (!visible || !logsAvailable(def, ctx)) {
            throw new NotFoundException();
        }
        List<String> lv = levels == null ? List.of()
                : levels.stream().filter(l -> l != null && !l.isBlank()).distinct().toList();
        lv.stream().filter(l -> !LogsClient.LEVELS.contains(l)).findFirst().ifPresent(l -> {
            throw new BadRequestException("Unknown level " + l + "; one of " + LogsClient.LEVELS);
        });
        if (text != null && text.length() > 200) {
            throw new BadRequestException("The search text is limited to 200 characters");
        }
        return new LogScope(def, new LogFilter(def.logs().get().host(), project, service, lv, text));
    }

    public record LogScope(InstanceDef instance, LogFilter filter) {
    }

    /** Lines of the time window range (15m, 1h, 6h, 24h, 7d, 14d; default 1h) that ends at end (default now). */
    public LogPage logs(LogScope scope, String range, String end, Integer limit) {
        Duration d = LOG_RANGES.get(range == null || range.isBlank() ? "1h" : range);
        if (d == null) {
            throw new BadRequestException("Unknown range " + range + "; one of " + LOG_RANGES.keySet());
        }
        Instant to;
        try {
            to = end == null || end.isBlank() ? Instant.now() : OffsetDateTime.parse(end).toInstant();
        } catch (java.time.format.DateTimeParseException e) {
            throw new BadRequestException("end must be an ISO date-time, e.g. 2026-12-02T10:00:00Z");
        }
        int n = limit == null ? 500 : Math.clamp(limit, 1, LOG_LIMIT_MAX);
        Instant from = to.minus(d);
        var result = logs.query(scope.instance(), scope.filter(), from, to, n);
        return new LogPage(LogsClient.windowQuery(scope.filter(), from, to, n), from.toString(), to.toString(),
                result.lines(), result.truncated(), result.error());
    }

    /** Bucket size of the histogram per range: about 30 columns each. */
    private static final Map<String, Duration> HISTOGRAM_STEPS = Map.of("15m", Duration.ofSeconds(30), "1h",
            Duration.ofMinutes(2), "6h", Duration.ofMinutes(10), "24h", Duration.ofHours(1), "7d", Duration.ofHours(6),
            "14d", Duration.ofHours(12));

    /** Lines per level of the time window range (default 1h) ending now, with the project's deploys in it. */
    public LogHistogram logHistogram(Access a, LogScope scope, String range) {
        String r = range == null || range.isBlank() ? "1h" : range;
        Duration d = LOG_RANGES.get(r);
        if (d == null) {
            throw new BadRequestException("Unknown range " + range + "; one of " + LOG_RANGES.keySet());
        }
        Duration step = HISTOGRAM_STEPS.get(r);
        Instant to = Instant.now();
        Instant from = to.minus(d);
        var counts = logs.hits(scope.instance(), scope.filter(), from, to, step);
        Instant start = counts.buckets().isEmpty() ? from : counts.buckets().getFirst();
        List<Deploy> deploys = deploys(a.tenant(), scope.instance().id(), scope.filter().project(), start, to);
        return new LogHistogram(start.toString(), to.toString(), step.toString(),
                counts.buckets().stream().map(Instant::toString).toList(), counts.levels(), deploys,
                LogsClient.logsql(scope.filter()), counts.error());
    }

    /** Run triggers that do not deploy: scheduled job runs and Git mirror compaction. */
    static final Set<String> NOT_DEPLOYS = Set.of("scheduled_job", "mirror_compaction");

    /**
     * Deploys of a project between from and to, oldest first: doco-cd's runs that deployed it (doco-cd keeps them in
     * memory only), and the deployment timestamp of its containers when no run covers it.
     */
    List<Deploy> deploys(TenantDef t, String instanceId, String project, Instant from, Instant to) {
        InstanceSnapshot s = snapshots.get(instanceId);
        ProjectRow row = projects(t, s).stream().filter(p -> p.name().equals(project)).findFirst().orElse(null);
        if (row == null) {
            return List.of();
        }
        List<Deploy> result = new ArrayList<>();
        String repo = row.repository();
        if (repo != null) {
            for (Run run : runs(t, s)) {
                if (NOT_DEPLOYS.contains(run.trigger()) || run.repository() == null || !RepoUrls.normalize(run.repository()).equals(RepoUrls.normalize(repo))
                        || run.deployments() != null && !run.deployments().isEmpty()
                                && run.deployments().stream().noneMatch(x -> project.equals(x.stack()))) {
                    continue;
                }
                OffsetDateTime at = run.startedAt() != null ? run.startedAt() : run.createdAt();
                if (at != null && !at.toInstant().isBefore(from) && at.toInstant().isBefore(to)) {
                    result.add(new Deploy(at.toInstant().toString(), run.status(), run.revision(), run.trigger(),
                            "run"));
                }
            }
        }
        Instant labelled = parseInstant(row.deployedAt());
        if (labelled != null && !labelled.isBefore(from) && labelled.isBefore(to)
                && result.stream().noneMatch(x -> Duration.between(Instant.parse(x.at()), labelled).abs()
                        .compareTo(Duration.ofMinutes(5)) <= 0)) {
            result.add(new Deploy(labelled.toString(), "succeeded", row.revision(), null, "label"));
        }
        result.sort(Comparator.comparing(Deploy::at));
        return result;
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** A Swarm stack, fetched live; 404 when not visible. */
    public StackView stack(Access a, String instanceId, String name, String context) {
        TenantDef t = a.tenant();
        InstanceDef def = access.instance(instanceId);
        InstanceSnapshot s = snapshots.get(instanceId);
        String ctx = context == null || context.isBlank() ? def.contexts().getFirst() : context;
        List<StackService> services = stacks(t, s).stream().filter(x -> name.equals(x.stack())).toList();
        boolean live = false;
        String error = null;
        try {
            var raw = DocoCdClients.call(def.name(), () -> clients.read(instanceId).stack(name, ctx).content());
            services = covered(t, nonNull(raw).stream().map(x -> monitor.service(def, name, x, ctx)).toList());
            live = true;
        } catch (DocoCdException e) {
            error = e.getMessage();
        }
        if (services.isEmpty()) {
            throw new NotFoundException();
        }
        return new StackView(ref(a), can(a), new InstanceRef(def.id(), def.name()), name, services, live, error);
    }

    public Repos repos(Access a) {
        TenantDef t = a.tenant();
        List<RepoView> views = repositories(t).stream().map(r -> repoView(t, r)).toList();
        // a tenant limited by labels only may look at its projects' repositories, not deploy them
        Can can = t.repositoryActions() ? can(a) : new Can(false, false);
        return new Repos(ref(a), can, views);
    }

    RepoView repoView(TenantDef t, RepoDef repo) {
        RepoStatus status = git.status(repo.id());
        List<DeployTarget> targets = new ArrayList<>();
        for (String id : registry.deployTargets(t, repo)) {
            InstanceDef def = registry.instance(id).orElseThrow();
            InstanceSnapshot s = snapshots.get(id);
            Run last = nonNull(s.runs().data()).stream()
                    .filter(r -> r.repository() != null && RepoUrls.normalize(r.repository()).equals(repo.repoName()))
                    .max(Comparator.comparing(TenantViews::runTime)).orElse(null);
            Set<String> revisions = new LinkedHashSet<>();
            nonNull(s.projects().data()).stream()
                    .filter(p -> p.repository() != null && RepoUrls.normalize(p.repository()).equals(repo.repoName()))
                    .map(ProjectRow::revision).filter(Objects::nonNull).forEach(revisions::add);
            nonNull(s.stacks().data()).stream()
                    .filter(x -> repo.repoName().equals(
                            RepoUrls.normalize(x.labels().get(InstanceMonitor.LABEL_REPOSITORY))))
                    .map(x -> x.labels().get(InstanceMonitor.LABEL_REVISION)).filter(Objects::nonNull)
                    .forEach(revisions::add);
            Boolean drift = status.sha() == null || revisions.isEmpty() ? null
                    : revisions.stream().anyMatch(r -> !r.equalsIgnoreCase(status.sha()));
            List<String> blocking = new ArrayList<>();
            SyncWindowReport w = s.syncWindows().data();
            if (w != null) {
                nonNull(w.windows()).stream()
                        .filter(x -> Boolean.TRUE.equals(x.active()) && "deny".equalsIgnoreCase(x.kind())
                                && (x.repositories() == null || x.repositories().isEmpty()
                                        || x.repositories().stream()
                                                .anyMatch(n -> RepoUrls.normalize(n).equals(repo.repoName()))))
                        .forEach(x -> blocking.add(x.name()));
            }
            targets.add(new DeployTarget(id, def.name(), last, List.copyOf(revisions), drift,
                    blocking.isEmpty() ? null : blocking));
        }
        return new RepoView(repo.id(), repo.name(), repo.displayUrl(), repo.repoName(), repo.reference().orElse(null),
                status, targets);
    }

    public Connections connections(Access a) {
        TenantDef t = a.tenant();
        List<ConnectionRow> instances = t.instances().stream().map(id -> {
            InstanceDef def = registry.instance(id).orElseThrow();
            return new ConnectionRow(id, def.name(), def.url().toString(), snapshots.get(id).connection(),
                    def.prometheus().map(p -> {
                        var state = alerts.get(id);
                        return new AlertSource(p.url().toString(), state.checkedAt() == null ? null : state.error() == null,
                                state.error(), state.checkedAt() == null ? null : state.checkedAt().toString());
                    }).orElse(null));
        }).toList();
        List<RepoView> repos = repositories(t).stream().map(r -> repoView(t, r)).toList();
        return new Connections(ref(a), can(a), instances, repos);
    }

    public Metrics metrics(Access a, String instanceId, String range) {
        TenantDef t = a.tenant();
        InstanceDef def = access.instance(instanceId);
        Duration d = switch (range == null ? "24h" : range) {
            case "1h" -> Duration.ofHours(1);
            case "6h" -> Duration.ofHours(6);
            default -> Duration.ofHours(24);
        };
        Predicate<String> filter = t.labelScoped() ? scope(t, snapshots.get(instanceId))::coversRepository
                : t::coversRepository;
        return new Metrics(ref(a), new InstanceRef(def.id(), def.name()), range == null ? "24h" : range,
                metrics.view(instanceId, d, 48, filter, Instant.now()));
    }

    /** Instance ids and repository ids a tenant's live events are about. */
    public boolean concerns(TenantDef t, String type, String id) {
        return switch (type) {
            case "repository" -> repositories(t).stream().anyMatch(r -> r.id().equals(id));
            default -> t.instances().contains(id);
        };
    }

    static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }

    @SuppressWarnings("unused")
    private static <K, V> Map<K, V> nonNull(Map<K, V> map) {
        return map == null ? Map.of() : map;
    }
}
