package io.github.stefanrichterhuber.dococd.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.mcp.McpTools;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * The MCP tools on the WireMock fixtures: the same views as the JSON API, with the same tenants and roles. docs-team
 * is limited by a label to the docs projects (as in LabelScopedTenantTest).
 */
@QuarkusTest
@TestProfile(McpToolsTest.Enabled.class)
class McpToolsTest {

    public static class Enabled implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "dashboard.mcp.enabled", "true",
                    "dashboard.tenants.docs-team.instances", "alpha",
                    "dashboard.tenants.docs-team.projects.labels.\"cd.doco.source.name\"", "*acme/docs",
                    "dashboard.tenants.docs-team.roles.viewer", "docs-readers");
        }
    }

    @Inject
    InstanceMonitor monitor;

    McpStreamableTestClient client;

    @BeforeEach
    void connect() {
        monitor.refreshAll();
        client = McpAssured.newConnectedStreamableClient();
    }

    @AfterEach
    void disconnect() {
        client.disconnect();
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theToolsAreListedAsReadOnly() {
        client.when().toolsList(page -> {
            List<String> names = page.tools().stream().map(t -> t.name()).toList();
            assertTrue(names.containsAll(List.of("whoami", "tenant_overview", "instance_overview", "project",
                    "project_logs", "project_metrics", "resources", "project_issues", "runs", "repositories",
                    "stack", "attention")), names.toString());
            page.tools().forEach(t -> assertEquals(Boolean.TRUE, t.annotations().get().readOnlyHint(), t.name()));
        }).thenAssertResults();
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void aViewerSeesWhatThePagesShow() {
        call("whoami", Map.of(), me -> {
            assertEquals("dev", me.getString("user"));
            assertEquals("acme", me.getJsonArray("tenants").getJsonObject(0).getString("id"));
            assertEquals("viewer", me.getJsonArray("tenants").getJsonObject(0).getString("role"));
        });
        // the only tenant of the user need not be named
        call("instance_overview", Map.of("instance", "alpha"), view -> assertTrue(names(
                view.getJsonObject("projects").getJsonArray("data")).containsAll(List.of("shop-web", "docs-site"))));
        call("project", Map.of("tenant", "acme", "instance", "alpha", "project", "shop-web"),
                view -> assertEquals("shop-web", view.getJsonObject("project").getString("name")));
        call("project_logs", Map.of("instance", "alpha", "project", "shop-web", "limit", 2), page -> {
            assertTrue(page.getBoolean("truncated"));
            assertEquals(2, page.getJsonArray("lines").size());
        });
        call("runs", Map.of(), runs -> assertFalse(runs.getJsonArray("runs").isEmpty()));
        call("attention", Map.of(), attention -> {
            JsonObject worst = attention.getJsonArray("signals").getJsonObject(0);
            assertEquals("critical", worst.getString("severity"));
            assertFalse(attention.getJsonArray("providers").isEmpty());
        });
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void metricsAreSummarizedPerSeries() {
        call("project_metrics", Map.of("instance", "alpha", "project", "shop-web"), metrics -> {
            assertEquals("1h", metrics.getString("range"));
            JsonObject cpu = metrics.getJsonArray("charts").getJsonObject(0);
            assertEquals("cpu", cpu.getString("id"));
            JsonObject series = cpu.getJsonArray("series").getJsonObject(0);
            assertTrue(series.getDouble("max") >= series.getDouble("avg"), series.encode());
            assertTrue(series.getDouble("avg") >= series.getDouble("min"), series.encode());
            assertTrue(series.containsKey("last"), series.encode());
        });
    }

    @Test
    @TestSecurity(user = "docs", roles = "docs-readers")
    void aLimitedTenantSeesOnlyItsProjects() {
        call("instance_overview", Map.of("instance", "alpha"), view -> assertEquals(
                List.of("docs-site", "nightly-cleanup"),
                names(view.getJsonObject("projects").getJsonArray("data")).stream().sorted().toList()));
        failure("project", Map.of("instance", "alpha", "project", "shop-web"),
                text -> assertEquals(McpTools.NOT_FOUND, text));
        failure("project_logs", Map.of("instance", "alpha", "project", "shop-web"),
                text -> assertEquals(McpTools.NOT_FOUND, text));
        // a tenant the user does not belong to looks the same as one that does not exist
        failure("tenant_overview", Map.of("tenant", "acme"), text -> assertEquals(McpTools.NOT_FOUND, text));
    }

    @Test
    @TestSecurity(user = "both", roles = { "acme-dev", "shop-ops" })
    void withSeveralTenantsTheTenantMustBeNamed() {
        failure("runs", Map.of(), text -> assertEquals("Give the tenant: one of acme, shop-team.", text));
        call("runs", Map.of("tenant", "shop-team"), runs -> assertEquals("shop-team",
                runs.getJsonObject("tenant").getString("id")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void badArgumentsAreExplained() {
        failure("project_logs", Map.of("instance", "alpha", "project", "shop-web", "range", "2y"),
                text -> assertTrue(text.startsWith("Unknown range 2y"), text));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void browsersOnOtherSitesAreRefused() {
        io.restassured.RestAssured.given().header("Origin", "https://evil.example")
                .contentType(io.restassured.http.ContentType.JSON)
                .body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}")
                .post("/mcp").then().statusCode(403);
    }

    private void call(String tool, Map<String, Object> args, Consumer<JsonObject> check) {
        client.when().toolsCall(tool, args, response -> {
            assertFalse(response.isError(), () -> tool + ": " + text(response));
            check.accept(new JsonObject(text(response)));
        }).thenAssertResults();
    }

    private void failure(String tool, Map<String, Object> args, Consumer<String> check) {
        client.when().toolsCall(tool, args, response -> {
            assertTrue(response.isError(), () -> tool + " should fail: " + text(response));
            check.accept(text(response));
        }).thenAssertResults();
    }

    private static String text(ToolResponse response) {
        return response.firstContent().asText().text();
    }

    private static List<String> names(JsonArray rows) {
        return rows.stream().map(r -> ((JsonObject) r).getString("name")).toList();
    }
}
