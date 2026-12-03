package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.quarkus.qute.TemplateData;

/**
 * What an issue template sees, and nothing else: copies of the values, never the dashboard's own objects, so a
 * template cannot reach tokens or configuration. alert is null for issues about logs; logs is null when the instance
 * has no log store.
 *
 * @param type        logs or alert
 * @param findings    the body: all findings; the comment: only the new ones
 * @param link        the project's page in the dashboard (needs dashboard.public-url), or null
 * @param triggeredBy the user who opened the issue, or alertmanager
 */
public record IssueModel(String type, ProjectData project, InstanceData instance, RepositoryData repository,
        DeployData deploy, AlertData alert, LogsData logs, List<Finding> findings, String link, String triggeredBy) {

    @TemplateData
    public record ProjectData(String name, String context, String status, List<String> services) {
    }

    @TemplateData
    public record InstanceData(String id, String name) {
    }

    /** url: the clone URL without credentials. */
    @TemplateData
    public record RepositoryData(String id, String name, String url, String reference) {
    }

    @TemplateData
    public record RunData(String at, String status, String trigger, String revision) {
    }

    /** The deployed revision and when; runs: doco-cd's last runs of the repository, newest first. */
    @TemplateData
    public record DeployData(String revision, String at, List<RunData> runs) {
    }

    @TemplateData
    public record AlertData(String name, String state, String severity, String summary, String description,
            String since, String service, Map<String, String> labels) {
    }

    @TemplateData
    public record LogLineData(String time, String service, String level, String message) {
    }

    /**
     * Logs of the window from-to: lines per level, the error lines (errors: how many, lines: the newest, text: the
     * same as plain text, one per line), the LogsQL filter, and an error when the log store could not be asked.
     */
    @TemplateData
    public record LogsData(String from, String to, String query, Map<String, Long> counts, long errors,
            List<LogLineData> lines, String text, String error) {
    }

    /** The template's data by name. */
    public Map<String, Object> data() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", type);
        data.put("project", project);
        data.put("instance", instance);
        data.put("repository", repository);
        data.put("deploy", deploy);
        data.put("alert", alert);
        data.put("logs", logs);
        data.put("findings", findings);
        data.put("link", link);
        data.put("triggeredBy", triggeredBy);
        return data;
    }

    public IssueModel withFindings(List<Finding> other) {
        return new IssueModel(type, project, instance, repository, deploy, alert, logs, other, link, triggeredBy);
    }

    /** Data to try templates with at startup: every value set. */
    static IssueModel sample(String type) {
        Finding error = Finding.error("app", "payment provider timed out after 3000 ms", 4, "2026-12-03T10:00:00Z");
        AlertData alert = "logs".equals(type) ? null
                : new AlertData("LogErrorsSustained", "firing", "warning", "shop logs errors", "Errors for 10 minutes",
                        "2026-12-03T09:50:00Z", "app", Map.of("host", "pi", "project", "shop", "service", "app"));
        return new IssueModel(type, new ProjectData("shop", "default", "running(2)", List.of("app", "db")),
                new InstanceData("pi", "Pi"), new RepositoryData("shop", "Shop", "https://git.example.com/acme/shop.git",
                        "main"),
                new DeployData("3f1c2a9b8e7d", "2026-12-03T09:15:00Z",
                        List.of(new RunData("2026-12-03T09:15:00Z", "succeeded", "webhook", "3f1c2a9b8e7d"))),
                alert, new LogsData("2026-12-03T09:00:00Z", "2026-12-03T10:00:00Z", "host:=\"pi\" project:=\"shop\"",
                        new java.util.TreeMap<>(Map.of("error", 4L, "info", 120L)), 4,
                        List.of(new LogLineData("2026-12-03T10:00:00Z", "app", "error",
                                "payment provider timed out after 3000 ms")),
                        "2026-12-03T10:00:00Z app payment provider timed out after 3000 ms", null),
                List.of(error), "https://dashboard.example.com/t/acme/i/pi/projects/shop", "someone");
    }
}
