package io.github.stefanrichterhuber.dococd.dashboard.git;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.DeployConfigDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;

/**
 * The projects that the deploy configs (e.g. .doco-cd.yml) of the repositories list, for repositories with
 * deploy-config set. Read through the Git host's API whenever the reference points to a new commit.
 * <p>
 * When the host cannot be asked, the last known projects stay. When the file is missing or does not tell all project
 * names (invalid, or with auto-discovery), the projects are not known.
 */
@Singleton
public class DeployConfigs {

    private static final Logger LOG = Logger.getLogger(DeployConfigs.class);

    /** The project names a deploy config lists; ref: the full name of the reference it was read from. */
    public record Projects(String file, String ref, Set<String> names) {
    }

    /** projects: null when the file of that commit does not tell them. */
    private record Loaded(String sha, Projects projects) {
    }

    private final Duration timeout;
    private final HttpClient client;
    private final Map<String, Loaded> loaded = new ConcurrentHashMap<>();

    @Inject
    public DeployConfigs(DashboardConfig config) {
        this(config.health().gitTimeout());
    }

    DeployConfigs(Duration timeout) {
        this.timeout = timeout;
        this.client = HttpClients.create(timeout, false, Optional.empty(), Optional.empty());
    }

    /** The projects the repository's deploy config lists, or null when they are not known. */
    public Projects get(String repoId) {
        Loaded l = loaded.get(repoId);
        return l == null ? null : l.projects();
    }

    /** Reads the repository's deploy config if it is configured and the probe found another commit than last time. */
    void refresh(RepoDef repo, RepoStatus head) {
        if (repo.deployConfig().isEmpty() || head.sha() == null) {
            return;
        }
        Loaded previous = loaded.get(repo.id());
        if (previous != null && previous.sha().equals(head.sha())) {
            return;
        }
        DeployConfigDef def = repo.deployConfig().get();
        try {
            HttpResponse<String> response = client.send(request(repo, def, head.sha()),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                LOG.warnf("%s has no %s at %s (or the token may not read it)", repo.id(), def.path(), head.sha());
                loaded.put(repo.id(), new Loaded(head.sha(), null));
                return;
            }
            if (response.statusCode() != 200) {
                LOG.warnf("Reading %s of %s failed: HTTP %d", def.path(), repo.id(), response.statusCode());
                return;
            }
            Optional<Set<String>> names = names(response.body());
            if (names.isEmpty()) {
                LOG.warnf("%s of %s does not list all projects by name; stopped projects do not show as retired",
                        def.path(), repo.id());
            }
            loaded.put(repo.id(), new Loaded(head.sha(),
                    names.map(n -> new Projects(def.path(), head.ref(), n)).orElse(null)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOG.warnf("Reading %s of %s failed: %s", def.path(), repo.id(), DocoCdClients.rootMessage(e));
        }
    }

    private HttpRequest request(RepoDef repo, DeployConfigDef def, String sha) {
        String file = Arrays.stream(def.path().split("/")).map(DeployConfigs::encode).collect(Collectors.joining("/"));
        String path = switch (def.host()) {
            case GITEA -> "/repos/" + def.repository() + "/raw/" + file;
            case GITHUB -> "/repos/" + def.repository() + "/contents/" + file;
            case GITLAB -> "/projects/" + encode(def.repository()) + "/repository/files/" + encode(def.path()) + "/raw";
        };
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(def.apiUrl() + path + "?ref=" + sha))
                .timeout(timeout).header("User-Agent", "doco-cd-dashboard").GET();
        switch (def.host()) {
            case GITEA -> repo.token().ifPresent(t -> request.header("Authorization", "token " + t));
            case GITHUB -> {
                request.header("Accept", "application/vnd.github.raw+json");
                repo.token().ifPresent(t -> request.header("Authorization", "Bearer " + t));
            }
            case GITLAB -> repo.token().ifPresent(t -> request.header("Authorization", "Bearer " + t));
        }
        return request.build();
    }

    private static String encode(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * The names of all deployments in a deploy config (one or more YAML documents, each a deployment or a list of
     * them), or empty when the file does not tell all of them.
     */
    static Optional<Set<String>> names(String yaml) {
        List<Object> deployments = new ArrayList<>();
        try {
            for (Object document : new Yaml(new SafeConstructor(new LoaderOptions())).loadAll(yaml)) {
                if (document instanceof List<?> list) {
                    deployments.addAll(list);
                } else if (document != null) {
                    deployments.add(document);
                }
            }
        } catch (YAMLException e) {
            return Optional.empty();
        }
        Set<String> names = new HashSet<>();
        for (Object o : deployments) {
            if (!(o instanceof Map<?, ?> d) || on(d.get("auto_discovery")) || on(d.get("auto_discover"))
                    || d.get("name") == null || d.get("name").toString().isBlank()) {
                return Optional.empty();
            }
            names.add(d.get("name").toString().strip());
        }
        return names.isEmpty() ? Optional.empty() : Optional.of(Set.copyOf(names));
    }

    /** Whether an option is on: true, or a block that does not say enabled: false. */
    private static boolean on(Object option) {
        if (option instanceof Map<?, ?> block) {
            return !Boolean.FALSE.equals(block.get("enabled"));
        }
        return option != null && !Boolean.FALSE.equals(option);
    }
}
