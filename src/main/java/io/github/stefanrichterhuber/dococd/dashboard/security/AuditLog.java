package io.github.stefanrichterhuber.dococd.dashboard.security;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.security.TenantAccess.Access;

/**
 * One log line per action a user started (category "audit"): who, in which tenant, on which instance, what, and
 * the outcome. Route the category to its own handler to keep an audit trail.
 */
@Singleton
public class AuditLog {

    private static final Logger LOG = Logger.getLogger("audit");

    public void record(Access access, String instance, String action, String target, String outcome) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user", access.user());
        fields.put("tenant", access.tenant().id());
        fields.put("instance", instance);
        fields.put("action", action);
        fields.put("target", target);
        fields.put("outcome", outcome);
        StringBuilder line = new StringBuilder();
        fields.forEach((k, v) -> line.append(k).append('=').append(quote(v)).append(' '));
        LOG.info(line.toString().strip());
    }

    private static String quote(String v) {
        if (v == null) {
            return "-";
        }
        String clean = v.replaceAll("[\\r\\n]+", " ");
        return clean.matches("[\\w./:@-]+") ? clean : '"' + clean.replace("\"", "'") + '"';
    }
}
