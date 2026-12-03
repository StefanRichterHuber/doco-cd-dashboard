package io.github.stefanrichterhuber.dococd.dashboard.security;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.enterprise.context.ContextNotActiveException;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;

/**
 * One log line per action a user started (category "audit"): who, in which tenant, on which instance, what, and
 * the outcome. Route the category to its own handler to keep an audit trail. Without login (dashboard.auth.mode none)
 * everyone is "anonymous", so the client's address is added.
 */
@Singleton
public class AuditLog {

    private static final Logger LOG = Logger.getLogger("audit");

    /** Identity attribute with why an action ran without a user, e.g. the alert that started a reaction. */
    public static final String REASON = "dashboard.reason";

    private final Instance<CurrentVertxRequest> request;

    @Inject
    public AuditLog(Instance<CurrentVertxRequest> request) {
        this.request = request;
    }

    public void record(Access access, String instance, String action, String target, String outcome) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user", access.user());
        if (NoLoginAuthenticationMechanism.noLogin(access.identity())) {
            fields.put("address", address());
        }
        fields.put("tenant", access.tenant().id());
        fields.put("instance", instance);
        fields.put("action", action);
        fields.put("target", target);
        fields.put("outcome", outcome);
        Object reason = access.identity() == null ? null : access.identity().getAttribute(REASON);
        if (reason != null) {
            fields.put("reason", reason.toString());
        }
        StringBuilder line = new StringBuilder();
        fields.forEach((k, v) -> line.append(k).append('=').append(quote(v)).append(' '));
        LOG.info(line.toString().strip());
    }

    /** The client's address (from forwarded headers when proxy forwarding is on), or null outside a request. */
    private String address() {
        try {
            var current = request.get().getCurrent();
            return current == null || current.request().remoteAddress() == null ? null
                    : current.request().remoteAddress().hostAddress();
        } catch (ContextNotActiveException e) {
            return null;
        }
    }

    private static String quote(String v) {
        if (v == null) {
            return "-";
        }
        String clean = v.replaceAll("[\\r\\n]+", " ");
        return clean.matches("[\\w./:@-]+") ? clean : '"' + clean.replace("\"", "'") + '"';
    }
}
