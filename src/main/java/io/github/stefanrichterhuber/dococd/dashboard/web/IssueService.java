package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.NotFoundException;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.TenantDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.RepoUrls;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.issues.Finding;
import io.github.stefanrichterhuber.dococd.dashboard.issues.Issue;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.AlertData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.DeployData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.InstanceData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.LogLineData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.LogsData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.ProjectData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.RepositoryData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueModel.RunData;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueReconciler;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueReconciler.Decision;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueReconciler.Existing;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueState;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTemplates;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTemplates.Rendered;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTracker;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTracker.IssueHostException;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTrackers;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogFilter;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogLine;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.SnapshotStore;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.security.AuditLog;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.IssueList;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.IssuePreview;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.IssueResult;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.IssueRow;

/**
 * Issues in a project's repository: the dashboard's issues of a project, and opening or adding to one, by users
 * (preview first, texts editable) and by alert reactions (following {@link IssueReconciler}'s rules). An issue is
 * about a key, instance/project/type (type: logs or alert:&lt;name&gt;); the key and the findings already reported
 * are kept in a hidden marker in the issue body ({@link IssueState}).
 */
@Singleton
public class IssueService {

    /** How long the list of the dashboard's issues of a repository is reused. */
    static final Duration LIST_CACHE = Duration.ofSeconds(60);
    static final int MAX_FINDINGS = 50;
    static final int MAX_LINES = 20;
    static final int MAX_LABELS = 20;

    /** One issue request: what it is about and, when creating, the texts the user saw (and maybe changed). */
    public record IssueRequest(String type, String context, String alert, String service, String range, String end,
            String q, String template, String title, String body, String comment, List<String> labels,
            List<String> assignees, Long appendTo) {
    }

    /** A project with its repository and the repository's tracker. */
    record Target(TenantDef tenant, InstanceDef instance, ProjectRow project, RepoDef repo, IssueTracker tracker) {
    }

    /** What an issue would say: the key, the data for the template and the findings. */
    record Report(String type, String key, String alertName, IssueModel model, String logsError) {
    }

    private record Cached(Instant at, List<Issue> issues) {
    }

    private final Registry registry;
    private final TenantAccess access;
    private final SnapshotStore snapshots;
    private final LogsClient logs;
    private final AlertsMonitor alerts;
    private final IssueTemplates templates;
    private final IssueTrackers trackers;
    private final AuditLog audit;
    private final Optional<String> publicUrl;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    @Inject
    public IssueService(Registry registry, TenantAccess access, SnapshotStore snapshots, LogsClient logs,
            AlertsMonitor alerts, IssueTemplates templates, IssueTrackers trackers, AuditLog audit,
            @ConfigProperty(name = "dashboard.public-url") Optional<String> publicUrl) {
        this.registry = registry;
        this.access = access;
        this.snapshots = snapshots;
        this.logs = logs;
        this.alerts = alerts;
        this.templates = templates;
        this.trackers = trackers;
        this.audit = audit;
        this.publicUrl = publicUrl.map(u -> u.strip().replaceAll("/+$", "")).filter(u -> !u.isEmpty());
    }

    /** Whether issues can be opened for a project deployed from the given repository. */
    public boolean configured(String repository) {
        return registry.repositoryNamed(repository).flatMap(RepoDef::issues).isPresent();
    }

    // ---- what users see and do ----

    public IssueList list(Access a, String instanceId, String project, String context) {
        Optional<Target> target = target(a.tenant(), instanceId, project, context, false);
        if (target.isEmpty()) {
            return new IssueList(false, null, null, List.of(), null);
        }
        Target t = target.get();
        String prefix = instanceId + "/" + project + "/";
        try {
            List<IssueRow> rows = issues(t, false).stream()
                    .map(i -> IssueState.parse(i.body()).filter(s -> s.key().startsWith(prefix))
                            .map(s -> row(i, s.key().substring(prefix.length()))))
                    .flatMap(Optional::stream).toList();
            return new IssueList(true, t.repo().name(), t.tracker().issuesPage(), rows, null);
        } catch (IssueHostException e) {
            return new IssueList(true, t.repo().name(), t.tracker().issuesPage(), List.of(), e.getMessage());
        }
    }

    public IssuePreview preview(Access a, String instanceId, String project, IssueRequest r) {
        requireOperator(a);
        Target t = target(a.tenant(), instanceId, project, r.context(), true).orElseThrow();
        Report report = report(t, a.tenant().id(), r, a.user());
        String template = template(r, report, t);
        Rendered rendered = render(template, report.model());
        Optional<Existing> existing = IssueReconciler.pickExisting(issues(t, false), report.key());
        List<Finding> fresh = existing.map(e -> IssueReconciler.fresh(e, report.model().findings()))
                .orElse(report.model().findings());
        String comment = render(template, report.model().withFindings(fresh.isEmpty() ? report.model().findings()
                : fresh)).comment();
        return new IssuePreview(report.type(), report.key(), template, templates.names(), rendered.title(),
                rendered.body(), comment, rendered.labels(), rendered.assignees(), report.model().findings(),
                fresh.size(), existing.map(e -> row(e.issue(), report.type())).orElse(null), t.repo().name(),
                report.logsError());
    }

    /** Opens the issue, or adds to the existing one (appendTo, which must still be the issue of the key). */
    public IssueResult create(Access a, String instanceId, String project, IssueRequest r) {
        requireOperator(a);
        Target t = target(a.tenant(), instanceId, project, r.context(), true).orElseThrow();
        Report report = report(t, a.tenant().id(), r, a.user());
        String template = template(r, report, t);
        Rendered rendered = render(template, report.model());
        List<String> hashes = report.model().findings().stream().map(Finding::hash).toList();
        String now = Instant.now().toString();
        String target = t.repo().repoName();
        try {
            if (r.appendTo() != null) {
                Existing existing = IssueReconciler.pickExisting(issues(t, true), report.key())
                        .filter(e -> e.issue().number() == r.appendTo())
                        .orElseThrow(() -> new ClientErrorException(
                                "#" + r.appendTo() + " is no longer the issue of " + report.key()
                                        + ": show the preview again",
                                409));
                String comment = blank(r.comment()) ? rendered.comment() : r.comment();
                IssueResult result = append(t, existing, comment, hashes, now);
                audit.record(a, instanceId, "issue." + result.action(), target + "#" + result.number(), "ok");
                return result;
            }
            String title = IssueTemplates.title(blank(r.title()) ? rendered.title() : r.title());
            if (title.isEmpty()) {
                throw new BadRequestException("The title is empty");
            }
            String body = blank(r.body()) ? rendered.body() : r.body();
            Issue issue = open(t, title, body, names(r.labels(), rendered.labels(), "labels"),
                    names(r.assignees(), rendered.assignees(), "assignees"), IssueState.of(report.key(), hashes, now));
            audit.record(a, instanceId, "issue.create", target + "#" + issue.number(), "ok");
            return new IssueResult(issue.number(), issue.url(), "created");
        } catch (IssueHostException e) {
            audit.record(a, instanceId, r.appendTo() == null ? "issue.create" : "issue.comment",
                    target + (r.appendTo() == null ? "" : "#" + r.appendTo()), "failed: " + e.getMessage());
            throw e;
        } finally {
            cache.remove(t.repo().id());
        }
    }

    // ---- what alert reactions do ----

    /** What a reaction did: the decision and the issue, or why nothing happened. */
    public record ReactionOutcome(Decision decision, Long number, String url, String note) {
    }

    /**
     * Reports a firing alert in the project's repository by {@link IssueReconciler}'s rules: the findings are the
     * alert's start and the errors in its logs since then. With dryRun only decides.
     */
    public ReactionOutcome reportAlert(TenantDef tenant, InstanceDef def, ProjectRow project, Alert alert,
            String template, String triggeredBy, boolean dryRun) {
        Target t = target(tenant, def.id(), project.name(), project.context(), true).orElseThrow();
        IssueRequest r = new IssueRequest("alert", project.context(), alert.name(), alert.service(), null, null, null,
                template, null, null, null, null, null, null);
        Report report = report(t, tenant.id(), r, triggeredBy, alert);
        List<Finding> findings = report.model().findings();
        Optional<Existing> existing = IssueReconciler.pickExisting(issues(t, true), report.key());
        Decision decision = IssueReconciler.decide(existing, findings);
        Long number = existing.map(e -> e.issue().number()).orElse(null);
        String url = existing.map(e -> e.issue().url()).orElse(null);
        if (decision == Decision.NOTHING || dryRun) {
            return new ReactionOutcome(decision, number, url, dryRun ? "dry run" : "nothing new");
        }
        String name = template(r, report, t);
        String now = Instant.now().toString();
        List<String> hashes = findings.stream().map(Finding::hash).toList();
        try {
            if (decision == Decision.CREATE) {
                Rendered rendered = render(name, report.model());
                Issue issue = open(t, rendered.title(), rendered.body(), rendered.labels(), rendered.assignees(),
                        IssueState.of(report.key(), hashes, now));
                return new ReactionOutcome(decision, issue.number(), issue.url(), null);
            }
            List<Finding> fresh = IssueReconciler.fresh(existing.get(), findings);
            String comment = render(name, report.model().withFindings(fresh)).comment();
            append(t, existing.get(), comment, hashes, now);
            return new ReactionOutcome(decision, number, url, null);
        } finally {
            cache.remove(t.repo().id());
        }
    }

    // ---- the steps ----

    private Issue open(Target t, String title, String body, List<String> labels, List<String> assignees,
            IssueState state) {
        String marker = state.marker();
        String text = IssueTemplates.cap(body, t.tracker().maxBodyLength() - marker.length() - 2);
        return t.tracker().create(title, state.replaceIn(text), labels, assignees);
    }

    /** Comments, reopens a closed issue and adds the findings to its marker. */
    private IssueResult append(Target t, Existing existing, String comment, List<String> hashes, String now) {
        Issue issue = existing.issue();
        t.tracker().comment(issue.number(), IssueTemplates.cap(comment, t.tracker().maxBodyLength()));
        IssueState next = existing.state().plus(hashes, now);
        t.tracker().edit(issue.number(), next.replaceIn(issue.body()), !issue.open());
        return new IssueResult(issue.number(), issue.url(), issue.open() ? "commented" : "reopened");
    }

    /** The project, its repository and tracker; empty (or 404 when required) without issues configured. */
    Optional<Target> target(TenantDef tenant, String instanceId, String project, String context, boolean required) {
        InstanceDef def = access.instance(instanceId);
        String ctx = context == null || context.isBlank() ? def.contexts().getFirst() : context;
        ProjectRow row = TenantViews.projects(tenant, snapshots.get(instanceId)).stream()
                .filter(p -> p.name().equals(project) && p.context().equals(ctx)).findFirst()
                .orElseThrow(NotFoundException::new);
        Optional<RepoDef> repo = registry.repositoryNamed(row.repository()).filter(x -> x.issues().isPresent());
        if (repo.isEmpty()) {
            if (required) {
                throw new ClientErrorException("Issues are not configured for the repository of " + project
                        + " (repositories.<id>.issues)", 409);
            }
            return Optional.empty();
        }
        return Optional.of(new Target(tenant, def, row, repo.get(), trackers.of(repo.get()).orElseThrow()));
    }

    /** The dashboard's issues in the repository (created with its token), reused for a minute unless fresh. */
    private List<Issue> issues(Target t, boolean fresh) {
        Cached c = cache.get(t.repo().id());
        if (!fresh && c != null && c.at().plus(LIST_CACHE).isAfter(Instant.now())) {
            return c.issues();
        }
        List<Issue> list = t.tracker().issuesCreatedBy(trackers.login(t.repo(), t.tracker())).stream()
                .filter(i -> IssueState.parse(i.body()).isPresent())
                .sorted(Comparator.comparingLong(Issue::number).reversed()).toList();
        cache.put(t.repo().id(), new Cached(Instant.now(), list));
        return list;
    }

    private Report report(Target t, String tenantId, IssueRequest r, String user) {
        Alert alert = null;
        if ("alert".equals(r.type())) {
            if (blank(r.alert())) {
                throw new BadRequestException("alert is required for an issue about an alert");
            }
            alert = alerts.get(t.instance().id()).alerts().stream()
                    .filter(x -> r.alert().equals(x.name()) && t.project().name().equals(x.project())
                            && (blank(r.service()) || r.service().equals(x.service())))
                    .findFirst()
                    .orElseThrow(() -> new ClientErrorException("The alert " + r.alert() + " is not active (any more)",
                            409));
        } else if (!"logs".equals(r.type())) {
            throw new BadRequestException("type must be logs or alert");
        }
        return report(t, tenantId, r, user, alert);
    }

    private Report report(Target t, String tenantId, IssueRequest r, String user, Alert alert) {
        ProjectRow p = t.project();
        InstanceDef def = t.instance();
        String type = alert == null ? "logs" : "alert:" + alert.name();
        List<Finding> findings = new ArrayList<>();
        if (alert != null) {
            findings.add(Finding.alert(alert.name(), alert.project(), alert.service(), alert.summary(),
                    alert.activeAt()));
        }
        LogsData logsData = null;
        if (TenantViews.logsAvailable(def, p.context())) {
            Instant to;
            Instant from;
            String service;
            String text = null;
            if (alert == null) {
                Duration d = TenantViews.LOG_RANGES.get(blank(r.range()) ? "1h" : r.range());
                if (d == null) {
                    throw new BadRequestException("Unknown range " + r.range());
                }
                try {
                    to = blank(r.end()) ? Instant.now() : OffsetDateTime.parse(r.end()).toInstant();
                } catch (java.time.format.DateTimeParseException e) {
                    throw new BadRequestException("end must be an ISO date-time");
                }
                from = to.minus(d);
                service = blank(r.service()) ? null : r.service();
                text = blank(r.q()) ? null : r.q();
                if (text != null && text.length() > 200) {
                    throw new BadRequestException("The search text is limited to 200 characters");
                }
            } else {
                // the alert's errors: since shortly before it started, at most a day
                to = Instant.now();
                Instant since = parse(alert.activeAt());
                from = since == null ? to.minus(Duration.ofHours(1)) : since.minus(Duration.ofMinutes(10));
                if (from.isBefore(to.minus(Duration.ofDays(1)))) {
                    from = to.minus(Duration.ofDays(1));
                }
                service = alert.service();
            }
            LogFilter filter = new LogFilter(def.logs().get().host(), p.name(), service, List.of(), text);
            logsData = logs(def, filter, from, to, findings);
        } else if (alert == null) {
            throw new ClientErrorException("There is no log store for " + p.name(), 409);
        }
        String key = def.id() + "/" + p.name() + "/" + type;
        AlertData alertData = alert == null ? null
                : new AlertData(alert.name(), alert.state(), alert.severity(), alert.summary(), alert.description(),
                        alert.activeAt(), alert.service(), alert.labels());
        IssueModel model = new IssueModel(alert == null ? "logs" : "alert",
                new ProjectData(p.name(), p.context(), p.status(),
                        p.containers().stream().map(ContainerRow::service).filter(s -> s != null).distinct().toList()),
                new InstanceData(def.id(), def.name()),
                new RepositoryData(t.repo().id(), t.repo().name(), t.repo().displayUrl(),
                        t.repo().reference().orElse(null)),
                deploy(t), alertData, logsData, List.copyOf(findings.subList(0, Math.min(findings.size(), MAX_FINDINGS))),
                link(tenantId, def.id(), p), user);
        return new Report(type, key, alert == null ? null : alert.name(), model,
                logsData == null ? null : logsData.error());
    }

    /** Lines per level and the error lines of the window; adds one finding per error signature to findings. */
    private LogsData logs(InstanceDef def, LogFilter filter, Instant from, Instant to, List<Finding> findings) {
        LogFilter errors = new LogFilter(filter.host(), filter.project(), filter.service(), List.of("error"),
                filter.text());
        var lines = logs.query(def, errors, from, to, 500);
        Duration step = Duration.ofSeconds(Math.max(1, Duration.between(from, to).toSeconds() / 10 + 1));
        var hits = logs.hits(def, filter, from, to, step);
        Map<String, Long> counts = new TreeMap<>();
        hits.levels().forEach((level, values) -> counts.put(level, java.util.Arrays.stream(values).sum()));
        Map<String, Finding> bySignature = new LinkedHashMap<>();
        for (LogLine l : lines.lines()) {
            Finding f = Finding.error(l.service(), l.message(), 1, l.time());
            // lines come oldest first: the newest one wins the example and the time
            Finding before = bySignature.get(f.hash());
            bySignature.put(f.hash(), before == null ? f
                    : new Finding(f.hash(), f.kind(), f.service(), f.text(), f.example(), before.count() + 1,
                            f.lastSeen()));
        }
        bySignature.values().stream().sorted(Comparator.comparingLong(Finding::count).reversed())
                .forEach(findings::add);
        List<LogLine> newest = lines.lines().subList(Math.max(0, lines.lines().size() - MAX_LINES),
                lines.lines().size());
        StringBuilder text = new StringBuilder();
        newest.forEach(l -> text.append(l.time()).append(' ').append(l.service() == null ? "-" : l.service())
                .append(' ').append(l.message()).append('\n'));
        String error = lines.error() != null ? lines.error() : hits.error();
        return new LogsData(from.toString(), to.toString(), LogsClient.logsql(filter), counts, lines.lines().size(),
                newest.stream().map(l -> new LogLineData(l.time(), l.service(), l.level(), l.message())).toList(),
                text.toString().strip(), error);
    }

    private DeployData deploy(Target t) {
        InstanceSnapshot s = snapshots.get(t.instance().id());
        List<RunData> runs = TenantViews.runs(t.tenant(), s).stream()
                .filter(r -> r.repository() != null && RepoUrls.normalize(r.repository()).equals(t.repo().repoName()))
                .sorted(Comparator.comparing((Run r) -> r.createdAt() == null ? "" : r.createdAt().toString())
                        .reversed())
                .limit(5)
                .map(r -> new RunData(r.createdAt() == null ? null : r.createdAt().toInstant().toString(), r.status(),
                        r.trigger(), r.revision()))
                .toList();
        return new DeployData(t.project().revision(), t.project().deployedAt(), runs);
    }

    private String link(String tenantId, String instanceId, ProjectRow p) {
        return publicUrl.map(u -> u + "/t/" + enc(tenantId) + "/i/" + enc(instanceId) + "/projects/" + enc(p.name())
                + "?context=" + enc(p.context())).orElse(null);
    }

    private String template(IssueRequest r, Report report, Target t) {
        if (!blank(r.template())) {
            if (!templates.exists(r.template())) {
                throw new BadRequestException("Unknown template " + r.template());
            }
            return r.template();
        }
        return templates.choose(report.alertName() == null ? "logs" : "alert", report.alertName(),
                Optional.of(t.repo()));
    }

    private Rendered render(String template, IssueModel model) {
        try {
            return templates.render(template, model);
        } catch (io.quarkus.qute.TemplateException e) {
            throw new ClientErrorException("The template " + template + " failed: " + e.getMessage(), 422);
        }
    }

    private static IssueRow row(Issue i, String type) {
        return new IssueRow(i.number(), i.title(), i.open(), i.url(), type, i.updatedAt());
    }

    /** The user's names (labels or assignees) when given, else the template's; at most 20 short ones. */
    private static List<String> names(List<String> given, List<String> rendered, String what) {
        List<String> list = given == null ? rendered
                : given.stream().filter(s -> s != null && !s.isBlank()).map(String::strip).distinct().toList();
        if (list.size() > MAX_LABELS || list.stream().anyMatch(s -> s.length() > 100)) {
            throw new BadRequestException("Too many or too long " + what);
        }
        return list;
    }

    private static void requireOperator(Access a) {
        if (!a.can(Role.OPERATOR)) {
            throw new jakarta.ws.rs.ForbiddenException("This needs the role operator.");
        }
    }

    private static Instant parse(String value) {
        try {
            return value == null ? null : OffsetDateTime.parse(value).toInstant();
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }
}
