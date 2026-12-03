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

/**
 * GitLab (API v4). Issues are numbered per project (iid); the body is called description; assignees are set by user
 * id, looked up by user name.
 */
class GitLabTracker extends IssueTracker {

    GitLabTracker(IssuesDef def, ObjectMapper json, HttpClient http, Duration timeout) {
        super(def, json, http, timeout);
    }

    @Override
    protected void authorize(HttpRequest.Builder request) {
        request.header("Authorization", "Bearer " + def.token());
    }

    private String project() {
        return "/projects/" + enc(def.path());
    }

    @Override
    public String login() {
        return get("/user").path("username").asString();
    }

    @Override
    public List<Issue> issuesCreatedBy(String login) {
        JsonNode list = get(project() + "/issues?scope=all&per_page=100&order_by=created_at&sort=desc&author_username="
                + enc(login));
        List<Issue> result = new ArrayList<>();
        for (JsonNode n : list) {
            Issue issue = issue(n);
            if (login.equalsIgnoreCase(issue.author())) {
                result.add(issue);
            }
        }
        return result;
    }

    static Issue issue(JsonNode n) {
        return new Issue(n.path("iid").asLong(), text(n, "title"), "opened".equals(text(n, "state")),
                text(n, "description"), text(n, "web_url"), n.path("author").path("username").asString(null),
                text(n, "created_at"), text(n, "updated_at"));
    }

    @Override
    public Issue create(String title, String body, List<String> labels, List<String> assignees) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("title", title);
        request.put("description", body);
        if (!labels.isEmpty()) {
            request.put("labels", String.join(",", labels));
        }
        List<Long> ids = new ArrayList<>();
        for (String name : assignees) {
            JsonNode users = get("/users?username=" + enc(name));
            if (users.size() > 0) {
                ids.add(users.get(0).path("id").asLong());
            }
        }
        if (!ids.isEmpty()) {
            request.put("assignee_ids", ids);
        }
        return issue(send("POST", project() + "/issues", request));
    }

    @Override
    public void edit(long number, String body, boolean reopen) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("description", body);
        if (reopen) {
            request.put("state_event", "reopen");
        }
        send("PUT", project() + "/issues/" + number, request);
    }

    @Override
    public void comment(long number, String body) {
        send("POST", project() + "/issues/" + number + "/notes", Map.of("body", body));
    }

    @Override
    public String issuesPage() {
        String api = def.apiUrl().toString();
        String web = api.endsWith("/api/v4") ? api.substring(0, api.length() - "/api/v4".length()) : api;
        return web + "/" + def.path() + "/-/issues";
    }
}
