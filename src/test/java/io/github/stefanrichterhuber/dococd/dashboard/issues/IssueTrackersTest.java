package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.IssueHost;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueTracker.IssueHostException;

/** The GitHub and GitLab clients against a small fake (Gitea is covered by IssuesApiTest with WireMock). */
class IssueTrackersTest {

    record Call(String method, String uri, String auth, String body) {
    }

    HttpServer server;
    List<Call> calls = new CopyOnWriteArrayList<>();
    /** Answers by "METHOD path" (without query). */
    Map<String, String> answers;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(new Call(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Authorization"), body));
            String answer = answers.get(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath());
            byte[] bytes = (answer == null ? "{\"message\":\"nope\"}" : answer).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(answer == null ? 404 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    <T extends IssueTracker> T tracker(IssueHost host, String path) {
        IssuesDef def = new IssuesDef(host, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api"),
                path, "secret-token", Map.of());
        HttpClient http = HttpClient.newHttpClient();
        @SuppressWarnings("unchecked")
        T t = (T) switch (host) {
            case GITHUB -> new GitHubTracker(def, JsonMapper.builder().build(), http, Duration.ofSeconds(2));
            case GITLAB -> new GitLabTracker(def, JsonMapper.builder().build(), http, Duration.ofSeconds(2));
            case GITEA -> new GiteaTracker(def, JsonMapper.builder().build(), http, Duration.ofSeconds(2));
        };
        return t;
    }

    @Test
    void gitHub() {
        answers = Map.of(
                "GET /api/user", "{\"login\":\"bot\"}",
                "GET /api/repos/acme/app/issues", """
                        [{"number":3,"title":"t","state":"open","body":"b","html_url":"u3","user":{"login":"bot"}},
                         {"number":2,"title":"pr","state":"open","body":"b","user":{"login":"bot"},"pull_request":{}},
                         {"number":1,"title":"x","state":"closed","body":"b","user":{"login":"alice"}}]""",
                "POST /api/repos/acme/app/issues", "{\"number\":4,\"state\":\"open\",\"user\":{\"login\":\"bot\"}}",
                "PATCH /api/repos/acme/app/issues/3", "{}",
                "POST /api/repos/acme/app/issues/3/comments", "{}");
        GitHubTracker t = tracker(IssueHost.GITHUB, "acme/app");
        assertEquals("bot", t.login());
        List<Issue> issues = t.issuesCreatedBy("bot");
        assertEquals(List.of(3L), issues.stream().map(Issue::number).toList(), "no pull requests, no foreign issues");
        assertTrue(calls.get(1).uri().contains("state=all") && calls.get(1).uri().contains("creator=bot"));
        assertEquals("Bearer secret-token", calls.get(0).auth());
        assertEquals(4, t.create("T", "B", List.of("bug"), List.of("fix-bot")).number());
        assertEquals("{\"title\":\"T\",\"body\":\"B\",\"labels\":[\"bug\"],\"assignees\":[\"fix-bot\"]}",
                calls.get(2).body());
        t.edit(3, "new", true);
        assertEquals("{\"body\":\"new\",\"state\":\"open\"}", calls.get(3).body());
        t.comment(3, "c");
        assertEquals("{\"body\":\"c\"}", calls.get(4).body());
        assertEquals(65_536 > IssueTracker.MAX_BODY ? IssueTracker.MAX_BODY : 65_536, t.maxBodyLength());
        assertTrue(t.issuesPage().endsWith("/acme/app/issues"));
    }

    @Test
    void gitLab() {
        answers = Map.of(
                "GET /api/user", "{\"username\":\"bot\"}",
                "GET /api/projects/group%2Fsub%2Fapp/issues", """
                        [{"iid":7,"title":"t","state":"closed","description":"d","web_url":"u7","author":{"username":"bot"}}]""",
                "GET /api/users", "[{\"id\":42,\"username\":\"fix-bot\"}]",
                "POST /api/projects/group%2Fsub%2Fapp/issues", "{\"iid\":8,\"state\":\"opened\",\"author\":{\"username\":\"bot\"}}",
                "PUT /api/projects/group%2Fsub%2Fapp/issues/7", "{}",
                "POST /api/projects/group%2Fsub%2Fapp/issues/7/notes", "{}");
        GitLabTracker t = tracker(IssueHost.GITLAB, "group/sub/app");
        assertEquals("bot", t.login());
        Issue issue = t.issuesCreatedBy("bot").getFirst();
        assertEquals(7, issue.number());
        assertFalse(issue.open());
        assertEquals("d", issue.body());
        assertTrue(calls.get(1).uri().contains("author_username=bot"), calls.get(1).uri());
        Issue created = t.create("T", "B", List.of("bug", "ai"), List.of("fix-bot"));
        assertTrue(created.open());
        assertEquals("{\"title\":\"T\",\"description\":\"B\",\"labels\":\"bug,ai\",\"assignee_ids\":[42]}",
                calls.get(3).body());
        t.edit(7, "new", true);
        assertEquals("{\"description\":\"new\",\"state_event\":\"reopen\"}", calls.get(4).body());
        t.comment(7, "c");
        assertTrue(calls.get(5).uri().endsWith("/issues/7/notes"));
    }

    @Test
    void errorsNameTheProblemNotTheToken() {
        answers = Map.of();
        GiteaTracker t = tracker(IssueHost.GITEA, "acme/app");
        IssueHostException e = assertThrows(IssueHostException.class, () -> t.comment(1, "x"));
        assertEquals(404, e.status());
        assertFalse(e.getMessage().contains("secret-token"));
        assertTrue(e.getMessage().contains("does not know /repos/acme/app/issues/1/comments"), e.getMessage());
    }
}
