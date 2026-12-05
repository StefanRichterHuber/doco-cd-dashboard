package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.TenantDef;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTemplates;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.SnapshotStore;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.security.AuditLog;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.ActionService;
import io.github.stefanrichterhuber.dococd.dashboard.web.IssueService;
import io.github.stefanrichterhuber.dococd.dashboard.web.IssueService.ReactionOutcome;
import io.github.stefanrichterhuber.dococd.dashboard.web.TenantViews;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;

/**
 * Reactions to the alerts Alertmanager sends: what a project declares in its service labels, done as user
 * alertmanager through the same paths as a user's actions (audited, limited by doco-cd's API key). Guardrails: off
 * unless enabled and allowed per tenant, a cooldown per service and reaction, a limit per hour, and a dry run.
 */
@Startup
@Singleton
public class Reactions {

    private static final Logger LOG = Logger.getLogger(Reactions.class);
    public static final String USER = "alertmanager";

    /** What happened to one reaction of one alert (or to the alert, when reaction is null). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Result(String alert, String instance, String project, String service, String reaction,
            String outcome, String detail) {
    }

    private final DashboardConfig.Reactions config;
    private final Registry registry;
    private final SnapshotStore snapshots;
    private final ActionService actions;
    private final IssueService issues;
    private final IssueTemplates templates;
    private final AuditLog audit;
    private final byte[] token;
    private final Map<String, Instant> lastRun = new ConcurrentHashMap<>();
    private final Deque<Instant> recent = new ArrayDeque<>();

    @Inject
    public Reactions(DashboardConfig config, Registry registry, SnapshotStore snapshots, ActionService actions,
            IssueService issues, IssueTemplates templates, AuditLog audit) {
        this.config = config.reactions();
        this.registry = registry;
        this.snapshots = snapshots;
        this.actions = actions;
        this.issues = issues;
        this.templates = templates;
        this.audit = audit;
        String secret = secret(this.config);
        if (this.config.enabled() && secret == null) {
            throw new ConfigurationException("dashboard.reactions.enabled needs dashboard.reactions.token or "
                    + "token-file: the bearer token Alertmanager sends");
        }
        this.token = secret == null ? null : secret.getBytes(StandardCharsets.UTF_8);
        if (this.config.enabled()) {
            LOG.infof("Reactions to alerts are on%s for tenants %s", this.config.dryRun() ? " (dry run)" : "",
                    registry.tenants().stream().filter(TenantDef::reactions).map(TenantDef::id).toList());
        }
    }

    private static String secret(DashboardConfig.Reactions c) {
        if (c.token().isPresent() && c.tokenFile().isPresent()) {
            throw new ConfigurationException("dashboard.reactions.token and token-file are mutually exclusive");
        }
        try {
            String s = c.tokenFile().isPresent() ? Files.readString(c.tokenFile().get()).strip()
                    : c.token().map(String::strip).orElse(null);
            return s == null || s.isEmpty() ? null : s;
        } catch (IOException e) {
            throw new ConfigurationException("dashboard.reactions.token-file is not readable: " + c.tokenFile().get());
        }
    }

    /** Forgets cooldowns and the hourly count (tests). */
    void reset() {
        lastRun.clear();
        synchronized (recent) {
            recent.clear();
        }
    }

    /** Whether the webhook is there at all. */
    public boolean on() {
        return config.enabled() && token != null;
    }

    /** Whether the Authorization header carries the token (compared in constant time). */
    public boolean authorized(String header) {
        if (token == null || header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return false;
        }
        return MessageDigest.isEqual(token, header.substring(7).strip().getBytes(StandardCharsets.UTF_8));
    }

    /** Handles an Alertmanager webhook message (version 4): the results per alert and reaction. */
    public List<Result> handle(JsonNode message) {
        List<Result> results = new ArrayList<>();
        for (JsonNode a : message.path("alerts")) {
            Map<String, String> labels = new TreeMap<>();
            a.path("labels").properties().forEach(e -> labels.put(e.getKey(), e.getValue().asString("")));
            String name = labels.getOrDefault("alertname", "unnamed");
            String status = a.path("status").asString(message.path("status").asString(""));
            String project = blankToNull(labels.get(PrometheusClient.PROJECT_LABEL));
            String service = blankToNull(labels.get(PrometheusClient.SERVICE_LABEL));
            if (!"firing".equals(status)) {
                results.add(new Result(name, null, project, service, null, "skipped", "not firing (" + status + ")"));
                continue;
            }
            Optional<InstanceDef> instance = registry.instances().stream()
                    .filter(d -> d.prometheus().isPresent() && d.prometheus().get().labels().entrySet().stream()
                            .allMatch(m -> m.getValue().equals(labels.get(m.getKey()))))
                    .findFirst();
            if (instance.isEmpty()) {
                results.add(new Result(name, null, project, service, null, "skipped",
                        "no instance whose prometheus.labels match the alert"));
                continue;
            }
            InstanceDef def = instance.get();
            if (project == null) {
                results.add(new Result(name, def.id(), null, service, null, "skipped",
                        "no project label: reactions are declared per project"));
                continue;
            }
            InstanceSnapshot s = snapshots.get(def.id());
            Optional<ProjectRow> row = Optional.ofNullable(s.projects().data()).orElse(List.of()).stream()
                    .filter(p -> p.name().equals(project))
                    .min(Comparator.comparing(p -> !p.context().equals(def.contexts().getFirst())));
            if (row.isEmpty()) {
                results.add(new Result(name, def.id(), project, service, null, "skipped", "unknown project"));
                continue;
            }
            Optional<TenantDef> tenant = registry.tenants().stream()
                    .filter(t -> t.reactions() && t.instances().contains(def.id())
                            && t.coversProject(row.get().repository(), row.get().containerLabels()))
                    .min(Comparator.comparing(TenantDef::id));
            if (tenant.isEmpty()) {
                results.add(new Result(name, def.id(), project, service, null, "skipped",
                        "no tenant of this project allows reactions (tenants.<id>.reactions)"));
                continue;
            }
            String label = Reaction.LABEL_PREFIX + name;
            List<String> declared = row.get().containers().stream()
                    .filter(c -> service == null || service.equals(c.service()))
                    .map(c -> c.labels() == null ? null : c.labels().get(label))
                    .filter(v -> v != null && !v.isBlank()).distinct().toList();
            if (declared.isEmpty()) {
                results.add(new Result(name, def.id(), project, service, null, "skipped", "no label " + label));
                continue;
            }
            Alert alert = new Alert(name, "firing", labels.get("severity"), text(a, "summary"),
                    text(a, "description"), blankToNull(a.path("startsAt").asString(null)), project, service,
                    masked(labels));
            // the same reaction on several containers of the project runs once
            java.util.Set<Reaction> wanted = new java.util.LinkedHashSet<>();
            java.util.Set<String> rejected = new java.util.LinkedHashSet<>();
            for (String value : declared) {
                Reaction.Parsed parsed = Reaction.parse(value);
                wanted.addAll(parsed.reactions());
                rejected.addAll(parsed.rejected());
            }
            for (String r : rejected) {
                LOG.warnf("%s of %s/%s: ignoring '%s' (allowed: issue[:template], restart, recreate, job:<name>)",
                        label, def.id(), project, r);
                results.add(new Result(name, def.id(), project, service, r, "rejected",
                        "allowed: issue[:template], restart, recreate, job:<name>"));
            }
            for (Reaction r : wanted) {
                results.add(react(tenant.get(), def, row.get(), alert, r));
            }
        }
        results.forEach(r -> LOG.infof("Alert %s (%s%s%s): %s%s%s", r.alert(), r.instance(),
                r.project() == null ? "" : "/" + r.project(), r.service() == null ? "" : "/" + r.service(),
                r.reaction() == null ? "" : r.reaction() + ": ", r.outcome(),
                r.detail() == null ? "" : " (" + r.detail() + ")"));
        return results;
    }

    private Result react(TenantDef tenant, InstanceDef def, ProjectRow project, Alert alert, Reaction r) {
        String service = alert.service();
        java.util.function.BiFunction<String, String, Result> result = (outcome, detail) -> new Result(alert.name(),
                def.id(), project.name(), service, r.toString(), outcome, detail);
        if ("issue".equals(r.kind()) && r.arg() != null && !templates.exists(r.arg())) {
            return result.apply("rejected", "unknown issue template " + r.arg());
        }
        if ("job".equals(r.kind()) && TenantViews.jobs(tenant, snapshots.get(def.id())).stream()
                .noneMatch(j -> r.arg().equals(j.name()) && project.name().equals(j.stack()))) {
            return result.apply("rejected", "no job " + r.arg() + " in project " + project.name());
        }
        String key = def.id() + "/" + project.name() + "/" + (service == null ? "" : service) + "/" + r;
        Instant now = Instant.now();
        Instant last = lastRun.get(key);
        if (last != null && last.plus(config.cooldown()).isAfter(now)) {
            return result.apply("skipped", "cooldown until " + last.plus(config.cooldown()));
        }
        Access access = new Access(tenant, Role.OPERATOR, QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal(USER)).addAttribute(AuditLog.REASON, "alert " + alert.name())
                .build());
        if (config.dryRun()) {
            if ("issue".equals(r.kind())) {
                ReactionOutcome o = issues.reportAlert(tenant, def, project, alert, r.arg(), USER, true);
                return result.apply("dry-run", "would " + o.decision().name().toLowerCase(java.util.Locale.ROOT)
                        + (o.number() == null ? "" : " #" + o.number()));
            }
            return result.apply("dry-run", "job".equals(r.kind()) ? "would run job " + r.arg() : "would " + r.kind());
        }
        synchronized (recent) {
            while (!recent.isEmpty() && recent.peekFirst().isBefore(now.minus(Duration.ofHours(1)))) {
                recent.pollFirst();
            }
            if (recent.size() >= config.maxPerHour()) {
                return result.apply("skipped", "limit of " + config.maxPerHour() + " reactions per hour reached");
            }
            recent.addLast(now);
        }
        lastRun.put(key, now);
        try {
            return switch (r.kind()) {
                case "issue" -> {
                    ReactionOutcome o = issues.reportAlert(tenant, def, project, alert, r.arg(), USER, false);
                    String d = o.decision().name().toLowerCase(java.util.Locale.ROOT);
                    if (o.number() != null && !"nothing".equals(d)) {
                        audit.record(access, def.id(), "issue." + d, project.repository() + "#" + o.number(), "ok");
                    }
                    yield result.apply("done", d + (o.number() == null ? "" : " #" + o.number())
                            + (o.note() == null ? "" : ": " + o.note()));
                }
                case "restart", "recreate" -> {
                    var a = actions.projectAction(access, def.id(), project.name(), r.kind(), project.context(),
                            "recreate".equals(r.kind()) ? service : null, null);
                    yield result.apply("done", a.message());
                }
                case "job" -> {
                    var a = actions.runJob(access, def.id(), r.arg(), project.context(), null);
                    yield result.apply("done", a.message());
                }
                default -> result.apply("rejected", "unknown reaction");
            };
        } catch (RuntimeException e) {
            LOG.warnf("Reaction %s to %s on %s/%s failed: %s", r, alert.name(), def.id(), project.name(),
                    e.getMessage());
            return result.apply("failed", e.getMessage());
        }
    }

    private Map<String, String> masked(Map<String, String> labels) {
        Map<String, String> result = new TreeMap<>(labels);
        result.keySet().removeIf(registry::masked);
        return result;
    }

    private static String text(JsonNode alert, String annotation) {
        return blankToNull(alert.path("annotations").path(annotation).asString(null));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
