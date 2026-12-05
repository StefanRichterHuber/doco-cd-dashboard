package io.github.stefanrichterhuber.dococd.dashboard;

import static io.github.stefanrichterhuber.dococd.dashboard.TestSupport.withCsrf;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;

/**
 * Tenants limited to projects by their labels. docs-team: the projects deployed from a docs repository (a wildcard on
 * the doco-cd source label), on alpha: docs-site and nightly-cleanup, not shop-web or manual-tool. shop-watch: the
 * shop repository and a Watchtower label; both must match, which leaves shop-web.
 */
@QuarkusTest
@TestProfile(LabelScopedTenantTest.Tenants.class)
class LabelScopedTenantTest {

    public static class Tenants implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "dashboard.tenants.docs-team.instances", "alpha",
                    "dashboard.tenants.docs-team.projects.labels.\"cd.doco.source.name\"", "*acme/docs",
                    "dashboard.tenants.docs-team.roles.admin", "docs-admins",
                    "dashboard.tenants.shop-watch.instances", "alpha",
                    "dashboard.tenants.shop-watch.repositories", "shop",
                    "dashboard.tenants.shop-watch.projects.labels.\"com.centurylinklabs.watchtower.enable\"",
                    "false,maybe",
                    "dashboard.tenants.shop-watch.roles.operator", "shop-watchers");
        }
    }

    @Inject
    InstanceMonitor monitor;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
    }

    @Test
    @TestSecurity(user = "docs", roles = "docs-admins")
    void onlyTheMatchingProjectsAndWhatBelongsToThem() {
        given().get("/api/t/docs-team/i/alpha").then().statusCode(200)
                .body("projects.data.name", containsInAnyOrder("docs-site", "nightly-cleanup"))
                .body("instance.projects", is(2))
                // runs of the docs repository that deployed one of its projects; not the shop's, not the mirror's
                .body("runs.data.job_id", contains("run-docs-1"))
                .body("jobs.data.name", contains("nightly-cleanup-cleanup-1"))
                // the shop's freeze is not its business; a window for all repositories is
                .body("syncWindows.data.windows.name", contains("night-maintenance"))
                // its project's alert, no host alerts
                .body("alerts.projects.keySet()", contains("docs-site"))
                .body("alerts.host", empty());
    }

    @Test
    @TestSecurity(user = "docs", roles = "docs-admins")
    void otherProjectsAreNotFound() {
        given().get("/api/t/docs-team/i/alpha/projects/docs-site").then().statusCode(200);
        given().get("/api/t/docs-team/i/alpha/projects/shop-web").then().statusCode(404);
        given().get("/api/t/docs-team/i/alpha/projects/manual-tool").then().statusCode(404);
        given().get("/api/t/docs-team/i/alpha/projects/shop-web/logs").then().statusCode(404);
        given().get("/api/t/docs-team/i/alpha/projects/shop-web/metrics").then().statusCode(404);
        withCsrf("/t/docs-team").post("/api/t/docs-team/i/alpha/projects/shop-web/restart").then().statusCode(404);
        withCsrf("/t/docs-team").post("/api/t/docs-team/i/alpha/jobs/shop-web-backup-1/run").then()
                .statusCode(404);
        // host-wide views would show other teams' containers
        given().get("/api/t/docs-team/i/alpha/host-metrics").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "docs", roles = "docs-admins")
    void itsRepositoriesAreReadOnly() {
        // the docs repository of its projects, without Deploy: a poll may deploy projects it does not see
        given().get("/api/t/docs-team/repos").then().statusCode(200)
                .body("repositories.id", contains("public-docs"))
                .body("can.operate", is(false));
        withCsrf("/t/docs-team").post("/api/t/docs-team/repos/public-docs/deploy?instance=alpha").then()
                .statusCode(404);
        withCsrf("/t/docs-team").post("/api/t/docs-team/i/alpha/compact?repository=public-docs").then()
                .statusCode(404);
    }

    @Test
    @TestSecurity(user = "watch", roles = "shop-watchers")
    void repositoriesAndLabelsMustBothMatch() {
        given().get("/api/t/shop-watch/i/alpha").then().statusCode(200)
                .body("projects.data.name", is(List.of("shop-web")));
        given().get("/api/t/shop-watch/i/alpha/projects/docs-site").then().statusCode(404);
        // with its own repositories, it may deploy them
        given().get("/api/t/shop-watch/repos").then().statusCode(200)
                .body("repositories.id", contains("shop"))
                .body("can.operate", is(true));
    }
}
