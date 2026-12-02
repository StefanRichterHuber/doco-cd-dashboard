package io.github.stefanrichterhuber.dococd.dashboard.doco;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import tools.jackson.databind.JsonNode;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ComposeContainer;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ComposeProject;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Envelope;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PollRequest;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.SyncWindowReport;

/**
 * doco-cd's REST API (https://doco.cd/latest/Endpoints/REST-API/). One client per instance is built by
 * {@link DocoCdClients}; it adds the x-api-key header and turns error responses into {@link DocoCdException}.
 */
@Path("/v1")
@Produces(MediaType.APPLICATION_JSON)
public interface DocoCdApi {

    /** No API key needed. */
    @GET
    @Path("/health")
    Envelope<String> health();

    @GET
    @Path("/api/runs")
    Envelope<List<Run>> runs(@QueryParam("limit") Integer limit, @QueryParam("status") String status,
            @QueryParam("trigger") String trigger);

    @GET
    @Path("/api/run/{jobId}")
    Envelope<Run> run(@PathParam("jobId") String jobId);

    @POST
    @Path("/api/poll/run")
    @Consumes(MediaType.APPLICATION_JSON)
    Envelope<String> poll(@QueryParam("wait") boolean wait, List<PollRequest> configs);

    @GET
    @Path("/api/jobs")
    Envelope<List<ScheduledJob>> jobs(@QueryParam("context") String context, @QueryParam("stack") String stack);

    @POST
    @Path("/api/job/{jobName}/run")
    Envelope<String> runJob(@PathParam("jobName") String jobName, @QueryParam("context") String context,
            @QueryParam("stack") String stack, @QueryParam("wait") boolean wait);

    @GET
    @Path("/api/sync-windows")
    Envelope<SyncWindowReport> syncWindows(@QueryParam("repository") String repository,
            @QueryParam("deployment") String deployment, @QueryParam("context") String context,
            @QueryParam("origin") String origin);

    /** Returns a Run when finished (wait=true), otherwise a message and the job_id to follow. */
    @POST
    @Path("/api/storage/compact")
    Envelope<JsonNode> compact(@QueryParam("repository") String repository, @QueryParam("mode") String mode,
            @QueryParam("wait") boolean wait);

    @GET
    @Path("/api/projects")
    Envelope<List<ComposeProject>> projects(@QueryParam("context") String context, @QueryParam("all") boolean all);

    @GET
    @Path("/api/project/{name}")
    Envelope<List<ComposeContainer>> project(@PathParam("name") String name, @QueryParam("context") String context);

    @DELETE
    @Path("/api/project/{name}")
    Envelope<String> deleteProject(@PathParam("name") String name, @QueryParam("context") String context,
            @QueryParam("volumes") boolean volumes, @QueryParam("images") boolean images);

    /** action: start, stop, restart or recreate; service only for recreate. */
    @POST
    @Path("/api/project/{name}/{action}")
    Envelope<String> projectAction(@PathParam("name") String name, @PathParam("action") String action,
            @QueryParam("context") String context, @QueryParam("timeout") Integer timeout,
            @QueryParam("service") String service);

    /** Stack namespace to its services (moby swarm.Service, kept as JSON). */
    @GET
    @Path("/api/stacks")
    Envelope<Map<String, List<JsonNode>>> stacks(@QueryParam("context") String context);

    @GET
    @Path("/api/stack/{name}")
    Envelope<List<JsonNode>> stack(@PathParam("name") String name, @QueryParam("context") String context);

    @DELETE
    @Path("/api/stack/{name}")
    Envelope<String> deleteStack(@PathParam("name") String name, @QueryParam("context") String context);

    @POST
    @Path("/api/stack/{name}/scale")
    Envelope<String> scaleStack(@PathParam("name") String name, @QueryParam("context") String context,
            @QueryParam("service") String service, @QueryParam("replicas") int replicas,
            @QueryParam("wait") boolean wait);

    /** action: restart or run. */
    @POST
    @Path("/api/stack/{name}/{action}")
    Envelope<String> stackAction(@PathParam("name") String name, @PathParam("action") String action,
            @QueryParam("context") String context, @QueryParam("service") String service);
}
