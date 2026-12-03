package io.github.stefanrichterhuber.dococd.dashboard.web.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.RestStreamElementType;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient;
import io.github.stefanrichterhuber.dococd.dashboard.web.ActionService.ActionException;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ErrorBody;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents.LiveEvent;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTracker.IssueHostException;
import io.github.stefanrichterhuber.dococd.dashboard.web.ActionService;
import io.github.stefanrichterhuber.dococd.dashboard.web.IssueService;
import io.github.stefanrichterhuber.dococd.dashboard.web.TenantViews;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusMetrics;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Multi;

/**
 * The JSON API of the dashboard's pages. Every path below /api/t/{tenant} checks the user's role in that tenant;
 * mutating calls need the CSRF header (X-CSRF-TOKEN) and are written to the audit log. Errors come back as JSON
 * ({@link ErrorBody}): doco-cd's own 400, 404 and 409 pass through; a rejected API key or missing permission becomes
 * 502, since the user did nothing wrong; no answer from doco-cd becomes 504.
 */
@Path("/api")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
public class ApiResource {

    @Inject
    SecurityIdentity identity;

    @Inject
    TenantAccess access;

    @Inject
    TenantViews views;

    @Inject
    ActionService actions;

    @Inject
    LiveEvents events;

    @Inject
    LogsClient logs;

    @Inject
    IssueService issues;

    @GET
    @Path("/me")
    public Views.Me me() {
        return views.me(identity);
    }

    @GET
    @Path("/t/{tenant}")
    public Views.Overview overview(@PathParam("tenant") String tenant) {
        return views.overview(viewer(tenant));
    }

    @GET
    @Path("/t/{tenant}/runs")
    public Views.Runs runs(@PathParam("tenant") String tenant) {
        return views.runs(viewer(tenant));
    }

    @GET
    @Path("/t/{tenant}/repos")
    public Views.Repos repos(@PathParam("tenant") String tenant) {
        return views.repos(viewer(tenant));
    }

    @GET
    @Path("/t/{tenant}/connections")
    public Views.Connections connections(@PathParam("tenant") String tenant) {
        return views.connections(access.require(identity, tenant, Role.ADMIN));
    }

    @GET
    @Path("/t/{tenant}/i/{instance}")
    public Views.InstanceView instance(@PathParam("tenant") String tenant, @PathParam("instance") String instance) {
        return views.instance(viewer(tenant, instance), instance);
    }

    @GET
    @Path("/t/{tenant}/i/{instance}/metrics")
    public Views.Metrics metrics(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @QueryParam("range") String range) {
        return views.metrics(viewer(tenant, instance), instance, range);
    }

    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}")
    public Views.ProjectView project(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, @QueryParam("context") String context) {
        return views.project(viewer(tenant, instance), instance, project, context);
    }

    /** CPU, memory and network of a project's containers, and the metrics it declares (Prometheus). */
    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}/metrics")
    public PrometheusMetrics.Charts projectMetrics(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @PathParam("project") String project,
            @QueryParam("context") String context, @QueryParam("range") String range) {
        return views.projectMetrics(viewer(tenant, instance), instance, project, context, range);
    }

    /** CPU, memory, load, network, uptime and filesystems of the instance's Docker host (node-exporter). */
    @GET
    @Path("/t/{tenant}/i/{instance}/host-metrics")
    public Views.HostMetrics hostMetrics(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @QueryParam("range") String range) {
        return views.hostMetrics(viewer(tenant, instance), instance, range);
    }

    /** CPU and memory per project and the network of all containers over time (cAdvisor). */
    @GET
    @Path("/t/{tenant}/i/{instance}/container-metrics")
    public PrometheusMetrics.Charts containerMetrics(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @QueryParam("range") String range) {
        return views.containerMetrics(viewer(tenant, instance), instance, range);
    }

    /** Current CPU and memory per project (cAdvisor), and their sum, for the projects table and the overview. */
    @GET
    @Path("/t/{tenant}/i/{instance}/resources")
    public Views.Resources resources(@PathParam("tenant") String tenant, @PathParam("instance") String instance) {
        return views.resources(viewer(tenant, instance), instance);
    }

    /** Log lines of a project in a time window; level may repeat. */
    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}/logs")
    public Views.LogPage projectLogs(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, @QueryParam("context") String context,
            @QueryParam("service") String service, @QueryParam("level") List<String> level,
            @QueryParam("q") String q, @QueryParam("range") String range, @QueryParam("end") String end,
            @QueryParam("limit") Integer limit) {
        var scope = views.logScope(viewer(tenant, instance), instance, project, context, service, level, q);
        return views.logs(scope, range, end, limit);
    }

    /** Lines per level over time (all levels; service and text filter as for the lines), with the deploys. */
    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}/logs/histogram")
    public Views.LogHistogram projectLogHistogram(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @PathParam("project") String project,
            @QueryParam("context") String context, @QueryParam("service") String service,
            @QueryParam("q") String q, @QueryParam("range") String range) {
        var access = viewer(tenant, instance);
        var scope = views.logScope(access, instance, project, context, service, List.of(), q);
        return views.logHistogram(access, scope, range);
    }

    /**
     * Server-sent events: new log lines of a project as they arrive, plus a keep-alive ping. An error element ends
     * the stream (log store unreachable or the stream closed); the browser then stops listening.
     */
    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}/logs/stream")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<Views.LogEvent> projectLogStream(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @PathParam("project") String project,
            @QueryParam("context") String context, @QueryParam("service") String service,
            @QueryParam("level") List<String> level, @QueryParam("q") String q) {
        var scope = views.logScope(viewer(tenant, instance), instance, project, context, service, level, q);
        Multi<Views.LogEvent> lines = logs.tail(scope.instance(), scope.filter())
                .map(l -> new Views.LogEvent("line", l, null))
                .onCompletion().continueWith(new Views.LogEvent("error", null, "The log stream was closed."))
                .onFailure().recoverWithItem(e -> new Views.LogEvent("error", null, e.getMessage()));
        Multi<Views.LogEvent> pings = Multi.createFrom().ticks().every(Duration.ofSeconds(25))
                .map(x -> new Views.LogEvent("ping", null, null));
        return Multi.createBy().merging().streams(lines, pings);
    }

    /** The dashboard's issues of the project in its repository (from the hidden markers). */
    @GET
    @Path("/t/{tenant}/i/{instance}/projects/{project}/issues")
    public Views.IssueList projectIssues(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, @QueryParam("context") String context) {
        return issues.list(viewer(tenant, instance), instance, project, context);
    }

    /** The issue as it would be opened (texts from the template), and the existing issue with the same key. */
    @POST
    @Path("/t/{tenant}/i/{instance}/projects/{project}/issues/preview")
    @Consumes(MediaType.APPLICATION_JSON)
    public Views.IssuePreview previewIssue(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, IssueService.IssueRequest request) {
        return issues.preview(require(tenant, instance, Role.OPERATOR), instance, project, body(request));
    }

    @POST
    @Path("/t/{tenant}/i/{instance}/projects/{project}/issues")
    @Consumes(MediaType.APPLICATION_JSON)
    public Views.IssueResult createIssue(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, IssueService.IssueRequest request) {
        return issues.create(require(tenant, instance, Role.OPERATOR), instance, project, body(request));
    }

    private static IssueService.IssueRequest body(IssueService.IssueRequest request) {
        if (request == null) {
            throw new jakarta.ws.rs.BadRequestException("A JSON body is required");
        }
        return request;
    }

    @POST
    @Path("/t/{tenant}/i/{instance}/projects/{project}/{action}")
    public Views.ActionResult projectAction(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @PathParam("project") String project,
            @PathParam("action") String action, @QueryParam("context") String context,
            @QueryParam("service") String service, @QueryParam("timeout") Integer timeout) {
        return actions.projectAction(require(tenant, instance, Role.OPERATOR), instance, project, action, context,
                service, timeout);
    }

    @DELETE
    @Path("/t/{tenant}/i/{instance}/projects/{project}")
    public Views.ActionResult deleteProject(@PathParam("tenant") String tenant,
            @PathParam("instance") String instance, @PathParam("project") String project,
            @QueryParam("context") String context, @QueryParam("volumes") @DefaultValue("false") boolean volumes,
            @QueryParam("images") @DefaultValue("false") boolean images) {
        return actions.deleteProject(require(tenant, instance, Role.ADMIN), instance, project, context, volumes,
                images);
    }

    @GET
    @Path("/t/{tenant}/i/{instance}/stacks/{stack}")
    public Views.StackView stack(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("stack") String stack, @QueryParam("context") String context) {
        return views.stack(viewer(tenant, instance), instance, stack, context);
    }

    @POST
    @Path("/t/{tenant}/i/{instance}/stacks/{stack}/{action}")
    public Views.ActionResult stackAction(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("stack") String stack, @PathParam("action") String action,
            @QueryParam("context") String context, @QueryParam("service") String service,
            @QueryParam("replicas") Integer replicas) {
        return actions.stackAction(require(tenant, instance, Role.OPERATOR), instance, stack, action, context,
                service, replicas);
    }

    @DELETE
    @Path("/t/{tenant}/i/{instance}/stacks/{stack}")
    public Views.ActionResult deleteStack(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("stack") String stack, @QueryParam("context") String context) {
        return actions.deleteStack(require(tenant, instance, Role.ADMIN), instance, stack, context);
    }

    @POST
    @Path("/t/{tenant}/i/{instance}/jobs/{job}/run")
    public Views.ActionResult runJob(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("job") String job, @QueryParam("context") String context, @QueryParam("stack") String stack) {
        return actions.runJob(require(tenant, instance, Role.OPERATOR), instance, job, context, stack);
    }

    @POST
    @Path("/t/{tenant}/i/{instance}/compact")
    public Views.ActionResult compact(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @QueryParam("repository") String repository, @QueryParam("mode") String mode) {
        return actions.compact(require(tenant, instance, Role.ADMIN), instance, repository, mode);
    }

    @POST
    @Path("/t/{tenant}/repos/{repo}/deploy")
    public Views.ActionResult deploy(@PathParam("tenant") String tenant, @PathParam("repo") String repo,
            @QueryParam("instance") String instance) {
        return actions.deploy(access.require(identity, tenant, Role.OPERATOR), repo, instance);
    }

    /** Server-sent events: which instance or repository of the tenant has new data, plus a keep-alive ping. */
    @GET
    @Path("/t/{tenant}/events")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.APPLICATION_JSON)
    public Multi<LiveEvent> events(@PathParam("tenant") String tenant) {
        Access a = viewer(tenant);
        Multi<LiveEvent> changes = events.stream().filter(e -> views.concerns(a.tenant(), e.type(), e.id()));
        Multi<LiveEvent> pings = Multi.createFrom().ticks().every(Duration.ofSeconds(25))
                .map(x -> new LiveEvent("ping", "", Instant.now()));
        return Multi.createBy().merging().streams(changes, pings);
    }

    private Access viewer(String tenant) {
        return access.require(identity, tenant, Role.VIEWER);
    }

    private Access viewer(String tenant, String instance) {
        return access.require(identity, tenant, instance, Role.VIEWER);
    }

    private Access require(String tenant, String instance, Role role) {
        return access.require(identity, tenant, instance, role);
    }

    // Error mappers of this resource only: the HTML pages keep the default error pages.

    @ServerExceptionMapper
    public Response action(ActionException e) {
        DocoCdException u = e.upstream();
        String message = switch (u.status()) {
            case 401 -> "doco-cd instance " + e.instanceName() + " rejected the dashboard's API key.";
            case 403 -> "The API key of " + e.instanceName() + " lacks the permission " + e.permission()
                    + " (see API_KEYS of the instance).";
            default -> u.getMessage();
        };
        int status = switch (u.status()) {
            case 0 -> 504;
            case 400, 404, 409 -> u.status();
            default -> 502;
        };
        return json(status, new ErrorBody(message, u.status() == 0 ? null : u.status(),
                u.status() == 403 ? e.permission() : null));
    }

    @ServerExceptionMapper
    public Response issueHost(IssueHostException e) {
        return json(e.status() == 0 ? 504 : 502, new ErrorBody(e.getMessage(), e.status() == 0 ? null : e.status(),
                null));
    }

    @ServerExceptionMapper
    public Response upstream(DocoCdException e) {
        return json(e.unreachable() ? 504 : 502, new ErrorBody(e.getMessage(), e.unreachable() ? null : e.status(),
                null));
    }

    @ServerExceptionMapper
    public Response client(ClientErrorException e) {
        int status = e.getResponse().getStatus();
        String message = status == 404 ? "Not found" : e.getMessage();
        return json(status, new ErrorBody(message, null, null));
    }

    private static Response json(int status, ErrorBody body) {
        return Response.status(status).type(MediaType.APPLICATION_JSON).entity(body).build();
    }
}
