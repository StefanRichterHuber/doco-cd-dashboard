package io.github.stefanrichterhuber.dococd.dashboard.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.IssueHost;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.DeployConfigDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;

class DeployConfigsTest {

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final DeployConfigs configs = new DeployConfigs(Duration.ofSeconds(5));
    private HttpServer server;
    private volatile int status = 200;
    private volatile String body = "name: shop\n---\nname: docs\n";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    RepoDef repo(IssueHost host) {
        URI api = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api");
        return new RepoDef("infra", "Infra", "https://git.example.com/acme/infra.git", "git.example.com/acme/infra",
                Optional.of("main"), List.of(), "x", Optional.of("t0k"), false, Optional.empty(),
                Optional.of(new DeployConfigDef(host, api, "acme/infra", "deploy/.doco-cd.yml")));
    }

    static RepoStatus head(String sha) {
        return new RepoStatus("infra", RepoStatus.State.UP, true, "ok", 1L, "refs/heads/main", sha, null, null);
    }

    @Test
    void readsTheFileOncePerCommit() {
        assertNull(configs.get("infra"));
        configs.refresh(repo(IssueHost.GITEA), head("a1"));
        configs.refresh(repo(IssueHost.GITEA), head("a1"));
        assertEquals(new DeployConfigs.Projects("deploy/.doco-cd.yml", "refs/heads/main", Set.of("shop", "docs")),
                configs.get("infra"));
        body = "name: shop\n";
        configs.refresh(repo(IssueHost.GITEA), head("b2"));
        assertEquals(Set.of("shop"), configs.get("infra").names());
        assertEquals(List.of("/api/repos/acme/infra/raw/deploy/.doco-cd.yml?ref=a1 token t0k",
                "/api/repos/acme/infra/raw/deploy/.doco-cd.yml?ref=b2 token t0k"), requests);
    }

    @Test
    void asksGitHubAndGitLabTheirWay() {
        configs.refresh(repo(IssueHost.GITHUB), head("a1"));
        configs.refresh(repo(IssueHost.GITLAB), head("b2"));
        assertEquals(List.of("/api/repos/acme/infra/contents/deploy/.doco-cd.yml?ref=a1 Bearer t0k",
                "/api/projects/acme%2Finfra/repository/files/deploy%2F.doco-cd.yml/raw?ref=b2 Bearer t0k"), requests);
    }

    @Test
    void keepsTheLastProjectsWhenTheHostFailsAndAsksAgain() {
        configs.refresh(repo(IssueHost.GITEA), head("a1"));
        status = 502;
        configs.refresh(repo(IssueHost.GITEA), head("b2"));
        assertEquals(Set.of("shop", "docs"), configs.get("infra").names());
        status = 200;
        body = "name: docs\n";
        configs.refresh(repo(IssueHost.GITEA), head("b2"));
        assertEquals(Set.of("docs"), configs.get("infra").names());
    }

    @Test
    void aMissingOrUnclearFileMeansNotKnown() {
        configs.refresh(repo(IssueHost.GITEA), head("a1"));
        status = 404;
        configs.refresh(repo(IssueHost.GITEA), head("b2"));
        assertNull(configs.get("infra"));
        status = 200;
        configs.refresh(repo(IssueHost.GITEA), head("c3"));
        body = "auto_discovery: true\n";
        configs.refresh(repo(IssueHost.GITEA), head("d4"));
        assertNull(configs.get("infra"));
    }

    @Test
    void namesOnlyWhenTheFileTellsAll() {
        assertEquals(Optional.of(Set.of("a", "b", "c")),
                DeployConfigs.names("# comment\nname: a\n---\n- name: b\n- name: c\n  auto_discovery: {enabled: false}\n---\n"));
        for (String unclear : List.of("", "name: a\n---\nworking_dir: b\n", "name: [a\n", "just text",
                "name: a\nauto_discovery:\n  enabled: true\n", "name: a\nauto_discover: true\n")) {
            assertEquals(Optional.empty(), DeployConfigs.names(unclear), unclear);
        }
    }
}
