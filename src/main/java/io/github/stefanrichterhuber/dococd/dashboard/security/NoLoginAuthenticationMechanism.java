package io.github.stefanrichterhuber.dococd.dashboard.security;

import java.util.Set;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;

/**
 * With dashboard.auth.mode none: every request is "anonymous", without login, and TenantAccess gives it the configured
 * anonymous role. With OIDC (the default) this mechanism does nothing and OIDC authenticates as before.
 */
@Singleton
public class NoLoginAuthenticationMechanism implements HttpAuthenticationMechanism {

    /** The user name of every request without login. */
    public static final String USER = "anonymous";
    /** Identity attribute that marks a request without login. */
    public static final String NO_LOGIN = "dashboard.no-login";

    private final boolean enabled;
    private final SecurityIdentity identity;

    @Inject
    public NoLoginAuthenticationMechanism(Registry registry) {
        this.enabled = registry.anonymousRole().isPresent();
        this.identity = QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal(USER))
                .addAttribute(NO_LOGIN, Boolean.TRUE).build();
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviderManager) {
        return enabled ? Uni.createFrom().item(identity) : Uni.createFrom().nullItem();
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        return Uni.createFrom().nullItem();
    }

    @Override
    public Uni<Boolean> sendChallenge(RoutingContext context) {
        return Uni.createFrom().item(Boolean.FALSE);
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return Set.of();
    }

    @Override
    public int getPriority() {
        // before OIDC, so OIDC never redirects to a login page without login
        return DEFAULT_PRIORITY + 1000;
    }

    /** Whether the identity is a request without login. */
    public static boolean noLogin(SecurityIdentity identity) {
        return identity != null && Boolean.TRUE.equals(identity.getAttribute(NO_LOGIN));
    }
}
