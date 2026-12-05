package io.github.stefanrichterhuber.dococd.dashboard.web;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.TenantDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdApi;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Envelope;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PollRequest;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.SnapshotStore;
import io.github.stefanrichterhuber.dococd.dashboard.security.AuditLog;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.github.stefanrichterhuber.dococd.dashboard.web.Views.ActionResult;

/**
 * Actions on doco-cd that users start. Each checks the user's role and that the target belongs to the tenant,
 * calls doco-cd with the instance's key, writes an audit line and refreshes the instance afterwards.
 */
@Singleton
public class ActionService {

    public static final Set<String> PROJECT_ACTIONS = Set.of("start", "stop", "restart", "recreate");
    public static final Set<String> STACK_ACTIONS = Set.of("restart", "run");

    private final Registry registry;
    private final DocoCdClients clients;
    private final SnapshotStore snapshots;
    private final InstanceMonitor monitor;
    private final GitRepoProbe git;
    private final AuditLog audit;

    @Inject
    public ActionService(Registry registry, DocoCdClients clients, SnapshotStore snapshots, InstanceMonitor monitor,
            GitRepoProbe git, AuditLog audit) {
        this.registry = registry;
        this.clients = clients;
        this.snapshots = snapshots;
        this.monitor = monitor;
        this.git = git;
        this.audit = audit;
    }

    /** A failed action: what doco-cd said, and the API key permission the call needs. */
    public static class ActionException extends RuntimeException {
        private final DocoCdException cause;
        private final String permission;
        private final String instanceName;

        ActionException(DocoCdException cause, String permission, String instanceName) {
            super(cause.getMessage(), cause);
            this.cause = cause;
            this.permission = permission;
            this.instanceName = instanceName;
        }

        public DocoCdException upstream() {
            return cause;
        }

        public String permission() {
            return permission;
        }

        public String instanceName() {
            return instanceName;
        }
    }

    public ActionResult projectAction(Access a, String instanceId, String project, String action, String context,
            String service, Integer timeout) {
        if (!PROJECT_ACTIONS.contains(action)) {
            throw new NotFoundException();
        }
        require(a, Role.OPERATOR);
        InstanceDef def = instance(instanceId);
        String ctx = context(def, context);
        requireProject(a.tenant(), instanceId, project, ctx);
        return run(a, def, "project." + action, project, "projects:control",
                () -> clients.action(instanceId).projectAction(project, action, ctx, timeout,
                        "recreate".equals(action) ? blankToNull(service) : null));
    }

    public ActionResult deleteProject(Access a, String instanceId, String project, String context, boolean volumes,
            boolean images) {
        require(a, Role.ADMIN);
        InstanceDef def = instance(instanceId);
        String ctx = context(def, context);
        requireProject(a.tenant(), instanceId, project, ctx);
        return run(a, def, "project.delete", project + " (volumes=" + volumes + ", images=" + images + ")",
                "projects:delete", () -> clients.action(instanceId).deleteProject(project, ctx, volumes, images));
    }

    public ActionResult stackAction(Access a, String instanceId, String stack, String action, String context,
            String service, Integer replicas) {
        require(a, Role.OPERATOR);
        InstanceDef def = instance(instanceId);
        String ctx = context(def, context);
        requireStack(a.tenant(), instanceId, stack, service);
        DocoCdApi api = clients.action(instanceId);
        if ("scale".equals(action)) {
            if (replicas == null || replicas < 0) {
                throw new BadRequestException("replicas must be 0 or more");
            }
            return run(a, def, "stack.scale", stack + (service == null ? "" : "/" + service) + " to " + replicas,
                    "stacks:control", () -> api.scaleStack(stack, ctx, blankToNull(service), replicas, true));
        }
        if (!STACK_ACTIONS.contains(action)) {
            throw new NotFoundException();
        }
        return run(a, def, "stack." + action, stack + (service == null ? "" : "/" + service), "stacks:control",
                () -> api.stackAction(stack, action, ctx, blankToNull(service)));
    }

    public ActionResult deleteStack(Access a, String instanceId, String stack, String context) {
        require(a, Role.ADMIN);
        InstanceDef def = instance(instanceId);
        String ctx = context(def, context);
        requireStack(a.tenant(), instanceId, stack, null);
        return run(a, def, "stack.delete", stack, "stacks:delete",
                () -> clients.action(instanceId).deleteStack(stack, ctx));
    }

    public ActionResult runJob(Access a, String instanceId, String job, String context, String stack) {
        require(a, Role.OPERATOR);
        InstanceDef def = instance(instanceId);
        String ctx = context(def, context);
        InstanceSnapshot s = snapshots.get(instanceId);
        boolean visible = TenantViews.jobs(a.tenant(), s).stream()
                .anyMatch(j -> job.equals(j.name()) && (stack == null || stack.equals(j.stack())));
        if (!visible && a.tenant().restricted()) {
            throw new NotFoundException();
        }
        return run(a, def, "job.run", job, "jobs:trigger",
                () -> clients.action(instanceId).runJob(job, ctx, blankToNull(stack), false));
    }

    /** Polls the repository once on the instance (doco-cd deploys what changed); returns the run to follow. */
    public ActionResult deploy(Access a, String repoId, String instanceId) {
        require(a, Role.OPERATOR);
        TenantDef t = a.tenant();
        if (!t.repositoryActions()) {
            throw new NotFoundException();
        }
        RepoDef repo = registry.repositoriesOf(t).stream().filter(r -> r.id().equals(repoId)).findFirst()
                .orElseThrow(NotFoundException::new);
        if (!registry.deployTargets(t, repo).contains(instanceId)) {
            throw new NotFoundException();
        }
        InstanceDef def = instance(instanceId);
        ActionResult result = run(a, def, "repository.deploy", repo.repoName(), "poll:trigger",
                () -> clients.action(instanceId)
                        .poll(false, List.of(new PollRequest(repo.url(), repo.reference().orElse(null)))));
        Thread.startVirtualThread(() -> git.probeAndStore(repo));
        return result;
    }

    /** Compacts the Git mirrors of the instance, or only of one repository. */
    public ActionResult compact(Access a, String instanceId, String repoId, String mode) {
        require(a, Role.ADMIN);
        if (!a.tenant().repositoryActions()) {
            throw new NotFoundException();
        }
        InstanceDef def = instance(instanceId);
        String repository = null;
        if (repoId != null && !repoId.isBlank()) {
            repository = registry.repositoriesOf(a.tenant()).stream().filter(r -> r.id().equals(repoId))
                    .findFirst().orElseThrow(NotFoundException::new).repoName();
        } else if (a.tenant().restricted()) {
            throw new BadRequestException("choose a repository: this tenant may only compact its own mirrors");
        }
        if (mode != null && !mode.isBlank() && !Set.of("repack", "copy").contains(mode)) {
            throw new BadRequestException("mode must be repack or copy");
        }
        String repo = repository;
        String m = blankToNull(mode);
        return run(a, def, "mirrors.compact", repo == null ? "all mirrors" : repo, "mirrors:compact", () -> {
            Envelope<?> e = clients.action(instanceId).compact(repo, m, false);
            return new Envelope<>(e.content() == null ? null : String.valueOf(e.content()), e.jobId(), e.error());
        });
    }

    private ActionResult run(Access a, InstanceDef def, String action, String target, String permission,
            Supplier<Envelope<String>> call) {
        try {
            Envelope<String> e = DocoCdClients.call(def.name(), call);
            String message = e.content() == null || e.content().isBlank() ? "done" : e.content();
            audit.record(a, def.id(), action, target, "ok");
            return new ActionResult(true, message, e.jobId(), def.id());
        } catch (DocoCdException e) {
            audit.record(a, def.id(), action, target, "failed: " + e.getMessage());
            throw new ActionException(e, permission, def.name());
        } finally {
            monitor.refreshSoon(def.id());
        }
    }

    private static void require(Access a, Role role) {
        if (!a.can(role)) {
            throw new jakarta.ws.rs.ForbiddenException("This needs the role " + role.name().toLowerCase() + ".");
        }
    }

    private InstanceDef instance(String id) {
        return registry.instance(id).orElseThrow(NotFoundException::new);
    }

    private static String context(InstanceDef def, String context) {
        if (context == null || context.isBlank()) {
            return def.contexts().getFirst();
        }
        if (!def.contexts().contains(context)) {
            throw new NotFoundException();
        }
        return context;
    }

    /** Restricted tenants may only act on their projects (of their repositories, matching their labels). */
    private void requireProject(TenantDef t, String instanceId, String project, String context) {
        if (!t.restricted()) {
            return;
        }
        boolean visible = TenantViews.projects(t, snapshots.get(instanceId)).stream()
                .anyMatch(p -> p.name().equals(project) && p.context().equals(context));
        if (!visible) {
            throw new NotFoundException();
        }
    }

    private void requireStack(TenantDef t, String instanceId, String stack, String service) {
        if (!t.restricted()) {
            return;
        }
        var services = TenantViews.stacks(t, snapshots.get(instanceId)).stream()
                .filter(s -> stack.equals(s.stack())).toList();
        if (services.isEmpty() || service != null && !service.isBlank()
                && services.stream().noneMatch(s -> service.equals(s.name()))) {
            throw new NotFoundException();
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
