package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.Me;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.TenantRef;
import io.quarkus.qute.CheckedTemplate;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import tools.jackson.databind.ObjectMapper;

/**
 * The HTML pages: a Qute layout (navigation, tenant switcher, user menu) around one Lit component per page. Each
 * page carries its first data as JSON, so it shows without waiting for a request; after that the components
 * follow server-sent events.
 */
@Path("/")
@Authenticated
@Produces(MediaType.TEXT_HTML)
public class PageResource {

    /** A link in the breadcrumb. */
    public record Crumb(String label, String href) {
    }

    /**
     * What the layout needs. active is the navigation entry (overview, runs, repos, connections or an instance id),
     * component the custom element of the page and attrs its attributes. repos: whether the tenant has repositories
     * (otherwise the navigation leaves them out).
     */
    public record Page(String title, Me me, TenantRef tenant, List<Views.InstanceRef> instances, String active,
            List<Crumb> crumbs, String component, List<Attr> attrs, String initial, boolean admin, boolean repos) {
    }

    public record Attr(String name, String value) {
    }

    @CheckedTemplate(requireTypeSafeExpressions = false)
    static class Templates {
        static native TemplateInstance page(Page page);

        static native TemplateInstance noAccess(Me me);

        static native TemplateInstance chooser(Me me);
    }

    @Inject
    SecurityIdentity identity;

    @Inject
    TenantAccess access;

    @Inject
    TenantViews views;

    @Inject
    Registry registry;

    @Inject
    ObjectMapper mapper;

    @GET
    public Response index() {
        Me me = views.me(identity);
        if (me.tenants().size() == 1) {
            return Response.seeOther(URI.create("t/" + me.tenants().getFirst().id())).build();
        }
        TemplateInstance page = me.tenants().isEmpty() ? Templates.noAccess(me) : Templates.chooser(me);
        return Response.ok(page).build();
    }

    @GET
    @Path("t/{tenant}")
    public TemplateInstance overview(@PathParam("tenant") String tenant) {
        Access a = access.require(identity, tenant, Role.VIEWER);
        return page(a, "Overview", "overview", List.of(), "dcd-overview", List.of(), views.overview(a));
    }

    @GET
    @Path("t/{tenant}/runs")
    public TemplateInstance runs(@PathParam("tenant") String tenant) {
        Access a = access.require(identity, tenant, Role.VIEWER);
        return page(a, "Runs", "runs", List.of(new Crumb("Runs", null)), "dcd-runs-page", List.of(), views.runs(a));
    }

    @GET
    @Path("t/{tenant}/repos")
    public TemplateInstance repos(@PathParam("tenant") String tenant) {
        Access a = access.require(identity, tenant, Role.VIEWER);
        return page(a, "Repositories", "repos", List.of(new Crumb("Repositories", null)), "dcd-repos-page",
                List.of(), views.repos(a));
    }

    @GET
    @Path("t/{tenant}/connections")
    public TemplateInstance connections(@PathParam("tenant") String tenant) {
        Access a = access.require(identity, tenant, Role.ADMIN);
        return page(a, "Connections", "connections", List.of(new Crumb("Connections", null)),
                "dcd-connections-page", List.of(), views.connections(a));
    }

    @GET
    @Path("t/{tenant}/i/{instance}")
    public TemplateInstance instance(@PathParam("tenant") String tenant, @PathParam("instance") String instance) {
        Access a = access.require(identity, tenant, instance, Role.VIEWER);
        var view = views.instance(a, instance);
        return page(a, view.instance().name(), instance,
                List.of(new Crumb(view.instance().name(), null)), "dcd-instance-page",
                List.of(new Attr("instance", instance)), view);
    }

    @GET
    @Path("t/{tenant}/i/{instance}/projects/{project}")
    public TemplateInstance project(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("project") String project, @QueryParam("context") String context) {
        Access a = access.require(identity, tenant, instance, Role.VIEWER);
        var view = views.project(a, instance, project, context);
        List<Attr> attrs = new ArrayList<>(List.of(new Attr("instance", instance), new Attr("project", project)));
        attrs.add(new Attr("context", view.project().context()));
        return page(a, project, instance,
                List.of(new Crumb(view.instance().name(), "t/" + tenant + "/i/" + instance),
                        new Crumb("Project " + project, null)),
                "dcd-project-page", attrs, view);
    }

    @GET
    @Path("t/{tenant}/i/{instance}/stacks/{stack}")
    public TemplateInstance stack(@PathParam("tenant") String tenant, @PathParam("instance") String instance,
            @PathParam("stack") String stack, @QueryParam("context") String context) {
        Access a = access.require(identity, tenant, instance, Role.VIEWER);
        var view = views.stack(a, instance, stack, context);
        List<Attr> attrs = new ArrayList<>(List.of(new Attr("instance", instance), new Attr("stack", stack)));
        if (context != null) {
            attrs.add(new Attr("context", context));
        }
        return page(a, stack, instance,
                List.of(new Crumb(view.instance().name(), "t/" + tenant + "/i/" + instance),
                        new Crumb("Stack " + stack, null)),
                "dcd-stack-page", attrs, view);
    }

    private TemplateInstance page(Access a, String title, String active, List<Crumb> crumbs, String component,
            List<Attr> attrs, Object initial) {
        Me me = views.me(identity);
        List<Attr> all = new ArrayList<>();
        all.add(new Attr("tenant", a.tenant().id()));
        all.addAll(attrs);
        List<Views.InstanceRef> instances = a.tenant().instances().stream()
                .map(id -> new Views.InstanceRef(id, access.instance(id).name())).toList();
        return Templates.page(new Page(title, me, TenantViews.ref(a), instances, active, crumbs, component, all,
                scriptJson(initial), a.can(Role.ADMIN), !registry.repositoriesOf(a.tenant()).isEmpty()));
    }

    /** JSON that is safe inside a script element: no "</script>", no HTML comment or CDATA markers. */
    String scriptJson(Object value) {
        return mapper.writeValueAsString(value).replace("<", "\\u003c").replace(">", "\\u003e")
                .replace("&", "\\u0026").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }
}
