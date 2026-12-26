package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotations;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdApi;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ComposeContainer;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ComposeProject;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;
import io.github.stefanrichterhuber.dococd.dashboard.git.DeployConfigs;
import io.github.stefanrichterhuber.dococd.dashboard.metrics.MetricsScraper;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signals;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection.State;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;

/**
 * Polls every doco-cd instance in the background (dashboard.refresh-interval) and keeps the result in the
 * {@link SnapshotStore}. Pages and health checks only read snapshots, so they never wait for doco-cd.
 */
@Singleton
public class InstanceMonitor {

    private static final Logger LOG = Logger.getLogger(InstanceMonitor.class);

    /** Labels doco-cd sets on the containers and services it deploys. */
    public static final String LABEL_REPOSITORY = "cd.doco.source.name";
    public static final String LABEL_REVISION = "cd.doco.deployment.target.sha";
    public static final String LABEL_REFERENCE = "cd.doco.deployment.target.ref";
    public static final String LABEL_DEPLOYMENT = "cd.doco.deployment.name";
    public static final String LABEL_TIMESTAMP = "cd.doco.deployment.timestamp";
    /** Set on containers of doco-cd scheduled jobs. */
    public static final String LABEL_JOB = "cd.doco.job.enabled";

    private static final int RUN_LIMIT = 200;
    /**
     * With swarm: auto, how long an instance that answered "not a Swarm manager" is not asked for stacks again. Every
     * such question is an error line in doco-cd's log.
     */
    static final Duration SWARM_RECHECK = Duration.ofHours(1);

    private final Registry registry;
    private final DocoCdClients clients;
    private final SnapshotStore store;
    private final MetricsScraper metrics;
    private final Annotations annotations;
    private final AlertsMonitor alerts;
    private final Signals signals;
    private final DeployConfigs deployConfigs;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** Instance id to the time its stacks are asked for again (swarm: auto, after a "not a Swarm manager" answer). */
    private final Map<String, Instant> noSwarmUntil = new ConcurrentHashMap<>();

    @Inject
    public InstanceMonitor(Registry registry, DocoCdClients clients, SnapshotStore store, MetricsScraper metrics,
            Annotations annotations, AlertsMonitor alerts, Signals signals, DeployConfigs deployConfigs) {
        this.deployConfigs = deployConfigs;
        this.alerts = alerts;
        this.signals = signals;
        this.registry = registry;
        this.clients = clients;
        this.store = store;
        this.metrics = metrics;
        this.annotations = annotations;
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    @Scheduled(identity = "instance-monitor", every = "${dashboard.refresh-interval}", delayed = "1s",
            concurrentExecution = ConcurrentExecution.SKIP)
    public void refreshAll() {
        List<Future<?>> running = new ArrayList<>();
        for (InstanceDef def : registry.instances()) {
            running.add(executor.submit(() -> refreshSafely(def)));
        }
        for (Future<?> f : running) {
            try {
                f.get();
            } catch (Exception e) {
                LOG.debugf(e, "refresh failed");
            }
        }
    }

    /** Refreshes one instance soon, without waiting, e.g. after an action changed it. */
    public void refreshSoon(String instanceId) {
        registry.instance(instanceId).ifPresent(def -> executor.submit(() -> refreshSafely(def)));
    }

    /**
     * Like {@link #refresh}, but an unexpected failure (for example an unreadable trust store) marks the instance DOWN
     * with the reason instead of leaving it unchecked. Logged once per distinct reason.
     */
    private void refreshSafely(InstanceDef def) {
        try {
            refresh(def);
        } catch (RuntimeException e) {
            InstanceSnapshot previous = store.get(def.id());
            String message = def.name() + " cannot be checked: " + DocoCdClients.rootMessage(e);
            if (message.equals(previous.connection().message())) {
                LOG.debugf(e, "Refreshing %s failed", def.id());
            } else {
                LOG.warnf(e, "Refreshing %s failed", def.id());
            }
            Instant now = Instant.now();
            Connection down = new Connection(State.DOWN, message, null, now, previous.connection().lastSuccess(),
                    previous.connection().version(), null, null);
            store.put(new InstanceSnapshot(def.id(), now, down, previous.swarm(), previous.runs(), previous.projects(),
                    previous.stacks(), previous.jobs(), previous.syncWindows()));
        }
        try {
            signals.refresh(def, store.get(def.id()));
        } catch (RuntimeException e) {
            LOG.debugf(e, "Signals of %s failed", def.id());
        }
    }

    /** Fetches everything of one instance and stores the new snapshot. */
    public InstanceSnapshot refresh(InstanceDef def) {
        InstanceSnapshot previous = store.get(def.id());
        DocoCdApi api = clients.read(def);
        Instant now = Instant.now();

        // Health needs no key; it tells whether doco-cd answers at all.
        long start = System.nanoTime();
        String healthError = null;
        try {
            DocoCdClients.call(def.name(), api::health);
        } catch (DocoCdException e) {
            healthError = e.unreachable() ? e.getMessage() : "unhealthy: " + e.upstreamMessage();
        }
        long latency = Duration.ofNanos(System.nanoTime() - start).toMillis();

        Optional<String> metricsError = def.metricsUrl().isPresent() ? metrics.scrape(def) : Optional.empty();
        alerts.refresh(def);
        String version = metrics.store().version(def.id()).orElse(previous.connection().version());

        if (healthError != null && previous.fetchedAt() == null) {
            Connection down = new Connection(State.DOWN, healthError, latency, now, null, version,
                    def.metricsUrl().isPresent() ? metricsError.isEmpty() : null, metricsError.orElse(null));
            InstanceSnapshot snapshot = new InstanceSnapshot(def.id(), now, down, previous.swarm(), previous.runs(),
                    previous.projects(), previous.stacks(), previous.jobs(), previous.syncWindows());
            store.put(snapshot);
            return snapshot;
        }

        Future<Section<List<Run>>> runs = executor.submit(() -> section(def, "runs:read", previous.runs().data(),
                () -> nonNull(api.runs(RUN_LIMIT, null, null).content())));
        Future<Section<List<ProjectRow>>> projects = executor
                .submit(() -> projects(def, api, previous.projects().data()));
        Future<Section<List<ScheduledJob>>> jobs = executor.submit(() -> jobs(def, api, previous.jobs().data()));
        Future<Section<SyncWindowReport>> windows = executor
                .submit(() -> section(def, "sync_windows:read", previous.syncWindows().data(),
                        () -> api.syncWindows(null, null, def.contexts().getFirst(), null).content()));
        StacksResult stacks = stacks(def, api, previous);

        // Annotations need the jobs (next run of a job container), which are fetched in parallel with the projects
        Section<List<ScheduledJob>> jobSection = join(jobs);
        Section<List<ProjectRow>> projectSection = annotated(def, join(projects), jobSection.data());
        InstanceSnapshot snapshot = new InstanceSnapshot(def.id(), now, null, stacks.swarm(), join(runs),
                projectSection, stacks.section(), jobSection, join(windows));
        Connection connection = connection(snapshot, healthError, latency, now, previous, version, def,
                metricsError);
        snapshot = new InstanceSnapshot(def.id(), now, connection, snapshot.swarm(), snapshot.runs(),
                snapshot.projects(), snapshot.stacks(), snapshot.jobs(), snapshot.syncWindows());
        store.put(snapshot);
        return snapshot;
    }

    private static Connection connection(InstanceSnapshot s, String healthError, long latency, Instant now,
            InstanceSnapshot previous, String version, InstanceDef def, Optional<String> metricsError) {
        Boolean metricsUp = def.metricsUrl().isPresent() ? metricsError.isEmpty() : null;
        List<Section<?>> sections = List.of(s.runs(), s.projects(), s.stacks(), s.jobs(), s.syncWindows());
        if (healthError != null) {
            return new Connection(State.DOWN, healthError, latency, now, previous.connection().lastSuccess(),
                    version, metricsUp, metricsError.orElse(null));
        }
        if (sections.stream().anyMatch(x -> Integer.valueOf(401).equals(x.status()))) {
            return new Connection(State.DOWN, "doco-cd rejected the API key (check API_KEYS of the instance)",
                    latency, now, previous.connection().lastSuccess(), version, metricsUp, metricsError.orElse(null));
        }
        List<String> problems = sections.stream().filter(x -> !x.ok() && x.status() != null).map(Section::error)
                .distinct().toList();
        if (!problems.isEmpty()) {
            return new Connection(State.DEGRADED, String.join("; ", problems), latency, now, now, version, metricsUp,
                    metricsError.orElse(null));
        }
        return new Connection(State.UP, "healthy", latency, now, now, version, metricsUp, metricsError.orElse(null));
    }

    private <T> Section<T> section(InstanceDef def, String permission, T previous, Supplier<T> call) {
        try {
            return Section.ok(DocoCdClients.call(def.name(), call));
        } catch (DocoCdException e) {
            LOG.debugf("%s: %s failed: %s", def.id(), permission, e.getMessage());
            return Section.failed(e, permission, previous);
        }
    }

    private Section<List<ProjectRow>> projects(InstanceDef def, DocoCdApi api, List<ProjectRow> previous) {
        return section(def, "projects:inspect", previous, () -> {
            List<ProjectRow> rows = new ArrayList<>();
            for (String context : def.contexts()) {
                List<ComposeProject> list;
                try {
                    list = DocoCdClients.call(def.name(), () -> nonNull(api.projects(context, true).content()));
                } catch (DocoCdException e) {
                    if (e.status() == 404) {
                        continue; // doco-cd answers 404 when there are no projects
                    }
                    throw e;
                }
                List<Future<List<ComposeContainer>>> containers = new ArrayList<>();
                for (ComposeProject p : list) {
                    containers.add(executor.submit(() -> containers(def, api, p.name(), context)));
                }
                for (int i = 0; i < list.size(); i++) {
                    rows.add(plainRow(context, list.get(i), join(containers.get(i))));
                }
            }
            rows.sort(Comparator.comparing(ProjectRow::name).thenComparing(ProjectRow::context));
            return rows;
        });
    }

    private static List<ComposeContainer> containers(InstanceDef def, DocoCdApi api, String project,
            String context) {
        try {
            return DocoCdClients.call(def.name(), () -> nonNull(api.project(project, context).content()));
        } catch (DocoCdException e) {
            if (e.status() == 404) {
                return List.of(); // project without containers
            }
            throw e;
        }
    }

    private Section<List<ProjectRow>> annotated(InstanceDef def, Section<List<ProjectRow>> section,
            List<ScheduledJob> jobs) {
        if (section.data() == null) {
            return section;
        }
        List<ProjectRow> rows = section.data().stream()
                .map(r -> annotations.annotate(def, retirement(def, r), jobs)).toList();
        return new Section<>(rows, section.error(), section.status(), section.permission());
    }

    /**
     * A project row from the project and its containers, with annotations (jobs: the instance's scheduled jobs, for
     * the schedule of job containers; may be null). Masked labels keep their name but not their value.
     */
    public ProjectRow row(InstanceDef def, String context, ComposeProject p, List<ComposeContainer> containers,
            List<ScheduledJob> jobs) {
        return annotations.annotate(def, retirement(def, plainRow(context, p, containers)), jobs);
    }

    private ProjectRow retirement(InstanceDef def, ProjectRow row) {
        DeployConfigs.Projects declared = row.repository() == null ? null
                : registry.repositoryNamed(row.repository()).map(r -> deployConfigs.get(r.id())).orElse(null);
        return Retirement.apply(row, def.retired(), declared);
    }

    private ProjectRow plainRow(String context, ComposeProject p, List<ComposeContainer> containers) {
        Map<String, String> doco = containers.stream().map(ComposeContainer::labels).filter(l -> l != null)
                .filter(l -> l.containsKey(LABEL_REPOSITORY)).findFirst().orElse(Map.of());
        List<ContainerRow> rows = containers.stream()
                .sorted(Comparator.comparing(c -> c.service() == null ? "" : c.service()))
                .map(c -> new ContainerRow(c.id(), c.name(), c.service(), c.image(), c.state(), c.status(),
                        c.health() == null || c.health().isBlank() ? null : c.health(), c.exitCode(), c.networks(),
                        mask(c.labels()), c.labels() != null && "true".equalsIgnoreCase(c.labels().get(LABEL_JOB)),
                        PortBinding.published(c.publishers()), List.of()))
                .toList();
        return ProjectRow.of(context, p.name(), p.status(), p.configFiles(),
                p.reason() == null || p.reason().isBlank() ? null : p.reason(), doco.get(LABEL_REPOSITORY),
                doco.get(LABEL_REVISION), doco.get(LABEL_REFERENCE), doco.get(LABEL_DEPLOYMENT),
                doco.get(LABEL_TIMESTAMP), rows);
    }

    public Map<String, String> mask(Map<String, String> labels) {
        if (labels == null) {
            return Map.of();
        }
        Map<String, String> masked = new LinkedHashMap<>();
        labels.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> masked.put(e.getKey(), registry.masked(e.getKey()) ? "••••••" : e.getValue()));
        return masked;
    }

    private Section<List<ScheduledJob>> jobs(InstanceDef def, DocoCdApi api, List<ScheduledJob> previous) {
        return section(def, "jobs:read", previous, () -> {
            List<ScheduledJob> all = new ArrayList<>();
            for (String context : def.contexts()) {
                all.addAll(nonNull(api.jobs(context, null).content()));
            }
            all.sort(Comparator.comparing((ScheduledJob j) -> j.stack() == null ? "" : j.stack())
                    .thenComparing(j -> j.name() == null ? "" : j.name()));
            return all;
        });
    }

    private record StacksResult(boolean swarm, Section<List<StackService>> section) {
    }

    private StacksResult stacks(InstanceDef def, DocoCdApi api, InstanceSnapshot previous) {
        if (def.swarm() == SwarmMode.FALSE) {
            return new StacksResult(false, Section.notApplicable("not a Swarm instance"));
        }
        Instant until = noSwarmUntil.get(def.id());
        if (def.swarm() == SwarmMode.AUTO && until != null && Instant.now().isBefore(until)) {
            return new StacksResult(false, Section.notApplicable("not a Swarm instance"));
        }
        try {
            List<StackService> services = new ArrayList<>();
            for (String context : def.contexts()) {
                var byStack = DocoCdClients.call(def.name(), () -> api.stacks(context).content());
                if (byStack != null) {
                    byStack.forEach((stack, list) -> list.forEach(s -> services.add(service(def, stack, s, context))));
                }
            }
            services.sort(Comparator.comparing((StackService s) -> s.stack()).thenComparing(s -> s.name()));
            noSwarmUntil.remove(def.id());
            return new StacksResult(true, Section.ok(services));
        } catch (DocoCdException e) {
            boolean noSwarm = e.status() == 500 && e.upstreamMessage() != null
                    && e.upstreamMessage().toLowerCase().contains("swarm");
            if (noSwarm && def.swarm() == SwarmMode.AUTO) {
                if (noSwarmUntil.put(def.id(), Instant.now().plus(SWARM_RECHECK)) == null) {
                    LOG.infof("%s is not a Swarm manager; asking for its stacks again every %s (set swarm: false to "
                            + "never ask)", def.name(), SWARM_RECHECK);
                }
                return new StacksResult(false, Section.notApplicable("not a Swarm instance"));
            }
            if (e.status() == 404) {
                return new StacksResult(true, Section.ok(List.of()));
            }
            return new StacksResult(def.swarm() == SwarmMode.TRUE || previous.swarm(),
                    Section.failed(e, "stacks:inspect", previous.stacks().data()));
        }
    }

    /** A Swarm service as the browser gets it: labels masked, annotations added. */
    public StackService service(InstanceDef def, String stack, tools.jackson.databind.JsonNode raw, String context) {
        StackService s = StackService.from(stack, raw);
        return s.with(mask(s.labels()), annotations.annotate(def, s, context).annotations());
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> T join(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw new IllegalStateException(e.getCause());
        }
    }
}
