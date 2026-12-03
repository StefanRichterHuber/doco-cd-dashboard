package io.github.stefanrichterhuber.dococd.dashboard.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

class AuthModeInterceptorTest {

    static Optional<String> oidcEnabled(Map<String, String> properties) {
        return value(AuthModeInterceptor.OIDC_ENABLED, properties, Map.of());
    }

    /** A value with the given defaults (as application.properties) and explicit settings (as the environment). */
    static Optional<String> value(String name, Map<String, String> defaults, Map<String, String> explicit) {
        SmallRyeConfig config = new SmallRyeConfigBuilder().withInterceptors(new AuthModeInterceptor())
                .withSources(new PropertiesConfigSource(defaults, "application.properties", 250),
                        new PropertiesConfigSource(explicit, "environment", 300))
                .build();
        return config.getOptionalValue(name, String.class);
    }

    @Test
    void withoutLoginOidcIsOff() {
        assertEquals(Optional.of("false"), oidcEnabled(Map.of("dashboard.auth.mode", "none")));
        assertEquals(Optional.of("false"), oidcEnabled(Map.of("dashboard.auth.mode", " NONE ")));
        // also when something enabled it: the mode decides
        assertEquals(Optional.of("false"),
                oidcEnabled(Map.of("dashboard.auth.mode", "none", "quarkus.oidc.tenant-enabled", "true")));
    }

    @Test
    void withOidcNothingChanges() {
        assertTrue(oidcEnabled(Map.of()).isEmpty());
        assertTrue(oidcEnabled(Map.of("dashboard.auth.mode", "oidc")).isEmpty());
        Map<String, String> off = new HashMap<>(Map.of("quarkus.oidc.tenant-enabled", "false"));
        assertEquals(Optional.of("false"), oidcEnabled(off));
    }

    static final Map<String, String> PROXY_DEFAULTS = Map.of(AuthModeInterceptor.CSRF_COOKIE_SECURE, "true",
            AuthModeInterceptor.PROXY_FORWARDING, "true");

    @Test
    void withoutLoginTheDefaultsAreForPlainHttp() {
        Map<String, String> defaults = new HashMap<>(PROXY_DEFAULTS);
        defaults.put("dashboard.auth.mode", "none");
        for (String name : PROXY_DEFAULTS.keySet()) {
            assertEquals(Optional.of("false"), value(name, defaults, Map.of()), name);
            // also when nothing sets it at all
            assertEquals(Optional.of("false"), value(name, Map.of(), Map.of("dashboard.auth.mode", "none")), name);
        }
    }

    @Test
    void withoutLoginExplicitSettingsStillWin() {
        for (String name : PROXY_DEFAULTS.keySet()) {
            assertEquals(Optional.of("true"),
                    value(name, PROXY_DEFAULTS, Map.of("dashboard.auth.mode", "none", name, "true")), name);
        }
    }

    @Test
    void withLoginTheProxyDefaultsStay() {
        for (String name : PROXY_DEFAULTS.keySet()) {
            assertEquals(Optional.of("true"), value(name, PROXY_DEFAULTS, Map.of()), name);
            assertEquals(Optional.of("true"), value(name, PROXY_DEFAULTS, Map.of("dashboard.auth.mode", "oidc")), name);
        }
    }
}
