package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;

/** GitHub and GitHub Enterprise Server (REST API). The issue list also holds pull requests: they are left out. */
class GitHubTracker extends IssueTracker {

    /** GitHub's limit for issue and comment bodies. */
    static final int GITHUB_MAX_BODY = 65_536;

    GitHubTracker(IssuesDef def, ObjectMapper json, HttpClient http, Duration timeout) {
        super(def, json, http, timeout);
    }

    @Override
    protected void authorize(HttpRequest.Builder request) {
        request.header("Authorization", "Bearer " + def.token())
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28");
    }

    private String repo() {
        return "/repos/" + def.path();
    }

    @Override
    public String login() {
        return get("/user").path("login").asString();
    }

    @Override
    public List<Issue> issuesCreatedBy(String login) {
        JsonNode list = get(repo() + "/issues?state=all&per_page=100&sort=created&direction=desc&creator=" + enc(login));
        List<Issue> result = new ArrayList<>();
        for (JsonNode n : list) {
            Issue issue = issue(n);
            if (!n.has("pull_request") && login.equalsIgnoreCase(issue.author())) {
                result.add(issue);
            }
        }
        return result;
    }

    static Issue issue(JsonNode n) {
        return new Issue(n.path("number").asLong(), text(n, "title"), "open".equals(text(n, "state")), text(n, "body"),
                text(n, "html_url"), n.path("user").path("login").asString(null), text(n, "created_at"),
                text(n, "updated_at"));
    }

    @Override
    public Issue create(String title, String body, List<String> labels, List<String> assignees) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("title", title);
        request.put("body", body);
        if (!labels.isEmpty()) {
            request.put("labels", labels);
        }
        if (!assignees.isEmpty()) {
            request.put("assignees", assignees);
        }
        return issue(send("POST", repo() + "/issues", request));
    }

    @Override
    public void edit(long number, String body, boolean reopen) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("body", body);
        if (reopen) {
            request.put("state", "open");
        }
        send("PATCH", repo() + "/issues/" + number, request);
    }

    @Override
    public void comment(long number, String body) {
        send("POST", repo() + "/issues/" + number + "/comments", Map.of("body", body));
    }

    @Override
    public int maxBodyLength() {
        return Math.min(MAX_BODY, GITHUB_MAX_BODY);
    }

    @Override
    public String issuesPage() {
        String api = def.apiUrl().toString();
        String web = api.equals("https://api.github.com") ? "https://github.com"
                : api.endsWith("/api/v3") ? api.substring(0, api.length() - "/api/v3".length()) : api;
        return web + "/" + def.path() + "/issues";
    }
}
