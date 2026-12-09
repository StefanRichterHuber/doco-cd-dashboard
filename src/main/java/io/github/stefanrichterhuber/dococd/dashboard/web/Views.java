package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogLine;
import io.github.stefanrichterhuber.dococd.dashboard.metrics.MetricsStore.MetricsView;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Section;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Alert;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;

/** What the browser gets: views of the snapshots, narrowed to one tenant. Mirrored by web/app/api.ts. */
public final class Views {

    private Views() {
    }

    public record TenantRef(String id, String name, String role) {
    }

    /** The current user; noLogin: the dashboard runs without login, everyone is "anonymous". */
    public record Me(String user, boolean globalAdmin, List<TenantRef> tenants, boolean noLogin) {
    }

    /** What the user may do in the tenant. */
    public record Can(boolean operate, boolean admin) {
    }

    /** Counts are null when that part could not be fetched (for example, the API key lacks the permission). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InstanceSummary(String id, String name, String url, Connection connection, boolean swarm,
            String fetchedAt, Integer projects, Integer projectsHealthy, Integer services, Integer jobs,
            Integer jobsFailing, int runsFailed24h, Run lastRun, boolean metrics, boolean hostMetrics,
            boolean containerMetrics) {
    }

    public record RunRow(String instance, String instanceName, Run run) {
    }

    public record WindowRow(String instance, String instanceName, SyncWindowReport.Window window) {
    }

    /** signalsCritical, signalsWarning: how many of the tenant's signals have that severity. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Kpis(int instancesUp, int instances, int projectsHealthy, int projects, int runs24h,
            int succeeded24h, int failed24h, Double successRate, int runningNow, int jobsFailing,
            int signalsCritical, int signalsWarning) {
    }

    /**
     * signals: what needs attention, worst first (see {@link Signal}); providers: whether each signal provider could
     * check each instance; runTimes: when the tenant's runs started (for the activity chart).
     */
    public record Overview(TenantRef tenant, Can can, List<InstanceSummary> instances, Kpis kpis,
            List<Signal> signals, List<ProviderRow> providers, List<String> runTimes,
            List<WindowRow> activeWindows) {
    }

    /** Whether a signal provider could check an instance (error: why not) and when it last ran. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProviderRow(String instance, String provider, boolean ok, String error, String checkedAt) {
    }

    /** What needs attention in a tenant: the signals of all its instances, and the providers' state. */
    public record Attention(TenantRef tenant, List<Signal> signals, List<ProviderRow> providers) {
    }

    public record Runs(TenantRef tenant, List<RunRow> runs, List<String> repositories,
            List<InstanceRef> instances) {
    }

    public record InstanceRef(String id, String name) {
    }

    public record InstanceView(TenantRef tenant, Can can, InstanceSummary instance, Section<List<ProjectRow>> projects,
            Section<List<StackService>> stacks, Section<List<ScheduledJob>> jobs,
            Section<SyncWindowReport> syncWindows, Section<List<Run>> runs, InstanceAlerts alerts,
            List<Signal> signals) {
    }

    /**
     * Firing and pending alerts of an instance's host (from its Prometheus connection) as the tenant may see them:
     * host ones (no project, or a project doco-cd does not know; only for tenants without a repository limit) and
     * those of each visible project. configured: whether the instance has a Prometheus connection at all.
     */
    public record InstanceAlerts(boolean configured, String error, List<Alert> host,
            Map<String, List<Alert>> projects) {

        static final InstanceAlerts NONE = new InstanceAlerts(false, null, List.of(), Map.of());
    }

    /** The alerts of one project. */
    public record ProjectAlerts(boolean configured, String error, List<Alert> alerts) {
    }

    /**
     * logs: whether the instance has a log store for this project's context (the Logs card); signals: what needs
     * attention in the project.
     */
    public record ProjectView(TenantRef tenant, Can can, InstanceRef instance, ProjectRow project, boolean live,
            String error, List<RunRow> runs, boolean logs, ProjectAlerts alerts, boolean issues,
            ProjectMetricsInfo metrics, List<Signal> signals) {
    }

    /**
     * Which metrics a project page can show: containers (the instance has a Prometheus connection and the project
     * runs in its first Docker context) and the ids of the metrics the project declares (only for tenants that see
     * whole instances).
     */
    public record ProjectMetricsInfo(boolean containers, List<String> custom) {

        static final ProjectMetricsInfo NONE = new ProjectMetricsInfo(false, List.of());
    }

    /**
     * Current CPU and memory per project, for the projects of context (the instance's first) only, and their sum
     * (null when Prometheus has no series of them).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Resources(String context, Map<String, PrometheusMetrics.Usage> projects,
            PrometheusMetrics.Usage total, String error) {
    }

    /** The host's charts, its uptime (seconds) and filesystems. */
    public record HostMetrics(PrometheusMetrics.Charts metrics, PrometheusMetrics.HostNow now) {
    }

    /** Log lines of a project in a time window, oldest first; query is the LogsQL that was run. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogPage(String query, String from, String to, List<LogLine> lines, boolean truncated,
            String error) {
    }

    /**
     * Lines per level over time for the histogram above the log lines: columns are the bucket starts (oldest first),
     * levels one count per column; deploys of the project inside the window, as markers.
     */
    public record LogHistogram(String from, String to, String step, List<String> columns,
            Map<String, long[]> levels, List<Deploy> deploys, String query, String error) {
    }

    /** A deployment of a project: from a doco-cd run, or the deployment label of its containers (source label). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Deploy(String at, String status, String revision, String trigger, String source) {
    }

    /** An element of the live log stream: type line (with line), ping, or error (the stream has ended). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogEvent(String type, LogLine line, String error) {
    }

    public record StackView(TenantRef tenant, Can can, InstanceRef instance, String stack,
            List<StackService> services, boolean live, String error) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DeployTarget(String instance, String instanceName, Run lastRun, List<String> deployedRevisions,
            Boolean drift, List<String> blockingWindows) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RepoView(String id, String name, String url, String repository, String reference, RepoStatus status,
            List<DeployTarget> targets) {
    }

    public record Repos(TenantRef tenant, Can can, List<RepoView> repositories) {
    }

    public record ConnectionRow(String id, String name, String url, Connection connection, AlertSource prometheus) {
    }

    /**
     * The instance's Prometheus connection as of the last refresh: up is null before the first one. No alert counts:
     * they would tell restricted tenants about projects they do not see.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AlertSource(String url, Boolean up, String error, String checkedAt) {
    }

    public record Connections(TenantRef tenant, Can can, List<ConnectionRow> instances, List<RepoView> repositories) {
    }

    public record Metrics(TenantRef tenant, InstanceRef instance, String range, MetricsView metrics) {
    }

    /** Outcome of an action: doco-cd's message, and the run to follow when it started one. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    /**
     * The dashboard's issues of a project (those whose marker names it), newest first. configured: whether the
     * project's repository has issues configured; error: the Git host could not be asked.
     */
    public record IssueList(boolean configured, String repository, String issuesPage, List<IssueRow> issues,
            String error) {
    }

    /** type: logs or alert:&lt;name&gt;, from the issue's marker. */
    public record IssueRow(long number, String title, boolean open, String url, String type, String updatedAt) {
    }

    /**
     * An issue as it would be opened: the rendered texts, the findings (fresh: how many the existing issue with the
     * same key does not report yet), and that existing issue, to which the dialog offers to add.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IssuePreview(String type, String key, String template, List<String> templates, String title,
            String body, String comment, List<String> labels, List<String> assignees,
            List<io.github.stefanrichterhuber.dococd.dashboard.issues.Finding> findings, int fresh,
            IssueRow existing, String repository, String logsError) {
    }

    /** action: created, commented or reopened. */
    public record IssueResult(long number, String url, String action) {
    }

    public record ActionResult(boolean ok, String message, String jobId, String instance) {
    }

    /** Error body of the dashboard's API. permission: the API key permission doco-cd said is missing. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorBody(String error, Integer upstreamStatus, String permission) {
    }
}
