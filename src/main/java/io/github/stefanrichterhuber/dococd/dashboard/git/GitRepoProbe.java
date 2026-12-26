package io.github.stefanrichterhuber.dococd.dashboard.git;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.RepoUrls;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus.State;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;

/**
 * Checks that every configured repository is reachable (with its token, if any) and finds the commit its reference
 * points to, using the first step of Git's smart HTTP protocol. No clone, no Git binary. SSH URLs are not probed.
 */
@Singleton
public class GitRepoProbe {

    private static final Logger LOG = Logger.getLogger(GitRepoProbe.class);

    private final Registry registry;
    private final LiveEvents events;
    private final DeployConfigs deployConfigs;
    private final Duration timeout;
    private final HttpClient client;
    private final Map<String, RepoStatus> statuses = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @Inject
    public GitRepoProbe(Registry registry, LiveEvents events, DashboardConfig config, DeployConfigs deployConfigs) {
        this.deployConfigs = deployConfigs;
        this.registry = registry;
        this.events = events;
        this.timeout = config.health().gitTimeout();
        this.client = HttpClients.create(timeout, false, Optional.empty(), Optional.empty());
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    public RepoStatus status(String repoId) {
        return statuses.getOrDefault(repoId, RepoStatus.unknown(repoId));
    }

    @Scheduled(identity = "git-probe", every = "${dashboard.health.git-interval}", delayed = "2s",
            concurrentExecution = ConcurrentExecution.SKIP)
    public void probeAll() {
        List<Future<?>> running = new ArrayList<>();
        for (RepoDef repo : registry.repositories()) {
            running.add(executor.submit(() -> probeAndStore(repo)));
        }
        for (Future<?> f : running) {
            try {
                f.get();
            } catch (Exception e) {
                LOG.debugf(e, "git probe failed");
            }
        }
    }

    /** Probes one repository now (e.g. after a deployment) and stores the result. */
    public RepoStatus probeAndStore(RepoDef repo) {
        RepoStatus previous = status(repo.id());
        RepoStatus status = probe(repo, previous.lastSuccess());
        statuses.put(repo.id(), status);
        deployConfigs.refresh(repo, status);
        events.publish("repository", repo.id());
        return status;
    }

    RepoStatus probe(RepoDef repo, Instant lastSuccess) {
        Instant now = Instant.now();
        if (RepoUrls.isSsh(repo.url())) {
            return new RepoStatus(repo.id(), State.UP, false, "SSH URL: not probed by the dashboard", null, null,
                    null, now, lastSuccess);
        }
        String base = repo.url().replaceAll("/+$", "");
        URI uri = URI.create(base + "/info/refs?service=git-upload-pack");
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("User-Agent", "git/2.0 (doco-cd-dashboard)")
                .header("Accept", "application/x-git-upload-pack-advertisement").GET();
        repo.token().ifPresent(token -> request.header("Authorization", "Basic " + Base64.getEncoder()
                .encodeToString((repo.username() + ":" + token).getBytes(StandardCharsets.UTF_8))));
        long start = System.nanoTime();
        try {
            HttpResponse<byte[]> response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            long latency = Duration.ofNanos(System.nanoTime() - start).toMillis();
            int code = response.statusCode();
            if (code == 401 || code == 403) {
                String message = repo.token().isPresent() ? "token rejected (HTTP " + code + ")"
                        : "repository needs a token (HTTP " + code + ")";
                return down(repo, message, latency, now, lastSuccess);
            }
            if (code == 404) {
                return down(repo, repo.token().isPresent() ? "repository not found (HTTP 404)"
                        : "repository not found, or private and no token configured (HTTP 404)", latency, now,
                        lastSuccess);
            }
            if (code >= 300 && code < 400) {
                String location = response.headers().firstValue("Location").map(RepoUrls::redact).orElse("?");
                return down(repo, "redirected to " + location + "; use that URL", latency, now, lastSuccess);
            }
            if (code != 200) {
                return down(repo, "Git server answered HTTP " + code, latency, now, lastSuccess);
            }
            PktLineParser.Refs refs = PktLineParser.parse(response.body());
            Optional<PktLineParser.Resolved> resolved = refs.resolve(repo.reference());
            if (resolved.isEmpty()) {
                return down(repo, "reference '" + repo.reference().orElse("HEAD") + "' not found", latency, now,
                        lastSuccess);
            }
            return new RepoStatus(repo.id(), State.UP, true, "reachable", latency, resolved.get().ref(),
                    resolved.get().sha(), now, now);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return down(repo, "interrupted", null, now, lastSuccess);
        } catch (IllegalArgumentException e) {
            return down(repo, "unexpected answer: " + e.getMessage(), null, now, lastSuccess);
        } catch (Exception e) {
            return down(repo, "not reachable: " + DocoCdClients.rootMessage(e), null, now, lastSuccess);
        }
    }

    private static RepoStatus down(RepoDef repo, String message, Long latency, Instant now, Instant lastSuccess) {
        return new RepoStatus(repo.id(), State.DOWN, true, message, latency, null, null, now, lastSuccess);
    }
}
