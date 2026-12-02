package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.eclipse.microprofile.config.ConfigProvider;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;

/**
 * The validated configuration: instances, repositories and tenants with their secrets loaded. Created at startup;
 * an invalid configuration stops the application with a message that lists every problem.
 */
@Startup
@Singleton
public class Registry {

    public record InstanceDef(String id, String name, URI url, String apiKey, Optional<URI> metricsUrl,
            Optional<LogsDef> logs, List<String> contexts, SwarmMode swarm, Duration timeout, Duration actionTimeout, boolean tlsInsecure,
            Optional<Path> trustStore, Optional<String> trustStorePassword) {

        @Override
        public String toString() {
            return "InstanceDef[" + id + ", " + url + "]";
        }
    }

    /** The log store of an instance's host: VictoriaLogs base URL and the host field's value. */
    public record LogsDef(URI url, String host) {
    }

    public record RepoDef(String id, String name, String url, String repoName, Optional<String> reference,
            List<String> instances, String username, Optional<String> token, boolean allowInsecure) {

        /** The clone URL without credentials. */
        public String displayUrl() {
            return RepoUrls.redact(url);
        }

        @Override
        public String toString() {
            return "RepoDef[" + id + ", " + displayUrl() + "]";
        }
    }

    public record TenantDef(String id, String name, List<String> instances, List<String> repositories,
            Set<String> repoNames, Set<String> viewerGroups, Set<String> operatorGroups, Set<String> adminGroups) {

        /** Whether the tenant only sees what belongs to its repositories. */
        public boolean restricted() {
            return !repoNames.isEmpty();
        }

        /** Whether something deployed from the given repository (doco-cd name or URL) belongs to this tenant. */
        public boolean coversRepository(String repository) {
            if (!restricted()) {
                return true;
            }
            return repository != null && !repository.isBlank() && repoNames.contains(RepoUrls.normalize(repository));
        }
    }

    private final Map<String, InstanceDef> instances;
    private final Map<String, RepoDef> repositories;
    private final Map<String, TenantDef> tenants;
    private final Set<String> adminGroups;
    private final Pattern maskedLabels;

    @Inject
    public Registry(DashboardConfig config) {
        List<String> problems = new ArrayList<>();
        this.instances = loadInstances(config, problems);
        this.repositories = loadRepositories(config, problems);
        this.tenants = loadTenants(config, problems);
        this.adminGroups = Set.copyOf(config.adminGroups().orElse(List.of()));
        Pattern masked = null;
        try {
            masked = Pattern.compile(config.maskedLabels());
        } catch (PatternSyntaxException e) {
            problems.add("dashboard.masked-labels is not a valid regular expression: " + e.getDescription());
        }
        this.maskedLabels = masked;
        if (instances.isEmpty() || tenants.isEmpty()) {
            problems.add("no " + (instances.isEmpty() ? "doco-cd instance (dashboard.instances)" : "tenant (dashboard.tenants)")
                    + " is configured; is the configuration file mounted? It is read from "
                    + ConfigProvider.getConfig().getOptionalValue("quarkus.config.locations", String.class)
                            .orElse("/config/dashboard.yaml")
                    + " (set DASHBOARD_CONFIG to change the path)");
        }
        if (!problems.isEmpty()) {
            throw new ConfigurationException("Invalid dashboard configuration:\n - " + String.join("\n - ", problems));
        }
    }

    private static Map<String, InstanceDef> loadInstances(DashboardConfig config, List<String> problems) {
        Map<String, InstanceDef> result = new LinkedHashMap<>();
        new TreeMap<>(config.instances()).forEach((id, i) -> {
            String where = "dashboard.instances." + id;
            URI url = httpUrl(i.url(), where + ".url", problems);
            Optional<URI> metrics = i.metricsUrl().map(m -> httpUrl(m, where + ".metrics-url", problems));
            Optional<LogsDef> logs = i.logs().map(l -> {
                if (l.host().isBlank()) {
                    problems.add(where + ".logs.host must not be empty");
                }
                return new LogsDef(httpUrl(l.url(), where + ".logs.url", problems), l.host().strip());
            });
            String key = secret(i.apiKey(), i.apiKeyFile(), where + ".api-key", problems);
            if (i.apiKey().isEmpty() && i.apiKeyFile().isEmpty() || key != null && key.isBlank()) {
                problems.add(where + ": api-key or api-key-file is required");
            }
            if (key != null && !key.equals(key.strip())) {
                problems.add(where + ": the API key must not start or end with whitespace");
            }
            if (i.contexts().isEmpty()) {
                problems.add(where + ".contexts must not be empty");
            }
            i.tls().trustStore().ifPresent(p -> checkTrustStore(p, i.tls().trustStorePassword().orElse(null),
                    where + ".tls.trust-store", problems));
            result.put(id, new InstanceDef(id, i.name().orElse(id), url, key, metrics, logs, List.copyOf(i.contexts()),
                    i.swarm(), i.timeout(), i.actionTimeout(), i.tls().insecure(), i.tls().trustStore(),
                    i.tls().trustStorePassword()));
        });
        return result;
    }

    private Map<String, RepoDef> loadRepositories(DashboardConfig config, List<String> problems) {
        Map<String, RepoDef> result = new LinkedHashMap<>();
        new TreeMap<>(config.repositories()).forEach((id, r) -> {
            String where = "dashboard.repositories." + id;
            String url = r.url().strip();
            if (!RepoUrls.isHttp(url) && !RepoUrls.isSsh(url)) {
                problems.add(where + ".url must be an http(s) or SSH clone URL: " + RepoUrls.redact(url));
            }
            var auth = r.auth();
            String token = secret(auth.token(), auth.tokenFile(), where + ".auth.token", problems);
            if (token != null && !token.isEmpty() && !RepoUrls.isHttps(url) && !auth.allowInsecure()) {
                problems.add(where + ": refusing to send a token over a non-HTTPS URL (set auth.allow-insecure: true)");
            }
            List<String> repoInstances = r.instances().orElse(List.of());
            repoInstances.stream().filter(i -> !instances.containsKey(i))
                    .forEach(i -> problems.add(where + ".instances: unknown instance '" + i + "'"));
            result.put(id, new RepoDef(id, r.name().orElse(id), url, RepoUrls.normalize(url), r.reference(),
                    List.copyOf(repoInstances), auth.username(),
                    Optional.ofNullable(token).filter(t -> !t.isEmpty()), auth.allowInsecure()));
        });
        return result;
    }

    private Map<String, TenantDef> loadTenants(DashboardConfig config, List<String> problems) {
        Map<String, TenantDef> result = new LinkedHashMap<>();
        new TreeMap<>(config.tenants()).forEach((id, t) -> {
            String where = "dashboard.tenants." + id;
            if (!id.matches("[A-Za-z0-9][A-Za-z0-9_.-]*")) {
                problems.add(where + ": tenant ids may only use letters, digits, '.', '_' and '-'");
            }
            if (t.instances().isEmpty()) {
                problems.add(where + ".instances must not be empty");
            }
            t.instances().stream().filter(i -> !instances.containsKey(i))
                    .forEach(i -> problems.add(where + ".instances: unknown instance '" + i + "'"));
            List<String> repos = t.repositories().orElse(List.of());
            Set<String> repoNames = new LinkedHashSet<>();
            for (String r : repos) {
                RepoDef def = repositories.get(r);
                if (def == null) {
                    problems.add(where + ".repositories: unknown repository '" + r + "'");
                } else {
                    repoNames.add(def.repoName());
                }
            }
            var roles = t.roles();
            Set<String> viewers = groups(roles.viewer());
            Set<String> operators = groups(roles.operator());
            Set<String> admins = groups(roles.admin());
            if (viewers.isEmpty() && operators.isEmpty() && admins.isEmpty()) {
                problems.add(where + ".roles: no group is granted any role");
            }
            result.put(id, new TenantDef(id, t.name().orElse(id), List.copyOf(t.instances()), List.copyOf(repos),
                    Set.copyOf(repoNames), viewers, operators, admins));
        });
        return result;
    }

    private static void checkTrustStore(Path path, String password, String where, List<String> problems) {
        if (!Files.isReadable(path)) {
            problems.add(where + " is not readable: " + path);
            return;
        }
        try {
            KeyStore.getInstance(path.toFile(), password == null ? null : password.toCharArray());
        } catch (IOException | GeneralSecurityException e) {
            problems.add(where + " cannot be loaded (PKCS12 or JKS, with trust-store-password): " + path + ": "
                    + e.getMessage());
        }
    }

    private static Set<String> groups(Optional<List<String>> list) {
        return Set.copyOf(list.orElse(List.of()));
    }

    private static URI httpUrl(String value, String where, List<String> problems) {
        try {
            URI uri = URI.create(value.strip().replaceAll("/+$", ""));
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null) {
                problems.add(where + " must be an absolute http(s) URL: " + RepoUrls.redact(value));
            } else if (uri.getUserInfo() != null) {
                problems.add(where + " must not contain credentials");
            }
            return uri;
        } catch (IllegalArgumentException e) {
            problems.add(where + " is not a valid URL: " + e.getMessage());
            return null;
        }
    }

    /** A secret given inline or as a file; at most one of both. Returns null when neither is set. */
    private static String secret(Optional<String> inline, Optional<Path> file, String where, List<String> problems) {
        if (inline.isPresent() && file.isPresent()) {
            problems.add(where + " and " + where + "-file are mutually exclusive");
            return null;
        }
        if (file.isPresent()) {
            try {
                return Files.readString(file.get()).strip();
            } catch (IOException e) {
                problems.add(where + "-file is not readable: " + file.get());
                return null;
            }
        }
        return inline.orElse(null);
    }

    public Collection<InstanceDef> instances() {
        return instances.values();
    }

    public Optional<InstanceDef> instance(String id) {
        return Optional.ofNullable(instances.get(id));
    }

    public Collection<RepoDef> repositories() {
        return repositories.values();
    }

    public Optional<RepoDef> repository(String id) {
        return Optional.ofNullable(repositories.get(id));
    }

    public Collection<TenantDef> tenants() {
        return tenants.values();
    }

    public Optional<TenantDef> tenant(String id) {
        return Optional.ofNullable(tenants.get(id));
    }

    /** Groups that are admin in every tenant. */
    public Set<String> adminGroups() {
        return adminGroups;
    }

    /** Whether the value of a label with this name is hidden in the UI. */
    public boolean masked(String labelName) {
        return maskedLabels.matcher(labelName).matches();
    }

    /** Repositories of a tenant: its configured ones, or all that may be deployed by one of its instances. */
    public List<RepoDef> repositoriesOf(TenantDef tenant) {
        if (!tenant.repositories().isEmpty()) {
            return tenant.repositories().stream().map(repositories::get).toList();
        }
        return repositories.values().stream()
                .filter(r -> r.instances().isEmpty() || r.instances().stream().anyMatch(tenant.instances()::contains))
                .toList();
    }

    /** Instances of the tenant that may poll the repository on "Deploy now". */
    public List<String> deployTargets(TenantDef tenant, RepoDef repo) {
        return tenant.instances().stream().filter(i -> repo.instances().isEmpty() || repo.instances().contains(i))
                .toList();
    }
}
