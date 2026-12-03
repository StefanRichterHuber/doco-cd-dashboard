package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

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
    }

    /** What the dashboard shows from container labels and ports (links, badges, job schedules). */
    interface Annotations {
        /** Ids of annotation providers to switch off, e.g. [traefik, ports]. */
        Optional<List<String>> disabled();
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

        /** Required with auth.mode oidc; ignored without login. */
        Roles roles();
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
