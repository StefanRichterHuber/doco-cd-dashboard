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

public class RegistryTest {

    public static Registry registry(Map<String, String> properties) {
        var config = new SmallRyeConfigBuilder()
                .withMapping(DashboardConfig.class)
                .withConverter(Duration.class, 100, new DurationConverter())
                .withSources(new PropertiesConfigSource(properties, "test", 100))
                .build()
                .getConfigMapping(DashboardConfig.class);
        return new Registry(config);
    }

    public static Map<String, String> valid() {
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

    @Test
    void aPrometheusConnectionIsOptionalAndValidated() {
        assertTrue(registry(valid()).instance("a").orElseThrow().prometheus().isEmpty());
        Map<String, String> p = valid();
        p.put("dashboard.instances.a.prometheus.url", "http://homeautomata:9090/");
        p.put("dashboard.instances.a.prometheus.labels.host", "fileserver");
        var prometheus = registry(p).instance("a").orElseThrow().prometheus().orElseThrow();
        assertEquals("http://homeautomata:9090", prometheus.url().toString());
        assertEquals(Map.of("host", "fileserver"), prometheus.labels());

        p.put("dashboard.instances.a.prometheus.url", "homeautomata:9090");
        p.put("dashboard.instances.a.prometheus.labels.\"1host\"", "x");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.instances.a.prometheus.url must be an absolute http(s) URL"), m);
        assertTrue(m.contains("dashboard.instances.a.prometheus.labels: '1host' is not a valid label name"), m);
    }

    @Test
    void thePrometheusLabelsOfTheEnvironmentInstanceAreAList() {
        Map<String, String> p = new HashMap<>();
        p.put("dashboard.auth.mode", "none");
        p.put("dashboard.doco-cd.url", "http://192.168.1.10:8090/");
        p.put("dashboard.doco-cd.api-key", "key");
        p.put("dashboard.doco-cd.prometheus-url", "http://prometheus:9090");
        p.put("dashboard.doco-cd.prometheus-labels", " host = fileserver, env=prod ,");
        var prometheus = registry(p).instance(Registry.ENV_INSTANCE).orElseThrow().prometheus().orElseThrow();
        assertEquals(Map.of("host", "fileserver", "env", "prod"), prometheus.labels());

        p.put("dashboard.doco-cd.prometheus-labels", "fileserver");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("DOCO_CD_PROMETHEUS_LABELS must be name=value pairs separated by commas: fileserver"), m);
    }

    @Test
    void theContainerLabelNamesDefaultToCAdvisorsAndAreValidated() {
        Map<String, String> p = valid();
        p.put("dashboard.instances.a.prometheus.url", "http://prometheus:9090");
        var prometheus = registry(p).instance("a").orElseThrow().prometheus().orElseThrow();
        assertEquals("container_label_com_docker_compose_project", prometheus.projectLabel());
        assertEquals("container_label_com_docker_compose_service", prometheus.serviceLabel());

        p.put("dashboard.instances.a.prometheus.container-labels.project", "project");
        assertEquals("project", registry(p).instance("a").orElseThrow().prometheus().orElseThrow().projectLabel());

        p.put("dashboard.instances.a.prometheus.container-labels.service", "compose.service");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.instances.a.prometheus.container-labels.service: 'compose.service' is not a "
                + "valid label name"), m);
    }

    @Test
    void theContainerLabelNamesOfTheEnvironmentInstanceAreAList() {
        Map<String, String> p = new HashMap<>();
        p.put("dashboard.auth.mode", "none");
        p.put("dashboard.doco-cd.url", "http://192.168.1.10:8090/");
        p.put("dashboard.doco-cd.api-key", "key");
        p.put("dashboard.doco-cd.prometheus-url", "http://prometheus:9090");
        p.put("dashboard.doco-cd.prometheus-container-labels", "service=svc");
        var prometheus = registry(p).instance(Registry.ENV_INSTANCE).orElseThrow().prometheus().orElseThrow();
        assertEquals("container_label_com_docker_compose_project", prometheus.projectLabel());
        assertEquals("svc", prometheus.serviceLabel());

        p.put("dashboard.doco-cd.prometheus-container-labels", "stack=s");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("DOCO_CD_PROMETHEUS_CONTAINER_LABELS knows project and service, not stack"), m);
    }

    @Test
    void issueSettingsAreDerivedFromTheCloneUrl() {
        assertTrue(registry(valid()).repository("app").orElseThrow().issues().isEmpty());
        Map<String, String> p = valid();
        p.put("dashboard.repositories.app.issues.token", "write");
        p.put("dashboard.repositories.gl.url", "git@gitlab.com:group/sub/app.git");
        p.put("dashboard.repositories.gl.issues.token", "write");
        p.put("dashboard.repositories.gt.url", "https://git.example.com/acme/app.git");
        p.put("dashboard.repositories.gt.issues.type", "gitea");
        p.put("dashboard.repositories.gt.issues.token", "write");
        p.put("dashboard.repositories.gt.issues.by-type.alert", "bot-fix");
        Registry r = registry(p);
        var github = r.repository("app").orElseThrow().issues().orElseThrow();
        assertEquals(DashboardConfig.IssueHost.GITHUB, github.host());
        assertEquals("https://api.github.com", github.apiUrl().toString());
        assertEquals("acme/app", github.path());
        assertFalse(github.toString().contains("write"), "the token stays out of logs");
        var gitlab = r.repository("gl").orElseThrow().issues().orElseThrow();
        assertEquals("https://gitlab.com/api/v4", gitlab.apiUrl().toString());
        assertEquals("group/sub/app", gitlab.path());
        var gitea = r.repository("gt").orElseThrow().issues().orElseThrow();
        assertEquals("https://git.example.com/api/v1", gitea.apiUrl().toString());
        assertEquals(Map.of("alert", "bot-fix"), gitea.byType());
        assertEquals("gt", r.repositoryNamed("https://git.example.com/acme/app").orElseThrow().id());
    }

    @Test
    void issueSettingsAreValidated() {
        Map<String, String> p = valid();
        p.put("dashboard.repositories.gt.url", "http://git.local/acme/app.git");
        p.put("dashboard.repositories.gt.issues.api-url", "http://git.local/api/v1");
        p.put("dashboard.repositories.gt.issues.path", "acme");
        p.put("dashboard.repositories.gt.issues.token-file", "/nonexistent");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.repositories.gt.issues.type is required for git.local"), m);
        assertTrue(m.contains("dashboard.repositories.gt.issues.path must be owner/name: 'acme'"), m);
        assertTrue(m.contains("dashboard.repositories.gt.issues.token-file is not readable"), m);
        assertTrue(m.contains("dashboard.repositories.gt.issues: refusing to send the issue token over plain HTTP"), m);
    }

    @Test
    void deployConfigIsDerivedFromTheCloneUrl() {
        assertTrue(registry(valid()).repository("app").orElseThrow().deployConfig().isEmpty());
        Map<String, String> p = valid();
        p.put("dashboard.repositories.app.deploy-config.path", "/deploy/.doco-cd.yml");
        p.put("dashboard.repositories.gt.url", "https://git.example.com/git/acme/app.git");
        p.put("dashboard.repositories.gt.deploy-config.path", ".doco-cd.yml");
        p.put("dashboard.repositories.gt.deploy-config.type", "gitea");
        p.put("dashboard.repositories.gt.deploy-config.api-url", "https://git.example.com/git/api/v1");
        Registry r = registry(p);
        var github = r.repository("app").orElseThrow().deployConfig().orElseThrow();
        assertEquals("https://api.github.com", github.apiUrl().toString());
        assertEquals("acme/app", github.repository());
        assertEquals("deploy/.doco-cd.yml", github.path());
        var gitea = r.repository("gt").orElseThrow().deployConfig().orElseThrow();
        assertEquals("https://git.example.com/git/api/v1", gitea.apiUrl().toString());
        assertEquals("acme/app", gitea.repository());
    }

    @Test
    void deployConfigAndRetiredAreValidated() {
        Map<String, String> p = valid();
        p.put("dashboard.instances.a.retired", "wiki,traefik/authelia,a/b/c");
        p.put("dashboard.repositories.ssh.url", "git@git.local:acme/app.git");
        p.put("dashboard.repositories.ssh.deploy-config.path", ".doco-cd.yml");
        p.put("dashboard.repositories.gt.url", "https://git.local/acme/app.git");
        p.put("dashboard.repositories.gt.auth.token", "t");
        p.put("dashboard.repositories.gt.deploy-config.path", "/");
        p.put("dashboard.repositories.gt.deploy-config.type", "gitea");
        p.put("dashboard.repositories.gt.deploy-config.api-url", "http://git.local/api/v1");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.instances.a.retired: 'a/b/c' must be a project or project/service"), m);
        assertFalse(m.contains("'wiki'") || m.contains("'traefik/authelia'"), m);
        assertTrue(m.contains("ssh.deploy-config needs an HTTPS clone URL"), m);
        assertTrue(m.contains("ssh.deploy-config.type is required for git.local"), m);
        assertTrue(m.contains("gt.deploy-config.path must name a file"), m);
        assertTrue(m.contains("gt.deploy-config: refusing to send the token over plain HTTP"), m);
    }

    @Test
    void thePublishedHostDefaultsToTheInstanceHost() {
        assertEquals("cd.example.com", registry(valid()).instance("a").orElseThrow().publishedHost().orElseThrow());

        Map<String, String> docker = valid();
        docker.put("dashboard.instances.a.url", "http://doco-cd:8080");
        assertTrue(registry(docker).instance("a").orElseThrow().publishedHost().isEmpty());

        docker.put("dashboard.instances.a.published-host", " 192.168.137.10 ");
        assertEquals("192.168.137.10", registry(docker).instance("a").orElseThrow().publishedHost().orElseThrow());

        docker.put("dashboard.instances.a.published-host", "nas.local/admin");
        String m = assertThrows(ConfigurationException.class, () -> registry(docker)).getMessage();
        assertTrue(m.contains("dashboard.instances.a.published-host"), m);
    }

    @Test
    void withoutLoginEveryoneHasTheAnonymousRole() {
        Map<String, String> p = valid();
        assertTrue(registry(p).anonymousRole().isEmpty());

        p.put("dashboard.auth.mode", "none");
        assertEquals(java.util.Optional.of(io.github.stefanrichterhuber.dococd.dashboard.security.Role.VIEWER),
                registry(p).anonymousRole());
        p.put("dashboard.auth.anonymous-role", "operator");
        assertEquals(java.util.Optional.of(io.github.stefanrichterhuber.dococd.dashboard.security.Role.OPERATOR),
                registry(p).anonymousRole());
        // roles are not needed without login
        p.remove("dashboard.tenants.acme.roles.viewer");
        assertEquals(java.util.List.of("acme"), registry(p).tenants().stream().map(Registry.TenantDef::id).toList());

        Map<String, String> oidc = valid();
        oidc.put("dashboard.auth.anonymous-role", "admin");
        String m = assertThrows(ConfigurationException.class, () -> registry(oidc)).getMessage();
        assertTrue(m.contains("anonymous-role is only used with dashboard.auth.mode: none"), m);
    }

    @Test
    void oneInstanceFromTheEnvironmentIsEnoughWithoutLogin() {
        Map<String, String> p = new HashMap<>();
        p.put("dashboard.auth.mode", "none");
        p.put("dashboard.doco-cd.url", "http://192.168.1.10:8090/");
        p.put("dashboard.doco-cd.api-key", "key");
        p.put("dashboard.doco-cd.logs-url", "http://victorialogs:9428");
        Registry r = registry(p);
        var instance = r.instance(Registry.ENV_INSTANCE).orElseThrow();
        assertEquals("http://192.168.1.10:8090", instance.url().toString());
        assertEquals("192.168.1.10", instance.publishedHost().orElseThrow());
        assertEquals("docker", instance.logs().orElseThrow().host());
        var tenant = r.tenant(Registry.DEFAULT_TENANT).orElseThrow();
        assertEquals(java.util.List.of(Registry.ENV_INSTANCE), tenant.instances());
        assertFalse(tenant.restricted());

        // with OIDC, a tenant is still required
        p.remove("dashboard.auth.mode");
        assertThrows(ConfigurationException.class, () -> registry(p));
    }

    @Test
    void theEnvironmentInstanceIsValidatedLikeAnyOther() {
        Map<String, String> p = valid();
        p.put("dashboard.doco-cd.api-key", "key");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("DOCO_CD_API_KEY is set, but DOCO_CD_URL is not"), m);

        p.put("dashboard.doco-cd.url", "ftp://nope");
        p.put("dashboard.instances.doco-cd.url", "https://other.example.com");
        p.put("dashboard.instances.doco-cd.api-key", "k");
        m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.instances also has an instance 'doco-cd'"), m);

        p.remove("dashboard.instances.doco-cd.url");
        p.remove("dashboard.instances.doco-cd.api-key");
        p.remove("dashboard.doco-cd.api-key");
        m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.doco-cd (DOCO_CD_*).url must be an absolute http(s) URL"), m);
        assertTrue(m.contains("dashboard.doco-cd (DOCO_CD_*): api-key or api-key-file is required"), m);
    }

    @Test
    void unmanagedProjectsAreShownUnlessTheInstanceOrTheDefaultHidesThem() {
        Map<String, String> p = valid();
        p.put("dashboard.instances.b.url", "https://cd2.example.com/");
        p.put("dashboard.instances.b.api-key", "key");
        assertFalse(registry(p).instance("a").orElseThrow().hideUnmanagedProjects());
        p.put("dashboard.hide-unmanaged-projects", "true");
        p.put("dashboard.instances.b.hide-unmanaged-projects", "false");
        Registry r = registry(p);
        assertTrue(r.instance("a").orElseThrow().hideUnmanagedProjects(), "the default applies");
        assertFalse(r.instance("b").orElseThrow().hideUnmanagedProjects(), "the instance overrides it");
    }
    @Test
    void aTenantMayBeLimitedToProjectsByLabel() {
        Map<String, String> p = valid();
        p.remove("dashboard.tenants.acme.repositories");
        p.put("dashboard.tenants.acme.projects.labels.team", "shop-*,docs");
        p.put("dashboard.tenants.acme.projects.labels.\"com.example.env\"", "prod");
        var tenant = registry(p).tenant("acme").orElseThrow();
        assertTrue(tenant.restricted());
        assertTrue(tenant.labelScoped());
        assertFalse(tenant.repositoryActions(), "labels only: no deploys of whole repositories");
        assertTrue(tenant.coversProject("github.com/acme/any",
                java.util.List.of(Map.of("team", "shop-web", "com.example.env", "prod"))), tenant.projects().toString());
        assertFalse(tenant.coversProject("github.com/acme/any",
                java.util.List.of(Map.of("team", "infra", "com.example.env", "prod"))));
        // with repositories too, both must match
        p.put("dashboard.tenants.acme.repositories", "app");
        tenant = registry(p).tenant("acme").orElseThrow();
        assertTrue(tenant.repositoryActions());
        assertFalse(tenant.coversProject("github.com/acme/other",
                java.util.List.of(Map.of("team", "docs", "com.example.env", "prod"))));
        assertTrue(tenant.coversProject("github.com/acme/app",
                java.util.List.of(Map.of("team", "docs", "com.example.env", "prod"))));
    }

    @Test
    void aTenantWithoutLabelsIsNotLimitedByThem() {
        var tenant = registry(valid()).tenant("acme").orElseThrow();
        assertFalse(tenant.labelScoped());
        assertTrue(tenant.repositoryActions());
        assertTrue(tenant.coversProject("github.com/acme/app", java.util.List.of()));
    }

    @Test
    void labelSelectorsAreValidated() {
        Map<String, String> p = valid();
        p.put("dashboard.tenants.acme.projects.labels.\"shop.db_password\"", "x");
        String m = assertThrows(ConfigurationException.class, () -> registry(p)).getMessage();
        assertTrue(m.contains("dashboard.tenants.acme.projects.labels.shop.db_password: the label is masked"), m);
    }

    @Test
    void labelSelectorsReadFromYamlWithDotsInTheirNames() throws Exception {
        String yaml = """
                dashboard:
                  instances:
                    a:
                      url: https://cd.example.com/
                      api-key: key
                  tenants:
                    shop:
                      instances: [a]
                      projects:
                        labels:
                          team: "shop-*"
                          env: [prod, staging]
                          com.example.owner: "*"
                      roles:
                        viewer: [shop-devs]
                """;
        var config = new SmallRyeConfigBuilder()
                .withMapping(DashboardConfig.class)
                .withConverter(Duration.class, 100, new DurationConverter())
                .withSources(new io.smallrye.config.source.yaml.YamlConfigSource("test.yaml", yaml))
                .build()
                .getConfigMapping(DashboardConfig.class);
        var tenant = new Registry(config).tenant("shop").orElseThrow();
        assertTrue(tenant.coversProject(null,
                java.util.List.of(Map.of("team", "shop-web", "env", "staging", "com.example.owner", "me"))),
                tenant.projects().toString());
        assertFalse(tenant.coversProject(null,
                java.util.List.of(Map.of("team", "shop-web", "env", "dev", "com.example.owner", "me"))));
        assertFalse(tenant.coversProject(null, java.util.List.of(Map.of("team", "shop-web", "env", "prod"))),
                "the dotted label must be present");
    }
}
