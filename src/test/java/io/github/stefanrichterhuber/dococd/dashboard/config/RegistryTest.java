package io.github.stefanrichterhuber.dococd.dashboard.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.runtime.configuration.DurationConverter;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;

class RegistryTest {

    static Registry registry(Map<String, String> properties) {
        var config = new SmallRyeConfigBuilder()
                .withMapping(DashboardConfig.class)
                .withConverter(Duration.class, 100, new DurationConverter())
                .withSources(new PropertiesConfigSource(properties, "test", 100))
                .build()
                .getConfigMapping(DashboardConfig.class);
        return new Registry(config);
    }

    static Map<String, String> valid() {
        Map<String, String> p = new HashMap<>();
        p.put("dashboard.instances.a.url", "https://cd.example.com/");
        p.put("dashboard.instances.a.api-key", "key");
        p.put("dashboard.repositories.app.url", "https://github.com/acme/app.git");
        p.put("dashboard.repositories.app.auth.token", "ghp_x");
        p.put("dashboard.tenants.acme.instances", "a");
        p.put("dashboard.tenants.acme.repositories", "app");
        p.put("dashboard.tenants.acme.roles.viewer", "dev");
        return p;
    }

    @Test
    void loadsAValidConfiguration() {
        Registry r = registry(valid());
        assertEquals("https://cd.example.com", r.instance("a").orElseThrow().url().toString());
        var tenant = r.tenant("acme").orElseThrow();
        assertTrue(tenant.restricted());
        assertTrue(tenant.coversRepository("github.com/acme/app"));
        assertTrue(tenant.coversRepository("git@github.com:acme/app.git"));
        assertFalse(tenant.coversRepository("github.com/acme/other"));
        assertFalse(tenant.coversRepository(null));
        assertEquals("ghp_x", r.repository("app").orElseThrow().token().orElseThrow());
        assertEquals(java.util.List.of("a"), r.deployTargets(tenant, r.repository("app").orElseThrow()));
    }

    @Test
    void readsSecretsFromFiles(@TempDir Path dir) throws Exception {
        Path key = dir.resolve("key");
        Files.writeString(key, "from-file\n");
        Map<String, String> p = valid();
        p.remove("dashboard.instances.a.api-key");
        p.put("dashboard.instances.a.api-key-file", key.toString());
        assertEquals("from-file", registry(p).instance("a").orElseThrow().apiKey());
    }

    @Test
    void reportsAllProblemsAtOnce() {
        Map<String, String> p = valid();
        p.put("dashboard.instances.a.url", "ftp://nope");
        p.put("dashboard.instances.a.api-key-file", "/does/not/exist");
        p.put("dashboard.repositories.app.url", "http://plain.example.com/app.git");
        p.put("dashboard.tenants.acme.instances", "a,ghost");
        p.put("dashboard.tenants.acme.repositories", "app,missing");
        var e = assertThrows(ConfigurationException.class, () -> registry(p));
        String m = e.getMessage();
        assertTrue(m.contains("dashboard.instances.a.url must be an absolute http(s) URL"), m);
        assertTrue(m.contains("mutually exclusive"), m);
        assertTrue(m.contains("refusing to send a token over a non-HTTPS URL"), m);
        assertTrue(m.contains("unknown instance 'ghost'"), m);
        assertTrue(m.contains("unknown repository 'missing'"), m);
    }

    @Test
    void requiresAKeyAndSomeRole() {
        Map<String, String> p = valid();
        p.remove("dashboard.instances.a.api-key");
        p.remove("dashboard.tenants.acme.roles.viewer");
        var e = assertThrows(ConfigurationException.class, () -> registry(p));
        assertTrue(e.getMessage().contains("api-key or api-key-file is required"), e.getMessage());
        assertTrue(e.getMessage().contains("no group is granted any role"), e.getMessage());
    }

    @Test
    void masksSecretLookingLabels() {
        Registry r = registry(valid());
        assertTrue(r.masked("shop.db_password"));
        assertTrue(r.masked("APP_API_KEY"));
        assertFalse(r.masked("com.docker.compose.service"));
    }

    @Test
    void anEmptyConfigurationIsAnError() {
        var e = assertThrows(ConfigurationException.class, () -> registry(new HashMap<>()));
        assertTrue(e.getMessage().contains("no doco-cd instance (dashboard.instances) is configured"), e.getMessage());
    }

    @Test
    void aLogStoreIsOptionalAndValidated() {
        assertTrue(registry(valid()).instance("a").orElseThrow().logs().isEmpty());
        Map<String, String> p = valid();
        p.put("dashboard.instances.a.logs.url", "http://victorialogs:9428/");
        p.put("dashboard.instances.a.logs.host", " pi ");
        var logs = registry(p).instance("a").orElseThrow().logs().orElseThrow();
        assertEquals("http://victorialogs:9428", logs.url().toString());
        assertEquals("pi", logs.host());

        p.put("dashboard.instances.a.logs.url", "victorialogs:9428");
        p.put("dashboard.instances.a.logs.host", " ");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.instances.a.logs.url must be an absolute http(s) URL"), m);
        assertTrue(m.contains("dashboard.instances.a.logs.host must not be empty"), m);
    }
}
