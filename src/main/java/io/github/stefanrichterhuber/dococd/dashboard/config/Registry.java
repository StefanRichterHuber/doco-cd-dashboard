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
import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.AuthMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.security.Role;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.IssueHost;

/**
 * The validated configuration: instances, repositories and tenants with their secrets loaded. Created at startup;
 * an invalid configuration stops the application with a message that lists every problem.
 */
@Startup
@Singleton
public class Registry {

    public record InstanceDef(String id, String name, URI url, String apiKey, Optional<URI> metricsUrl,
            Optional<LogsDef> logs, List<String> contexts, SwarmMode swarm, Duration timeout, Duration actionTimeout, boolean tlsInsecure,
            Optional<Path> trustStore, Optional<String> trustStorePassword, Optional<String> publishedHost,
            Optional<PrometheusDef> prometheus, boolean hideUnmanagedProjects, List<String> retired) {

        /** An instance without a list of retired projects. */
        public InstanceDef(String id, String name, URI url, String apiKey, Optional<URI> metricsUrl,
                Optional<LogsDef> logs, List<String> contexts, SwarmMode swarm, Duration timeout,
                Duration actionTimeout, boolean tlsInsecure, Optional<Path> trustStore,
                Optional<String> trustStorePassword, Optional<String> publishedHost,
                Optional<PrometheusDef> prometheus, boolean hideUnmanagedProjects) {
            this(id, name, url, apiKey, metricsUrl, logs, contexts, swarm, timeout, actionTimeout, tlsInsecure,
                    trustStore, trustStorePassword, publishedHost, prometheus, hideUnmanagedProjects, List.of());
        }

        /** An instance that shows the projects doco-cd did not deploy. */
        public InstanceDef(String id, String name, URI url, String apiKey, Optional<URI> metricsUrl,
                Optional<LogsDef> logs, List<String> contexts, SwarmMode swarm, Duration timeout,
                Duration actionTimeout, boolean tlsInsecure, Optional<Path> trustStore,
                Optional<String> trustStorePassword, Optional<String> publishedHost,
                Optional<PrometheusDef> prometheus) {
            this(id, name, url, apiKey, metricsUrl, logs, contexts, swarm, timeout, actionTimeout, tlsInsecure,
                    trustStore, trustStorePassword, publishedHost, prometheus, false);
        }

        /** An instance without a Prometheus connection. */
        public InstanceDef(String id, String name, URI url, String apiKey, Optional<URI> metricsUrl,
                Optional<LogsDef> logs, List<String> contexts, SwarmMode swarm, Duration timeout,
                Duration actionTimeout, boolean tlsInsecure, Optional<Path> trustStore,
                Optional<String> trustStorePassword, Optional<String> publishedHost) {
            this(id, name, url, apiKey, metricsUrl, logs, contexts, swarm, timeout, actionTimeout, tlsInsecure,
                    trustStore, trustStorePassword, publishedHost, Optional.empty());
        }

        @Override
        public String toString() {
            return "InstanceDef[" + id + ", " + url + "]";
        }
    }

    /** The log store of an instance's host: VictoriaLogs base URL and the host field's value. */
    public record LogsDef(URI url, String host) {
    }

    /**
     * A Prometheus-compatible API, the label values that mark this instance's series and alerts, and the names of the
     * labels that carry a container's Compose project and service.
     */
    public record PrometheusDef(URI url, Map<String, String> labels, String projectLabel, String serviceLabel) {

        /** With cAdvisor's label names. */
        public PrometheusDef(URI url, Map<String, String> labels) {
            this(url, labels, DashboardConfig.DEFAULT_PROJECT_LABEL, DashboardConfig.DEFAULT_SERVICE_LABEL);
        }
    }

    public record RepoDef(String id, String name, String url, String repoName, Optional<String> reference,
            List<String> instances, String username, Optional<String> token, boolean allowInsecure,
            Optional<IssuesDef> issues, Optional<DeployConfigDef> deployConfig) {

        /** A repository whose deploy config the dashboard does not read. */
        public RepoDef(String id, String name, String url, String repoName, Optional<String> reference,
                List<String> instances, String username, Optional<String> token, boolean allowInsecure,
                Optional<IssuesDef> issues) {
            this(id, name, url, repoName, reference, instances, username, token, allowInsecure, issues,
                    Optional.empty());
        }

        /** A repository the dashboard opens no issues in. */
        public RepoDef(String id, String name, String url, String repoName, Optional<String> reference,
                List<String> instances, String username, Optional<String> token, boolean allowInsecure) {
            this(id, name, url, repoName, reference, instances, username, token, allowInsecure, Optional.empty());
        }

        /** The clone URL without credentials. */
        public String displayUrl() {
            return RepoUrls.redact(url);
        }

        @Override
        public String toString() {
            return "RepoDef[" + id + ", " + displayUrl() + "]";
        }
    }

    /** Where to read a repository's deploy config: the host's API base, the repository's path on it, and the file. */
    public record DeployConfigDef(IssueHost host, URI apiUrl, String repository, String path) {
    }

    /**
     * Where and how the dashboard opens issues of a repository: the host's API base, the repository's path on it, a
     * token that may write issues, and the template per issue type of this repository.
     */
    public record IssuesDef(IssueHost host, URI apiUrl, String path, String token, Map<String, String> byType) {

        @Override
        public String toString() {
            return "IssuesDef[" + host + ", " + apiUrl + ", " + path + "]";
        }
    }

    /**
     * reactions: whether alerts may start reactions in this tenant's projects (with dashboard.reactions.enabled).
     * projects: the projects the tenant is limited to by their labels (none: all of its repositories).
     */
    public record TenantDef(String id, String name, List<String> instances, List<String> repositories,
            Set<String> repoNames, Set<String> viewerGroups, Set<String> operatorGroups, Set<String> adminGroups,
            boolean reactions, ProjectSelector projects) {

        /**
         * Whether the tenant only sees part of its instances: the projects of its repositories, or those whose labels
         * match its selector. Such tenants get no host-wide views (host charts, host alerts, declared PromQL).
         */
        public boolean restricted() {
            return !repoNames.isEmpty() || labelScoped();
        }

        /** Whether the tenant is limited to projects by their labels (tenants.&lt;id&gt;.projects.labels). */
        public boolean labelScoped() {
            return !projects.isEmpty();
        }

        /**
         * Whether a project (its repository and its containers' labels) belongs to the tenant: it must come from one
         * of the tenant's repositories, when it has some, and one of its containers must match the label selector.
         */
        public boolean coversProject(String repository, Collection<Map<String, String>> containerLabels) {
            return coversRepository(repository) && projects.matchesAny(containerLabels);
        }

        /**
         * Whether the tenant may act on whole repositories (deploy, compact their mirrors): not when it is limited by
         * labels only, since a repository may deploy projects the tenant does not see.
         */
        public boolean repositoryActions() {
            return !labelScoped() || !repoNames.isEmpty();
        }

        /** Whether something deployed from the given repository (doco-cd name or URL) belongs to this tenant. */
        public boolean coversRepository(String repository) {
            if (repoNames.isEmpty()) {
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
    /** The role everyone gets without login (auth.mode none); empty with OIDC. */
    private final Optional<Role> anonymousRole;

    /** Id and name of the instance from the DOCO_CD_* environment variables. */
    public static final String ENV_INSTANCE = "doco-cd";
    /** Id of the tenant made up when auth.mode is none and no tenant is configured. */
    public static final String DEFAULT_TENANT = "default";

    private static final Logger LOG = Logger.getLogger(Registry.class);

    @Inject
    public Registry(DashboardConfig config) {
        List<String> problems = new ArrayList<>();
        boolean noLogin = config.auth().mode() == AuthMode.NONE;
        if (!noLogin && config.auth().anonymousRole().isPresent()) {
            problems.add("dashboard.auth.anonymous-role is only used with dashboard.auth.mode: none");
        }
        this.anonymousRole = noLogin
                ? Optional.of(Role.valueOf(config.auth().anonymousRole().orElse(DashboardConfig.AnonymousRole.VIEWER)
                        .name()))
                : Optional.empty();
        Pattern masked = null;
        try {
            masked = Pattern.compile(config.maskedLabels());
        } catch (PatternSyntaxException e) {
            problems.add("dashboard.masked-labels is not a valid regular expression: " + e.getDescription());
        }
        this.maskedLabels = masked;
        this.instances = loadInstances(config, problems);
        this.repositories = loadRepositories(config, problems);
        this.tenants = loadTenants(config, noLogin, problems);
        this.adminGroups = Set.copyOf(config.adminGroups().orElse(List.of()));
        if (instances.isEmpty() || tenants.isEmpty()) {
            problems.add("no " + (instances.isEmpty() ? "doco-cd instance (dashboard.instances)" : "tenant (dashboard.tenants)")
                    + " is configured; is the configuration file mounted? It is read from "
                    + ConfigProvider.getConfig().getOptionalValue("quarkus.config.locations", String.class)
                            .orElse("/config/dashboard.yaml")
                    + " (set DASHBOARD_CONFIG to change the path), or set DOCO_CD_URL and DOCO_CD_API_KEY");
        }
        if (!problems.isEmpty()) {
            throw new ConfigurationException("Invalid dashboard configuration:\n - " + String.join("\n - ", problems));
        }
        anonymousRole.ifPresent(role -> LOG.warnf("Authentication is off (dashboard.auth.mode: none): everyone who "
                + "can reach the dashboard is %s in every tenant. Only use this on a network you trust.", role));
    }

    private static Map<String, InstanceDef> loadInstances(DashboardConfig config, List<String> problems) {
        Map<String, InstanceDef> result = new LinkedHashMap<>();
        new TreeMap<>(config.instances()).forEach((id, i) -> {
            String where = "dashboard.instances." + id;
            Optional<LogsSpec> logs = i.logs().map(l -> new LogsSpec(l.url(), l.host()));
            Optional<PrometheusSpec> prometheus = i.prometheus().map(p -> new PrometheusSpec(p.url(), p.labels(),
                    p.containerLabels().project(), p.containerLabels().service()));
            result.put(id, instance(id, i.name().orElse(id), where, i.url(), i.apiKey(), i.apiKeyFile(),
                    i.metricsUrl(), logs, prometheus, i.publishedHost(), i.contexts(), i.swarm(), i.timeout(),
                    i.actionTimeout(), i.tls().insecure(), i.tls().trustStore(), i.tls().trustStorePassword(),
                    i.hideUnmanagedProjects().orElse(config.hideUnmanagedProjects()), i.retired().orElse(List.of()),
                    problems));
        });
        DashboardConfig.DocoCd env = config.docoCd();
        if (env.url().isPresent()) {
            String where = "dashboard.doco-cd (DOCO_CD_*)";
            if (result.containsKey(ENV_INSTANCE)) {
                problems.add(where + ": DOCO_CD_URL is set, and dashboard.instances also has an instance '"
                        + ENV_INSTANCE + "'; use one of them");
            } else {
                Optional<LogsSpec> logs = env.logsUrl().map(u -> new LogsSpec(u, env.logsHost()));
                Optional<PrometheusSpec> prometheus = env.prometheusUrl().map(u -> {
                    Map<String, String> names = labelList(env.prometheusContainerLabels().orElse(""),
                            where + ": DOCO_CD_PROMETHEUS_CONTAINER_LABELS", problems);
                    names.keySet().stream().filter(k -> !k.equals("project") && !k.equals("service"))
                            .forEach(k -> problems.add(where + ": DOCO_CD_PROMETHEUS_CONTAINER_LABELS knows project "
                                    + "and service, not " + k));
                    return new PrometheusSpec(u, labelList(env.prometheusLabels().orElse(""),
                            where + ": DOCO_CD_PROMETHEUS_LABELS", problems),
                            names.getOrDefault("project", DashboardConfig.DEFAULT_PROJECT_LABEL),
                            names.getOrDefault("service", DashboardConfig.DEFAULT_SERVICE_LABEL));
                });
                result.put(ENV_INSTANCE, instance(ENV_INSTANCE, ENV_INSTANCE, where, env.url().get(), env.apiKey(),
                        Optional.empty(), env.metricsUrl(), logs, prometheus, env.publishedHost(), List.of("default"),
                        SwarmMode.AUTO, Duration.ofSeconds(10), Duration.ofSeconds(120), false, Optional.empty(),
                        Optional.empty(), config.hideUnmanagedProjects(), List.of(), problems));
            }
        } else if (env.apiKey().isPresent()) {
            problems.add("DOCO_CD_API_KEY is set, but DOCO_CD_URL is not");
        }
        return result;
    }

    private record LogsSpec(String url, String host) {
    }

    private record PrometheusSpec(String url, Map<String, String> labels, String projectLabel,
            String serviceLabel) {
    }

    /** An entry of instances.&lt;id&gt;.retired: a project, or one of its services. */
    private static final Pattern RETIRED = Pattern.compile("[^/\\s]+(/[^/\\s]+)?");

    /** A Prometheus label name. */
    private static final Pattern LABEL_NAME = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");

    /** name=value pairs separated by commas, e.g. "host=fileserver,env=prod". */
    static Map<String, String> labelList(String value, String where, List<String> problems) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String pair : value.split(",")) {
            if (pair.isBlank()) {
                continue;
            }
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                problems.add(where + " must be name=value pairs separated by commas: " + pair.strip());
                continue;
            }
            result.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
        }
        return result;
    }

    /** One instance, validated; where names it in error messages. */
    private static InstanceDef instance(String id, String name, String where, String urlValue,
            Optional<String> apiKey, Optional<Path> apiKeyFile, Optional<String> metricsUrl, Optional<LogsSpec> logsSpec,
            Optional<PrometheusSpec> prometheusSpec, Optional<String> publishedHostValue, List<String> contexts, SwarmMode swarm, Duration timeout,
            Duration actionTimeout, boolean insecure, Optional<Path> trustStore, Optional<String> trustStorePassword,
            boolean hideUnmanagedProjects, List<String> retiredValue, List<String> problems) {
        URI url = httpUrl(urlValue, where + ".url", problems);
        Optional<URI> metrics = metricsUrl.map(m -> httpUrl(m, where + ".metrics-url", problems));
        Optional<LogsDef> logs = logsSpec.map(l -> {
            if (l.host().isBlank()) {
                problems.add(where + ".logs.host must not be empty");
            }
            return new LogsDef(httpUrl(l.url(), where + ".logs.url", problems), l.host().strip());
        });
        Optional<PrometheusDef> prometheus = prometheusSpec.map(p -> {
            p.labels().keySet().stream().filter(n -> !LABEL_NAME.matcher(n).matches()).forEach(n -> problems
                    .add(where + ".prometheus.labels: '" + n + "' is not a valid label name"));
            Map.of("project", p.projectLabel(), "service", p.serviceLabel()).forEach((k, n) -> {
                if (!LABEL_NAME.matcher(n).matches()) {
                    problems.add(where + ".prometheus.container-labels." + k + ": '" + n
                            + "' is not a valid label name");
                }
            });
            return new PrometheusDef(httpUrl(p.url(), where + ".prometheus.url", problems), Map.copyOf(p.labels()),
                    p.projectLabel(), p.serviceLabel());
        });
        String key = secret(apiKey, apiKeyFile, where + ".api-key", problems);
        if (apiKey.isEmpty() && apiKeyFile.isEmpty() || key != null && key.isBlank()) {
            problems.add(where + ": api-key or api-key-file is required");
        }
        if (key != null && !key.equals(key.strip())) {
            problems.add(where + ": the API key must not start or end with whitespace");
        }
        if (contexts.isEmpty()) {
            problems.add(where + ".contexts must not be empty");
        }
        trustStore.ifPresent(p -> checkTrustStore(p, trustStorePassword.orElse(null), where + ".tls.trust-store",
                problems));
        Optional<String> publishedHost = publishedHostValue.map(String::strip);
        publishedHost.filter(h -> !HOST.matcher(h).matches()).ifPresent(h -> problems
                .add(where + ".published-host must be a host name or IP address (no scheme, port or path): " + h));
        List<String> retired = retiredValue.stream().map(String::strip).toList();
        retired.stream().filter(x -> !RETIRED.matcher(x).matches()).forEach(x -> problems
                .add(where + ".retired: '" + x + "' must be a project or project/service"));
        return new InstanceDef(id, name, url, key, metrics, logs, List.copyOf(contexts), swarm, timeout, actionTimeout,
                insecure, trustStore, trustStorePassword, publishedHost.or(() -> defaultPublishedHost(url)), prometheus,
                hideUnmanagedProjects, retired);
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
            Optional<IssuesDef> issues = r.issues().map(i -> issues(i, url, where, auth.allowInsecure(), problems));
            Optional<DeployConfigDef> deployConfig = r.deployConfig()
                    .map(d -> deployConfig(d, url, where, token, auth.allowInsecure(), problems));
            result.put(id, new RepoDef(id, r.name().orElse(id), url, RepoUrls.normalize(url), r.reference(),
                    List.copyOf(repoInstances), auth.username(),
                    Optional.ofNullable(token).filter(t -> !t.isEmpty()), auth.allowInsecure(), issues,
                    deployConfig));
        });
        return result;
    }

    /** The issue settings of a repository: host type, path and API from the clone URL unless given, and a token. */
    static IssuesDef issues(DashboardConfig.RepositoryIssues i, String cloneUrl, String where, boolean allowInsecure,
            List<String> problems) {
        String w = where + ".issues";
        String token = secret(i.token(), i.tokenFile(), w + ".token", problems);
        if (token == null || token.isBlank()) {
            problems.add(w + ": token or token-file is required (a token that may write issues)");
        }
        HostApi api = hostApi(i.type(), i.apiUrl(), cloneUrl, w, problems);
        IssueHost type = api.type();
        URI apiUrl = api.url();
        String path = i.path().map(String::strip).orElse(RepoUrls.path(cloneUrl)).replaceAll("^/+|/+$", "");
        if (path.isEmpty() || (type != IssueHost.GITLAB && path.split("/").length != 2)) {
            problems.add(w + ".path must be owner/name" + (type == IssueHost.GITLAB ? " (or group/.../name)" : "")
                    + ": '" + path + "'");
        }
        if (apiUrl != null && "http".equalsIgnoreCase(apiUrl.getScheme()) && !allowInsecure) {
            problems.add(w + ": refusing to send the issue token over plain HTTP (set auth.allow-insecure: true)");
        }
        return new IssuesDef(type, apiUrl, path, token, Map.copyOf(i.byType()));
    }

    /** Where the deploy config is read; the repository's path on the host comes from the clone URL. */
    static DeployConfigDef deployConfig(DashboardConfig.DeployConfigFile d, String cloneUrl, String where,
            String token, boolean allowInsecure, List<String> problems) {
        String w = where + ".deploy-config";
        if (RepoUrls.isSsh(cloneUrl)) {
            problems.add(w + " needs an HTTPS clone URL: repositories with an SSH URL are not read");
        }
        HostApi api = hostApi(d.type(), d.apiUrl(), cloneUrl, w, problems);
        if (api.url() != null && "http".equalsIgnoreCase(api.url().getScheme()) && token != null && !token.isEmpty()
                && !allowInsecure) {
            problems.add(w + ": refusing to send the token over plain HTTP (set auth.allow-insecure: true)");
        }
        String file = d.path().strip().replaceAll("^/+", "");
        if (file.isEmpty()) {
            problems.add(w + ".path must name a file in the repository, e.g. .doco-cd.yml");
        }
        String repository = RepoUrls.path(cloneUrl);
        if (api.type() != IssueHost.GITLAB) {
            // owner/name, also when the host serves Git below a path
            repository = repository.replaceFirst("^.*/(?=[^/]+/[^/]+$)", "");
        }
        return new DeployConfigDef(api.type(), api.url(), repository, file);
    }

    private record HostApi(IssueHost type, URI url) {
    }

    /** The kind of Git host and the base URL of its API, from the clone URL unless given. */
    private static HostApi hostApi(Optional<IssueHost> givenType, Optional<String> givenUrl, String cloneUrl,
            String where, List<String> problems) {
        String host = RepoUrls.host(cloneUrl);
        boolean githubCom = host.equalsIgnoreCase("github.com") || host.equalsIgnoreCase("www.github.com");
        IssueHost type = givenType.orElse(githubCom ? IssueHost.GITHUB
                : host.equalsIgnoreCase("gitlab.com") ? IssueHost.GITLAB : null);
        if (type == null) {
            problems.add(where + ".type is required for " + host + ": gitea, github or gitlab");
            type = IssueHost.GITEA;
        }
        String base = "https://" + host;
        String derived = switch (type) {
            case GITHUB -> githubCom ? "https://api.github.com" : base + "/api/v3";
            case GITLAB -> base + "/api/v4";
            case GITEA -> base + "/api/v1";
        };
        return new HostApi(type, httpUrl(givenUrl.map(String::strip).orElse(derived), where + ".api-url", problems));
    }

    private Map<String, TenantDef> loadTenants(DashboardConfig config, boolean noLogin, List<String> problems) {
        Map<String, TenantDef> result = new LinkedHashMap<>();
        if (noLogin && config.tenants().isEmpty() && !instances.isEmpty()) {
            // without login and without tenants: one tenant that sees everything
            result.put(DEFAULT_TENANT, new TenantDef(DEFAULT_TENANT, "Dashboard", List.copyOf(instances.keySet()),
                    List.copyOf(repositories.keySet()), Set.of(), Set.of(), Set.of(), Set.of(), true,
                    ProjectSelector.NONE));
            return result;
        }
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
            if (!noLogin && viewers.isEmpty() && operators.isEmpty() && admins.isEmpty()) {
                problems.add(where + ".roles: no group is granted any role");
            }
            ProjectSelector projects = ProjectSelector.of(
                    t.projects().map(DashboardConfig.TenantProjects::labels).orElse(Map.of()),
                    name -> maskedLabels != null && maskedLabels.matcher(name).matches(), where + ".projects.labels",
                    problems);
            result.put(id, new TenantDef(id, t.name().orElse(id), List.copyOf(t.instances()), List.copyOf(repos),
                    Set.copyOf(repoNames), viewers, operators, admins, t.reactions(), projects));
        });
        return result;
    }

    /** A host name, an IPv4 address or an IPv6 address (with or without brackets). */
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?|\\[?[0-9A-Fa-f:.]+]?");

    /** The instance URL's host, unless it is a single-label name such as a Docker service name or localhost. */
    static Optional<String> defaultPublishedHost(URI url) {
        if (url == null || url.getHost() == null) {
            return Optional.empty();
        }
        String host = url.getHost();
        return host.contains(".") || host.contains(":") ? Optional.of(host) : Optional.empty();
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

    /** The configured repository doco-cd reports under the given name or URL (e.g. github.com/acme/app). */
    public Optional<RepoDef> repositoryNamed(String repository) {
        if (repository == null || repository.isBlank()) {
            return Optional.empty();
        }
        String name = RepoUrls.normalize(repository);
        return repositories.values().stream().filter(r -> r.repoName().equals(name)).findFirst();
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

    /** With auth.mode none: the role everyone gets in every tenant. Empty with OIDC login. */
    public Optional<Role> anonymousRole() {
        return anonymousRole;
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
