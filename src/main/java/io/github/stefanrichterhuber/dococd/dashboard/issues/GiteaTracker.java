package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;

/** Gitea and Forgejo (API v1). Labels are set by id: names are looked up in the repository's labels. */
class GiteaTracker extends IssueTracker {

    GiteaTracker(IssuesDef def, ObjectMapper json, HttpClient http, Duration timeout) {
        super(def, json, http, timeout);
    }

    @Override
    protected void authorize(HttpRequest.Builder request) {
        request.header("Authorization", "token " + def.token());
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
        JsonNode list = get(repo() + "/issues?state=all&type=issues&limit=50&page=1&created_by=" + enc(login));
        List<Issue> result = new ArrayList<>();
        for (JsonNode n : list) {
            Issue issue = issue(n);
            // in case an older server ignores created_by
            if (login.equalsIgnoreCase(issue.author())) {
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
            request.put("labels", labelIds(labels));
        }
        if (!assignees.isEmpty()) {
            request.put("assignees", assignees);
        }
        return issue(send("POST", repo() + "/issues", request));
    }

    /** Ids of the labels that exist in the repository (or its organization); unknown names are left out. */
    private List<Long> labelIds(List<String> names) {
        Map<String, Long> ids = new LinkedHashMap<>();
        for (JsonNode l : get(repo() + "/labels?limit=100")) {
            ids.put(l.path("name").asString("").toLowerCase(Locale.ROOT), l.path("id").asLong());
        }
        return names.stream().map(n -> ids.get(n.toLowerCase(Locale.ROOT))).filter(java.util.Objects::nonNull)
                .toList();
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
    public String issuesPage() {
        return webBase() + "/" + def.path() + "/issues";
    }

    /** https://host for https://host/api/v1. */
    String webBase() {
        String api = def.apiUrl().toString();
        return api.endsWith("/api/v1") ? api.substring(0, api.length() - "/api/v1".length()) : api;
    }
}
