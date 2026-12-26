package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/**
 * The dashboard's own configuration: the doco-cd instances it talks to, the Git repositories they deploy, and the
 * tenants that group both and grant OIDC groups a role. Usually kept in a YAML file (see examples/dashboard.yaml).
 */
@ConfigMapping(prefix = "dashboard")
public interface DashboardConfig {

    /** How often each doco-cd instance is polled (health, runs, projects, stacks, jobs, sync windows, metrics). */
    @WithDefault("15s")
    Duration refreshInterval();

    /** How long metric samples are kept in memory for the charts. */
    @WithDefault("24h")
    Duration metricsRetention();

    /** OIDC groups (or roles) that are admin in every tenant. */
    Optional<List<String>> adminGroups();

    /** Regular expression for label names whose values are masked in the UI (container and service labels). */
    @WithDefault("(?i).*(password|passwd|secret|token|api[_-]?key|credential|private[_-]?key).*")
    String maskedLabels();

    /**
     * Whether Compose projects that doco-cd did not deploy (no cd.doco.* labels) are left out of the dashboard, for
     * every instance that does not set its own instances.&lt;id&gt;.hide-unmanaged-projects.
     */
    @WithDefault("false")
    boolean hideUnmanagedProjects();

    Map<String, Instance> instances();

    /**
     * A single doco-cd instance from environment variables (DOCO_CD_URL, DOCO_CD_API_KEY, ...; see
     * application.properties), so that a deployment needs no configuration file. Added as instance "doco-cd".
     */
    DocoCd docoCd();

    /** How users log in. */
    Auth auth();

    Map<String, Repository> repositories();

    Map<String, Tenant> tenants();

    Health health();

    Annotations annotations();

    /** What the overview lists as needing attention (unhealthy services, errors in the logs, failed deploys...). */
    Signals signals();

    /**
     * The dashboard's address as users open it, e.g. https://dashboard.example.com. Only for links that leave the
     * browser, such as the project link in an issue.
     */
    Optional<String> publicUrl();

    /** Issue templates for the issues the dashboard opens in a project's repository. */
    Issues issues();

    /** Reactions to alerts that Alertmanager sends to /hooks/alertmanager. */
    Reactions reactions();

    /** The MCP endpoint (/mcp) for AI agents. */
    Mcp mcp();

    interface Mcp {
        /**
         * Off by default: /mcp then answers 404. On, its read-only tools show what the user sees on the pages, with
         * the same login, tenants and roles.
         */
        @WithDefault("false")
        boolean enabled();
    }

    interface Reactions {
        /** Off by default; tenants must allow them too (tenants.&lt;id&gt;.reactions). */
        @WithDefault("false")
        boolean enabled();

        /** The bearer token Alertmanager sends. Required when enabled; mutually exclusive with tokenFile. */
        Optional<String> token();

        Optional<Path> tokenFile();

        /** Only log and answer what would happen. */
        @WithDefault("false")
        boolean dryRun();

        /** How long the same reaction of a service waits before it runs again. */
        @WithDefault("30m")
        Duration cooldown();

        /** At most this many reactions per hour, over all projects. */
        @WithDefault("20")
        int maxPerHour();
    }

    interface Issues {
        /**
         * Qute templates by name (name: file). A built-in template named default is always there; a file named
         * default replaces it.
         */
        Map<String, Path> templates();

        /**
         * Which template an issue type uses: logs, alert, or alert:&lt;alert name&gt; (wins over alert). Types not
         * listed use default.
         */
        @WithName("by-type")
        Map<String, String> byType();
    }

    interface Auth {
        /** oidc: everyone logs in through the OpenID Connect provider. none: no login at all (trusted networks). */
        @WithDefault("oidc")
        AuthMode mode();

        /** With mode none: the role everyone gets in every tenant. Viewer when missing. */
        Optional<AnonymousRole> anonymousRole();
    }

    enum AuthMode {
        OIDC,
        NONE
    }

    enum AnonymousRole {
        VIEWER,
        OPERATOR,
        ADMIN
    }

    /** The single instance from the environment; every value is optional, the instance exists when url is set. */
    interface DocoCd {
        Optional<String> url();

        Optional<String> apiKey();

        Optional<String> metricsUrl();

        Optional<String> publishedHost();

        Optional<String> logsUrl();

        @WithDefault("docker")
        String logsHost();

        Optional<String> prometheusUrl();

        /** Labels that mark the instance's series and alerts: name=value pairs separated by commas. */
        Optional<String> prometheusLabels();

        /** Names of the container metrics' project and service labels: project=...,service=... (both optional). */
        Optional<String> prometheusContainerLabels();
    }

    /** What the dashboard shows from container labels and ports (links, badges, job schedules). */
    interface Annotations {
        /** Ids of annotation providers to switch off, e.g. [traefik, ports]. */
        Optional<List<String>> disabled();
    }

    /** The signal providers: what needs attention. */
    interface Signals {
        /** Ids of signal providers to switch off, e.g. [deploy, logs]. */
        Optional<List<String>> disabled();

        /** How often providers that ask another system (VictoriaLogs, Prometheus) run. */
        @WithDefault("1m")
        Duration interval();

        /** Thresholds for error and warning lines in the logs (VictoriaLogs). */
        SignalLogs logs();
    }

    /** Lines per service and level in the last window; services can set their own with labels. */
    interface SignalLogs {
        /** The time window to count lines in. */
        @WithDefault("15m")
        Duration window();

        /** Error lines in the window from which a service shows up as a warning. */
        @WithDefault("1")
        long errors();

        /** Error lines in the window from which it is critical. */
        @WithDefault("100")
        long errorsCritical();

        /** Warning lines in the window from which a service shows up (as info). */
        @WithDefault("50")
        long warnings();
    }

    /** A doco-cd instance, reached through its REST API. */
    interface Instance {
        /** Display name; the id when missing. */
        Optional<String> name();

        /** Base URL of doco-cd's HTTP_PORT (webhooks, API, health), without /v1. */
        String url();

        /** An API key from doco-cd's API_KEYS. Mutually exclusive with apiKeyFile. */
        Optional<String> apiKey();

        /** File holding the API key (e.g. a Docker secret). */
        Optional<Path> apiKeyFile();

        /** Prometheus endpoint of doco-cd's METRICS_PORT, e.g. http://doco-cd:9120/metrics. Optional. */
        Optional<String> metricsUrl();

        /**
         * Host name or IP under which ports published on this instance's host are reached from the browser, for the
         * port links. Defaults to the host of url, unless that is a Docker service name without a dot (e.g. doco-cd).
         */
        Optional<String> publishedHost();

        /** Where the container logs of this instance's host are stored (VictoriaLogs). Optional. */
        Optional<Logs> logs();

        /** A Prometheus-compatible API with this host's alerts (and later its container metrics). Optional. */
        Optional<Prometheus> prometheus();

        /** Leave out the projects doco-cd did not deploy; dashboard.hide-unmanaged-projects when missing. */
        Optional<Boolean> hideUnmanagedProjects();

        /**
         * Projects ("project") and services ("project/service") that were stopped for good, e.g. after a move to
         * another host. While they are stopped they show as retired instead of as a problem.
         */
        Optional<List<String>> retired();

        /** Docker contexts to query on this instance. */
        @WithDefault("default")
        List<String> contexts();

        /** Whether the instance runs in Swarm mode; auto finds out from the stacks endpoint. */
        @WithDefault("auto")
        SwarmMode swarm();

        /** Connect and read timeout for calls to this instance. */
        @WithDefault("10s")
        Duration timeout();

        /** Timeout for actions that wait for doco-cd (start, stop, deploy ...). */
        @WithDefault("120s")
        Duration actionTimeout();

        Tls tls();
    }

    /**
     * A VictoriaLogs store with the container logs of the instance's host, as shipped by a log agent (e.g. Vector)
     * with the fields host, project and service (Compose project and service), plus level, stream and container.
     */
    interface Logs {
        /** Base URL of VictoriaLogs, e.g. http://victorialogs:9428. */
        String url();

        /** Value of the host field for this instance's host (its default Docker context). */
        String host();
    }

    /**
     * A Prometheus-compatible API (Prometheus, VictoriaMetrics with vmalert, Mimir, Thanos): alerts from
     * /api/v1/alerts, container and host metrics from /api/v1/query(_range). Shared by several instances, labels
     * tell which series and alerts belong to this one.
     */
    interface Prometheus {
        /** Base URL, e.g. http://prometheus:9090. */
        String url();

        /** Label values every series and alert of this instance's host has, e.g. host: fileserver. */
        Map<String, String> labels();

        /** Names of the labels that carry a container's Compose project and service (cAdvisor's by default). */
        ContainerLabels containerLabels();
    }

    interface ContainerLabels {
        @WithDefault(DEFAULT_PROJECT_LABEL)
        String project();

        @WithDefault(DEFAULT_SERVICE_LABEL)
        String service();
    }

    /** cAdvisor's names for the Compose labels (with --whitelisted_container_labels). */
    String DEFAULT_PROJECT_LABEL = "container_label_com_docker_compose_project";
    String DEFAULT_SERVICE_LABEL = "container_label_com_docker_compose_service";

    enum SwarmMode {
        AUTO,
        TRUE,
        FALSE
    }

    interface Tls {
        /** Accept any certificate. Only for testing. */
        @WithDefault("false")
        boolean insecure();

        /** Trust store (PKCS12 or JKS) for self-signed or private CAs. */
        Optional<Path> trustStore();

        Optional<String> trustStorePassword();
    }

    /** A Git repository deployed by one or more instances. */
    interface Repository {
        Optional<String> name();

        /** Clone URL, as doco-cd polls it (HTTPS or SSH). */
        String url();

        /** Branch or tag; the remote HEAD when missing. */
        Optional<String> reference();

        /** Instances that may poll this repository on "Deploy now"; all instances of the tenant when missing. */
        Optional<List<String>> instances();

        RepositoryAuth auth();

        /** Opening issues in this repository (from the UI and on alerts). Off when missing. */
        Optional<RepositoryIssues> issues();

        /**
         * The doco-cd deploy config that lists all projects deployed from this repository. When set, a stopped project
         * the file no longer lists shows as retired. Off when missing.
         */
        Optional<DeployConfigFile> deployConfig();
    }

    /** Where to read a repository's deploy config, with the repository's token (auth.token). */
    interface DeployConfigFile {
        /** Path in the repository, e.g. .doco-cd.yml. */
        String path();

        /** gitea (also Forgejo), github or gitlab. Derived for github.com and gitlab.com. */
        Optional<IssueHost> type();

        /** Base URL of the host's API; derived like {@link RepositoryIssues#apiUrl()}. */
        Optional<String> apiUrl();
    }

    /** How the dashboard opens issues in a repository: the Git host's API and a token that may write issues. */
    interface RepositoryIssues {
        /** gitea (also Forgejo), github or gitlab. Derived for github.com and gitlab.com. */
        Optional<IssueHost> type();

        /**
         * Base URL of the host's API. Derived from the clone URL: https://host/api/v1 (Gitea), https://api.github.com
         * or https://host/api/v3 (GitHub Enterprise), https://host/api/v4 (GitLab).
         */
        Optional<String> apiUrl();

        /** The repository's path on the host (owner/name, GitLab: group/subgroup/name). From the clone URL. */
        Optional<String> path();

        /**
         * Token allowed to read and write issues (Gitea: write:issue and read:user; GitHub: Issues read and write;
         * GitLab: api). Separate from auth.token, which only reads. Mutually exclusive with tokenFile.
         */
        Optional<String> token();

        Optional<Path> tokenFile();

        /** Template per issue type for this repository, wins over dashboard.issues.by-type. */
        @WithName("by-type")
        Map<String, String> byType();
    }

    enum IssueHost {
        GITEA,
        GITHUB,
        GITLAB
    }

    /** Credentials the dashboard uses to read a private repository (health check, current revision). */
    interface RepositoryAuth {
        /** User name for HTTP Basic auth. GitHub: x-access-token, GitLab: oauth2, Gitea/Forgejo: any user. */
        @WithDefault("x-access-token")
        String username();

        /** Access token. Mutually exclusive with tokenFile. */
        Optional<String> token();

        Optional<Path> tokenFile();

        /** Allow sending the token over plain HTTP. */
        @WithDefault("false")
        boolean allowInsecure();
    }

    /** A group of instances and repositories, and who may see or control them. */
    interface Tenant {
        Optional<String> name();

        List<String> instances();

        /**
         * Repositories of the tenant. When set, runs, jobs, projects, stacks and sync windows are narrowed to these
         * repositories; when missing, the tenant sees everything on its instances.
         */
        Optional<List<String>> repositories();

        /**
         * Limits the tenant to the projects whose containers carry these labels (with repositories: both must match).
         */
        Optional<TenantProjects> projects();

        /** Required with auth.mode oidc; ignored without login. */
        Roles roles();

        /**
         * Whether alerts may start the reactions declared in this tenant's projects (doco-cd-dashboard.on-alert.*
         * labels). Needs dashboard.reactions.enabled too.
         */
        @WithDefault("false")
        boolean reactions();
    }

    /** The projects of a tenant. */
    interface TenantProjects {
        /**
         * Label name -> patterns (* any characters, ? one): a project belongs to the tenant when one of its containers
         * carries every label with a value that matches one of its patterns.
         */
        Map<String, List<String>> labels();
    }

    /** OIDC groups (or roles) per dashboard role. The highest role of a user wins. */
    interface Roles {
        Optional<List<String>> viewer();

        Optional<List<String>> operator();

        Optional<List<String>> admin();
    }

    interface Health {
        /** Whether unreachable instances or repositories make /q/health/ready fail. */
        @WithDefault("false")
        boolean dependenciesInReadiness();

        /** How often the Git repositories are probed. */
        @WithDefault("5m")
        Duration gitInterval();

        @WithDefault("10s")
        Duration gitTimeout();
    }
}
