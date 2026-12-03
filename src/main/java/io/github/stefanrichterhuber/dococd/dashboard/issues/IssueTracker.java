package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;

/**
 * The issues of one repository on its Git host (Gitea/Forgejo, GitHub, GitLab), with the repository's issue token.
 * Only what the dashboard needs: who the token belongs to, the issues it created, create, edit the body (and reopen),
 * comment.
 */
public abstract class IssueTracker {

    /** A call to the Git host failed: its message never contains the token. */
    public static class IssueHostException extends RuntimeException {
        private final int status;

        public IssueHostException(String message, int status) {
            super(message);
            this.status = status;
        }

        /** The host's HTTP status, 0 when it did not answer. */
        public int status() {
            return status;
        }
    }

    /** A body larger than this is cut (the hosts allow at least 64 KiB; the marker needs room too). */
    public static final int MAX_BODY = 60_000;

    protected final IssuesDef def;
    protected final ObjectMapper json;
    private final HttpClient http;
    private final Duration timeout;

    protected IssueTracker(IssuesDef def, ObjectMapper json, HttpClient http, Duration timeout) {
        this.def = def;
        this.json = json;
        this.http = http;
        this.timeout = timeout;
    }

    /** The login of the token's owner. */
    public abstract String login();

    /** Issues created by the user, newest first, open and closed (at most 100). */
    public abstract List<Issue> issuesCreatedBy(String login);

    public abstract Issue create(String title, String body, List<String> labels, List<String> assignees);

    /** Replaces the body; reopens the issue when asked. */
    public abstract void edit(long number, String body, boolean reopen);

    public abstract void comment(long number, String body);

    public int maxBodyLength() {
        return MAX_BODY;
    }

    /** The web page of the repository's issue list, for links. */
    public abstract String issuesPage();

    // ---- HTTP ----

    protected abstract void authorize(HttpRequest.Builder request);

    protected JsonNode get(String path) {
        return send("GET", path, null);
    }

    protected JsonNode send(String method, String path, Object body) {
        URI uri = URI.create(def.apiUrl() + path);
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(timeout).header("Accept", "application/json");
        authorize(b);
        if (body == null) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        HttpResponse<String> response;
        try {
            response = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IssueHostException("interrupted", 0);
        } catch (Exception e) {
            throw new IssueHostException(host() + " is not reachable: " + DocoCdClients.rootMessage(e), 0);
        }
        int status = response.statusCode();
        if (status / 100 != 2) {
            String message = switch (status) {
                case 401 -> host() + " rejected the issue token of " + def.path();
                case 403 -> host() + " denied " + method + " " + pathOnly(path) + ": the issue token lacks a permission";
                case 404 -> host() + " does not know " + pathOnly(path) + " (or the token may not see it)";
                default -> host() + " answered " + status + " to " + method + " " + pathOnly(path) + ": "
                        + abbreviate(response.body());
            };
            throw new IssueHostException(message, status);
        }
        return response.body() == null || response.body().isBlank() ? json.createObjectNode()
                : json.readTree(response.body());
    }

    private String host() {
        return def.apiUrl().getHost();
    }

    private static String pathOnly(String path) {
        int q = path.indexOf('?');
        return q < 0 ? path : path.substring(0, q);
    }

    protected static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    protected static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String flat = s.replaceAll("\\s+", " ").strip();
        return flat.length() > 200 ? flat.substring(0, 200) + "…" : flat;
    }
}
