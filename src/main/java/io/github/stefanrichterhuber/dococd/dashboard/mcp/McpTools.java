package io.github.stefanrichterhuber.dococd.dashboard.mcp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.NotFoundException;

import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTracker.IssueHostException;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusMetrics;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.IssueService;
import io.github.stefanrichterhuber.dococd.dashboard.web.TenantViews;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.Tool.Annotations;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * The dashboard's MCP tools (dashboard.mcp.enabled): read-only, and the same views as the pages' JSON API. Every tool
 * checks the user's role in the tenant through {@link TenantAccess}, exactly like ApiResource, so the tenant limits,
 * masked labels and hidden projects hold here too. What the user may not see is "not found", as on the pages.
 */
@Singleton
public class McpTools {

    static final String TENANT = "Tenant id (see whoami); may be left out when the user belongs to one tenant only";
    static final String INSTANCE = "Instance id (see tenant_overview)";
    static final String PROJECT = "Compose project name";
    static final String CONTEXT = "Docker context of the project; the instance's first one when left out";
    public static final String NOT_FOUND = "Not found, or not visible to you in this tenant. whoami lists your tenants,"
            + " tenant_overview their instances, instance_overview the projects.";
    /** Log lines per call unless the caller asks for more; at most 2000 (TenantViews). */
    static final int LOG_LINES = 200;

    @Inject
    SecurityIdentity identity;

    @Inject
    TenantAccess access;

    @Inject
    TenantViews views;

    @Inject
    IssueService issues;

    @Tool(name = "whoami", description = "The current user, and the tenants they may see with their role in each"
            + " (viewer, operator or admin). Start here.", annotations = @Annotations(readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    Views.Me whoami() {
        return call(() -> views.me(identity));
    }

    @Tool(name = "tenant_overview", description = "A tenant's instances (doco-cd hosts) with their health and counts,"
            + " key figures of the last 24 hours, what needs attention (see attention), when its runs started and"
            + " active sync windows.", annotations = @Annotations(readOnlyHint = true, destructiveHint = false,
                    openWorldHint = false))
    Views.Overview tenantOverview(@ToolArg(description = TENANT, required = false) String tenant) {
        return call(() -> views.overview(viewer(tenant)));
    }

    @Tool(name = "attention", description = "What needs attention in a tenant, worst first: services that do not run"
            + " or whose health check fails, failed scheduled jobs and deploys, firing alerts, errors in the logs,"
            + " checks projects declare, and instances doco-cd cannot be reached on. Each signal names its instance,"
            + " project (none: about the instance or its host) and service, with severity critical, warning or info."
            + " providers tells which checks could run on which instance.", annotations = @Annotations(
                    readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    Views.Attention attention(@ToolArg(description = TENANT, required = false) String tenant) {
        return call(() -> views.attention(viewer(tenant)));
    }

    @Tool(name = "instance_overview", description = "Everything about one instance as the tenant sees it: its"
            + " projects with their containers and state, Swarm stacks, scheduled jobs, sync windows, recent runs"
            + " and firing alerts (per project, and of the host where the tenant may see it). A part that could not be"
            + " fetched carries an error instead of data.", annotations = @Annotations(readOnlyHint = true,
                    destructiveHint = false, openWorldHint = false))
    Views.InstanceView instanceOverview(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance) {
        return call(() -> views.instance(viewer(tenant, instance), instance));
    }

    @Tool(name = "project", description = "One Compose project: its containers (image, state, health, labels;"
            + " secret-like labels are masked), repository and deployed revision, its runs, its alerts, and whether"
            + " logs, issues and metrics are available for it.", annotations = @Annotations(readOnlyHint = true,
                    destructiveHint = false, openWorldHint = false))
    Views.ProjectView project(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance, @ToolArg(description = PROJECT) String project,
            @ToolArg(description = CONTEXT, required = false) String context) {
        return call(() -> views.project(viewer(tenant, instance), instance, project, context));
    }

    @Tool(name = "project_logs", description = "Log lines of a project's containers in a time window, oldest first."
            + " truncated: there were more lines than the limit; the newest are kept.",
            annotations = @Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    Views.LogPage projectLogs(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance, @ToolArg(description = PROJECT) String project,
            @ToolArg(description = CONTEXT, required = false) String context,
            @ToolArg(description = "Only this Compose service", required = false) String service,
            @ToolArg(description = "Only these levels, e.g. error, warn, info", required = false) List<String> levels,
            @ToolArg(description = "Only lines containing this text", required = false) String text,
            @ToolArg(description = "Length of the window: 15m, 1h, 6h, 24h, 7d or 14d", defaultValue = "1h")
            String range,
            @ToolArg(description = "End of the window, ISO date-time; now when left out", required = false)
            String end,
            @ToolArg(description = "At most this many lines (1-2000)", defaultValue = "" + LOG_LINES) int limit) {
        return call(() -> {
            var scope = views.logScope(viewer(tenant, instance), instance, project, context, service,
                    levels == null ? List.of() : levels, text);
            return views.logs(scope, range, end, limit);
        });
    }

    @Tool(name = "project_metrics", description = "CPU, memory and network of a project's containers and the metrics"
            + " it declares (Prometheus), summarized per series: the last value, minimum, maximum and average over"
            + " the range. Not found when the project has no metrics.", annotations = @Annotations(readOnlyHint = true,
                    destructiveHint = false, openWorldHint = false))
    MetricsSummary projectMetrics(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance, @ToolArg(description = PROJECT) String project,
            @ToolArg(description = CONTEXT, required = false) String context,
            @ToolArg(description = "1h, 6h, 24h or 7d", defaultValue = "1h") String range) {
        return call(() -> MetricsSummary.of(views.projectMetrics(viewer(tenant, instance), instance, project, context,
                range)));
    }

    @Tool(name = "resources", description = "Current CPU (cores) and memory (bytes) of each project on an instance,"
            + " and their sum (Prometheus, cAdvisor).", annotations = @Annotations(readOnlyHint = true,
                    destructiveHint = false, openWorldHint = false))
    Views.Resources resources(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance) {
        return call(() -> views.resources(viewer(tenant, instance), instance));
    }

    @Tool(name = "project_issues", description = "The issues the dashboard opened in the project's repository (log"
            + " errors, alerts), newest first, with their state and link.", annotations = @Annotations(
                    readOnlyHint = true, destructiveHint = false))
    Views.IssueList projectIssues(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance, @ToolArg(description = PROJECT) String project,
            @ToolArg(description = CONTEXT, required = false) String context) {
        return call(() -> issues.list(viewer(tenant, instance), instance, project, context));
    }

    @Tool(name = "runs", description = "Recent doco-cd runs (deployments triggered by webhooks, polls or the"
            + " dashboard) over all of the tenant's instances, newest first, with status and message.",
            annotations = @Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    Views.Runs runs(@ToolArg(description = TENANT, required = false) String tenant) {
        return call(() -> views.runs(viewer(tenant)));
    }

    @Tool(name = "repositories", description = "The tenant's Git repositories: their reachability, the revisions"
            + " deployed per instance, drift (deployed revision behind the branch) and sync windows blocking deploys.",
            annotations = @Annotations(readOnlyHint = true, destructiveHint = false))
    Views.Repos repositories(@ToolArg(description = TENANT, required = false) String tenant) {
        return call(() -> views.repos(viewer(tenant)));
    }

    @Tool(name = "stack", description = "One Swarm stack: its services with replicas and state.",
            annotations = @Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
    Views.StackView stack(@ToolArg(description = TENANT, required = false) String tenant,
            @ToolArg(description = INSTANCE) String instance, @ToolArg(description = "Swarm stack name") String stack,
            @ToolArg(description = CONTEXT, required = false) String context) {
        return call(() -> views.stack(viewer(tenant, instance), instance, stack, context));
    }

    private Access viewer(String tenant) {
        return access.require(identity, tenantId(tenant), Role.VIEWER);
    }

    private Access viewer(String tenant, String instance) {
        return access.require(identity, tenantId(tenant), instance, Role.VIEWER);
    }

    /** The given tenant, or the user's only one. */
    private String tenantId(String tenant) {
        if (tenant != null && !tenant.isBlank()) {
            return tenant.strip();
        }
        var tenants = access.tenants(identity).keySet().stream().map(t -> t.id()).toList();
        if (tenants.size() == 1) {
            return tenants.getFirst();
        }
        throw new ToolCallException(tenants.isEmpty() ? "You belong to no tenant."
                : "Give the tenant: one of " + String.join(", ", tenants) + ".");
    }

    /** Runs a tool; what the pages answer with an HTTP error becomes a failed tool call with a message. */
    static <T> T call(Supplier<T> tool) {
        try {
            return tool.get();
        } catch (NotFoundException e) {
            throw new ToolCallException(NOT_FOUND);
        } catch (ClientErrorException e) {
            // 403 (role too low), 400 (an unknown range, say): their messages are written for users
            throw new ToolCallException(e.getMessage());
        } catch (DocoCdException e) {
            throw new ToolCallException("doco-cd: " + e.getMessage());
        } catch (IssueHostException e) {
            throw new ToolCallException("Git host: " + e.getMessage());
        }
    }

    /** Charts as numbers an agent can read: per series the last value, minimum, maximum and average. */
    public record MetricsSummary(String range, String from, String to, List<ChartSummary> charts) {

        static MetricsSummary of(PrometheusMetrics.Charts charts) {
            List<String> columns = charts.columns() == null ? List.of() : charts.columns();
            List<ChartSummary> summaries = new ArrayList<>();
            for (PrometheusMetrics.Chart c : charts.charts()) {
                List<SeriesSummary> series = c.series() == null ? List.of()
                        : c.series().stream().map(SeriesSummary::of).toList();
                summaries.add(new ChartSummary(c.id(), c.title(), c.unit(), c.error(), c.note(), series));
            }
            return new MetricsSummary(charts.range(), columns.isEmpty() ? null : columns.getFirst(),
                    columns.isEmpty() ? null : columns.getLast(), summaries);
        }
    }

    public record ChartSummary(String id, String title, String unit, String error, String note,
            List<SeriesSummary> series) {
    }

    /** null values: no data in the range. */
    public record SeriesSummary(String label, Double last, Double min, Double max, Double avg) {

        static SeriesSummary of(PrometheusMetrics.Series s) {
            Double[] values = s.values() == null ? new Double[0] : s.values();
            var present = Arrays.stream(values).filter(Objects::nonNull).mapToDouble(Double::doubleValue);
            var stats = present.summaryStatistics();
            Double last = null;
            for (int i = values.length - 1; i >= 0 && last == null; i--) {
                last = values[i];
            }
            if (stats.getCount() == 0) {
                return new SeriesSummary(s.label(), null, null, null, null);
            }
            return new SeriesSummary(s.label(), last, stats.getMin(), stats.getMax(), stats.getAverage());
        }
    }
}
