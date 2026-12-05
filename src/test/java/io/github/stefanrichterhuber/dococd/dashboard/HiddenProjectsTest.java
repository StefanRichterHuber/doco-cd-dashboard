package io.github.stefanrichterhuber.dococd.dashboard;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;

/** With hide-unmanaged-projects, alpha's manual-tool (not deployed by doco-cd) is gone from every view. */
@QuarkusTest
@TestProfile(HiddenProjectsTest.HideUnmanaged.class)
class HiddenProjectsTest {

    public static class HideUnmanaged implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("dashboard.instances.alpha.hide-unmanaged-projects", "true");
        }
    }

    @Inject
    InstanceMonitor monitor;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void unmanagedProjectsAreLeftOutOfListsAndCounts() {
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("projects.data.name", not(hasItem("manual-tool")))
                .body("projects.data.name", hasItem("shop-web"))
                .body("instance.projects", is(3));
        given().get("/api/t/acme").then().statusCode(200)
                .body("instances.find { it.id == 'alpha' }.projects", is(3))
                // manual-tool was one of the two healthy ones
                .body("instances.find { it.id == 'alpha' }.projectsHealthy", is(1));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theirProjectPageIsNotFound() {
        given().get("/api/t/acme/i/alpha/projects/manual-tool").then().statusCode(404);
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200);
    }
}
