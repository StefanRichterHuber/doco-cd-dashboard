package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.util.Set;

import io.smallrye.config.ConfigSourceInterceptor;
import io.smallrye.config.ConfigSourceInterceptorContext;
import io.smallrye.config.ConfigValue;

/**
 * Derives settings from dashboard.auth.mode, so that one setting is enough. Registered in META-INF/services; sees every
 * configuration source, including the YAML file and the environment (DASHBOARD_AUTH_MODE).
 * <p>
 * With mode none:
 * <ul>
 * <li>OpenID Connect is off. Without it, Quarkus would still require quarkus.oidc.auth-server-url.</li>
 * <li>The defaults for a reverse proxy with HTTPS change to those for plain HTTP on a private network: the CSRF cookie
 * also works without HTTPS, and X-Forwarded headers are not trusted (no client could then fake its address in the
 * audit log). A value set explicitly (environment, system property, the YAML file) still wins, e.g. behind a
 * proxy.</li>
 * </ul>
 */
public class AuthModeInterceptor implements ConfigSourceInterceptor {

    static final String OIDC_ENABLED = "quarkus.oidc.tenant-enabled";
    static final String CSRF_COOKIE_SECURE = "quarkus.rest-csrf.cookie-force-secure";
    static final String PROXY_FORWARDING = "quarkus.http.proxy.proxy-address-forwarding";
    static final String MODE = "dashboard.auth.mode";

    /** The ordinal of the application.properties in the jar: values from there are defaults, not explicit. */
    static final int DEFAULTS_ORDINAL = 250;

    private static final Set<String> PLAIN_HTTP_DEFAULTS = Set.of(CSRF_COOKIE_SECURE, PROXY_FORWARDING);
    private static final String SOURCE = "dashboard.auth.mode=none";

    @Override
    public ConfigValue getValue(ConfigSourceInterceptorContext context, String name) {
        ConfigValue value = context.proceed(name);
        if (!OIDC_ENABLED.equals(name) && !PLAIN_HTTP_DEFAULTS.contains(name)) {
            return value;
        }
        if (!noLogin(context)) {
            return value;
        }
        if (PLAIN_HTTP_DEFAULTS.contains(name) && value != null
                && value.getConfigSourceOrdinal() > DEFAULTS_ORDINAL) {
            return value;
        }
        return ConfigValue.builder().withName(name).withValue("false").withConfigSourceName(SOURCE).build();
    }

    private static boolean noLogin(ConfigSourceInterceptorContext context) {
        ConfigValue mode = context.proceed(MODE);
        return mode != null && mode.getValue() != null && "none".equalsIgnoreCase(mode.getValue().strip());
    }
}
