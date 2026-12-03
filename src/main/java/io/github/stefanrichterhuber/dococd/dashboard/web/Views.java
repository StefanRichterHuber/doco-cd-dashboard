package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.util.List;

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
            Integer jobsFailing, int runsFailed24h, Run lastRun, boolean metrics) {
    }

    public record RunRow(String instance, String instanceName, Run run) {
    }

    public record JobRow(String instance, String instanceName, ScheduledJob job) {
    }

    public record WindowRow(String instance, String instanceName, SyncWindowReport.Window window) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Kpis(int instancesUp, int instances, int projectsHealthy, int projects, int runs24h,
            int succeeded24h, int failed24h, Double successRate, int runningNow, int jobsFailing) {
    }

    public record Overview(TenantRef tenant, Can can, List<InstanceSummary> instances, Kpis kpis, List<RunRow> runs,
            List<JobRow> failingJobs, List<WindowRow> activeWindows) {
    }

    public record Runs(TenantRef tenant, List<RunRow> runs, List<String> repositories,
            List<InstanceRef> instances) {
    }

    public record InstanceRef(String id, String name) {
    }

    public record InstanceView(TenantRef tenant, Can can, InstanceSummary instance, Section<List<ProjectRow>> projects,
            Section<List<StackService>> stacks, Section<List<ScheduledJob>> jobs,
            Section<SyncWindowReport> syncWindows, Section<List<Run>> runs) {
    }

    /** logs: whether the instance has a log store for this project's context (the Logs card). */
    public record ProjectView(TenantRef tenant, Can can, InstanceRef instance, ProjectRow project, boolean live,
            String error, List<RunRow> runs, boolean logs) {
    }

    /** Log lines of a project in a time window, oldest first; query is the LogsQL that was run. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogPage(String query, String from, String to, List<LogLine> lines, boolean truncated,
            String error) {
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

    public record ConnectionRow(String id, String name, String url, Connection connection) {
    }

    public record Connections(TenantRef tenant, Can can, List<ConnectionRow> instances, List<RepoView> repositories) {
    }

    public record Metrics(TenantRef tenant, InstanceRef instance, String range, MetricsView metrics) {
    }

    /** Outcome of an action: doco-cd's message, and the run to follow when it started one. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ActionResult(boolean ok, String message, String jobId, String instance) {
    }

    /** Error body of the dashboard's API. permission: the API key permission doco-cd said is missing. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorBody(String error, Integer upstreamStatus, String permission) {
    }
}
