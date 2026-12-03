package io.github.stefanrichterhuber.dococd.dashboard.security;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.TenantDef;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Who may do what in which tenant. A user's groups (OIDC groups or roles, as SecurityIdentity roles) are matched
 * against the tenant's role mapping; the highest role wins, and dashboard.admin-groups are admin everywhere.
 * Tenants a user does not belong to answer 404, so their existence is not revealed. With dashboard.auth.mode none,
 * every request has the configured anonymous role in every tenant.
 */
@Singleton
public class TenantAccess {

    private final Registry registry;

    @Inject
    public TenantAccess(Registry registry) {
        this.registry = registry;
    }

    public boolean globalAdmin(SecurityIdentity identity) {
        if (NoLoginAuthenticationMechanism.noLogin(identity)) {
            return registry.anonymousRole().map(r -> r == Role.ADMIN).orElse(false);
        }
        return !identity.isAnonymous() && registry.adminGroups().stream().anyMatch(identity.getRoles()::contains);
    }

    public Optional<Role> role(SecurityIdentity identity, TenantDef tenant) {
        if (identity.isAnonymous()) {
            return Optional.empty();
        }
        if (NoLoginAuthenticationMechanism.noLogin(identity)) {
            // without login: everyone has the same role everywhere (empty when login is required after all)
            return registry.anonymousRole();
        }
        if (globalAdmin(identity)) {
            return Optional.of(Role.ADMIN);
        }
        Set<String> groups = identity.getRoles();
        if (tenant.adminGroups().stream().anyMatch(groups::contains)) {
            return Optional.of(Role.ADMIN);
        }
        if (tenant.operatorGroups().stream().anyMatch(groups::contains)) {
            return Optional.of(Role.OPERATOR);
        }
        if (tenant.viewerGroups().stream().anyMatch(groups::contains)) {
            return Optional.of(Role.VIEWER);
        }
        return Optional.empty();
    }

    /** The tenants the user belongs to, with the user's role, in configuration order. */
    public Map<TenantDef, Role> tenants(SecurityIdentity identity) {
        Map<TenantDef, Role> result = new LinkedHashMap<>();
        for (TenantDef t : registry.tenants()) {
            role(identity, t).ifPresent(r -> result.put(t, r));
        }
        return result;
    }

    /** A tenant and the user's role in it, if the user has at least the given role; 404 / 403 otherwise. */
    public Access require(SecurityIdentity identity, String tenantId, Role min) {
        TenantDef tenant = registry.tenant(tenantId).orElseThrow(NotFoundException::new);
        Role role = role(identity, tenant).orElseThrow(NotFoundException::new);
        if (!role.atLeast(min)) {
            throw new ForbiddenException("This needs the role " + min.name().toLowerCase() + " in tenant "
                    + tenant.name() + "; you are " + role.name().toLowerCase() + ".");
        }
        return new Access(tenant, role, identity);
    }

    /** As {@link #require(SecurityIdentity, String, Role)}, and the instance must belong to the tenant (404). */
    public Access require(SecurityIdentity identity, String tenantId, String instanceId, Role min) {
        Access access = require(identity, tenantId, min);
        if (!access.tenant().instances().contains(instanceId)) {
            throw new NotFoundException();
        }
        return access;
    }

    public InstanceDef instance(String id) {
        return registry.instance(id).orElseThrow(NotFoundException::new);
    }

    /** A user's access to a tenant. */
    public record Access(TenantDef tenant, Role role, SecurityIdentity identity) {

        public String user() {
            return identity.getPrincipal() == null ? "anonymous" : identity.getPrincipal().getName();
        }

        public boolean can(Role min) {
            return role.atLeast(min);
        }
    }
}
