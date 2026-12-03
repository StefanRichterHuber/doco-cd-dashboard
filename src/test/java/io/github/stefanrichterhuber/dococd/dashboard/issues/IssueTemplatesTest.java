package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.IssueHost;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.quarkus.qute.Engine;
import io.quarkus.runtime.configuration.ConfigurationException;
import io.quarkus.test.junit.QuarkusTest;

/** Issue templates with the dashboard's Qute engine (extensions and template data as in production). */
@QuarkusTest
class IssueTemplatesTest {

    static final String BOT = """
            {#fragment id=title}[{project.name}] {alert.name}{/fragment}
            {#fragment id=labels}incident, ai-fix{/fragment}
            {#fragment id=assignees}
            fix-bot
            {/fragment}
            {#fragment id=body}
            @fix-bot please look: {alert.summary.md}, deployed {deploy.revision}.
            {logs.text.codeBlock}
            {/fragment}
            """;

    @Inject
    Engine engine;

    @TempDir
    Path dir;

    IssueTemplates templates(Map<String, String> texts, Map<String, String> byType, List<RepoDef> repos)
            throws Exception {
        Map<String, Path> files = new java.util.TreeMap<>();
        for (var e : texts.entrySet()) {
            Path f = dir.resolve(e.getKey() + ".md");
            Files.writeString(f, e.getValue());
            files.put(e.getKey(), f);
        }
        return new IssueTemplates(engine, files, byType, repos);
    }

    static String problems(ThrowingSupplier s) {
        return assertThrows(ConfigurationException.class, s::get).getMessage();
    }

    interface ThrowingSupplier {
        Object get() throws Exception;
    }

    @Test
    void theBuiltInTemplateCoversAlertsAndLogs() throws Exception {
        IssueTemplates t = templates(Map.of(), Map.of(), List.of());
        var alert = t.render(IssueTemplates.DEFAULT, IssueModel.sample("alert"));
        assertEquals("[shop] LogErrorsSustained: shop logs errors", alert.title());
        assertTrue(alert.body().startsWith("**LogErrorsSustained** is firing (warning) since 2026-12-03T09:50:00Z"),
                alert.body());
        assertTrue(alert.body().contains("| Repository | Shop (main) |"), alert.body());
        assertTrue(alert.body().contains("- 4× `app`: payment provider timed out after \\<n\\> ms"), alert.body());
        assertTrue(alert.body().contains("error: 4, info: 120"), alert.body());
        assertTrue(alert.body().contains("```text\n2026-12-03T10:00:00Z app payment"), alert.body());
        assertTrue(alert.body().endsWith("Opened by doco-cd dashboard for someone."), alert.body());
        assertTrue(alert.labels().isEmpty());
        assertTrue(alert.comment().startsWith("New since the last report (for someone):"), alert.comment());

        var logs = t.render(IssueTemplates.DEFAULT, IssueModel.sample("logs"));
        assertEquals("[shop] 4 error lines on Pi", logs.title());
        assertTrue(logs.body().startsWith("| | |"), logs.body());
    }

    @Test
    void userTemplatesSetLabelsAndAssigneesForBots() throws Exception {
        IssueTemplates t = templates(Map.of("bot-fix", BOT), Map.of("alert:LogCrash", "bot-fix"), List.of());
        assertEquals(List.of("bot-fix", "default"), t.names());
        var r = t.render("bot-fix", IssueModel.sample("alert"));
        assertEquals("[shop] LogErrorsSustained", r.title());
        assertEquals(List.of("incident", "ai-fix"), r.labels());
        assertEquals(List.of("fix-bot"), r.assignees());
        // the template's own mention stays, the alert's text cannot mention anyone
        assertTrue(r.body().startsWith("@fix-bot please look: shop logs errors, deployed 3f1c2a9b8e7d."), r.body());
        assertTrue(r.comment().startsWith("New since the last report"), "the built-in comment");
    }

    @Test
    void theTemplateIsChosenByTypeAndRepository() throws Exception {
        RepoDef repo = new RepoDef("shop", "Shop", "https://git.example.com/acme/shop.git", "git.example.com/acme/shop",
                Optional.empty(), List.of(), "x", Optional.empty(), false, Optional.of(new IssuesDef(IssueHost.GITEA,
                        java.net.URI.create("https://git.example.com/api/v1"), "acme/shop", "t",
                        Map.of("alert", "bot-fix"))));
        IssueTemplates t = templates(Map.of("bot-fix", BOT, "plain", BOT), Map.of("alert", "plain",
                "alert:LogCrash", "bot-fix"), List.of(repo));
        assertEquals("bot-fix", t.choose("alert", "LogCrash", Optional.empty()));
        assertEquals("plain", t.choose("alert", "DiskFull", Optional.empty()));
        assertEquals("default", t.choose("logs", null, Optional.empty()));
        // the repository's alert wins over the dashboard's alert, not over its alert:<name>
        assertEquals("bot-fix", t.choose("alert", "DiskFull", Optional.of(repo)));
        assertEquals("default", t.choose("logs", null, Optional.of(repo)));
    }

    @Test
    void theExampleTemplatesWork() {
        Path examples = Path.of("examples/issue-templates");
        IssueTemplates t = new IssueTemplates(engine, Map.of("default", examples.resolve("default.md"),
                "bot-fix", examples.resolve("bot-fix.md")), Map.of("alert:LogCrash", "bot-fix"), List.of());
        var bot = t.render("bot-fix", IssueModel.sample("alert"));
        assertEquals("[shop] LogErrorsSustained in app", bot.title());
        assertEquals(List.of("fix-bot"), bot.assignees());
        assertTrue(bot.body().startsWith("@fix-bot please look into this."), bot.body());
        assertTrue(bot.comment().startsWith("@fix-bot new since the last report:"), bot.comment());
        var builtIn = new IssueTemplates(engine, Map.of(), Map.of(), List.of());
        assertEquals(builtIn.render("default", IssueModel.sample("logs")),
                t.render("default", IssueModel.sample("logs")), "the example is a copy of the built-in template");
    }

    @Test
    void brokenTemplatesStopTheStart() throws Exception {
        String m = problems(() -> templates(Map.of("nobody", "{#fragment id=title}x{/fragment}"), Map.of(),
                List.of()));
        assertTrue(m.contains("issue template nobody has no fragment body"), m);

        m = problems(() -> templates(Map.of("syntax", "{#fragment id=title}{#if}{/fragment}"), Map.of(), List.of()));
        assertTrue(m.contains("dashboard.issues.templates.syntax"), m);

        m = problems(() -> templates(Map.of("typo", "{#fragment id=title}{project.nme}{/fragment}"
                + "{#fragment id=body}x{/fragment}"), Map.of(), List.of()));
        assertTrue(m.contains("issue template typo fails for an issue of type alert"), m);

        // alert is not set for issues about logs
        m = problems(() -> templates(Map.of("bot-fix", BOT), Map.of("logs", "bot-fix"), List.of()));
        assertTrue(m.contains("issue template bot-fix fails for an issue of type logs (alert is not set)"), m);

        m = problems(() -> templates(Map.of(), Map.of("alert", "missing", "metrics", "default"), List.of()));
        assertTrue(m.contains("dashboard.issues.by-type.alert: unknown template 'missing'"), m);
        assertTrue(m.contains("dashboard.issues.by-type: unknown issue type 'metrics'"), m);
    }
}
