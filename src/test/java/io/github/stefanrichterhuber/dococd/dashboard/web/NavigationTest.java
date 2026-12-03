package io.github.stefanrichterhuber.dococd.dashboard.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;

/** The navigation only offers Repositories to tenants that have some. */
@QuarkusTest
@TestProfile(NavigationTest.TenantWithoutRepositories.class)
class NavigationTest {

    /** A tenant "ops" with only instance beta; no repository is deployed there. */
    public static class TenantWithoutRepositories implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("dashboard.tenants.ops.instances", "beta",
                    "dashboard.tenants.ops.roles.viewer", "ops-dev",
                    "dashboard.repositories.public-docs.instances", "alpha",
                    "dashboard.repositories.infra.instances", "alpha");
        }
    }

    @Test
    @TestSecurity(user = "dev", roles = "ops-dev")
    void withoutRepositoriesThereIsNoRepositoriesEntry() {
        given().get("/t/ops").then().statusCode(200)
                .body(containsString("t/ops/runs"))
                .body(not(containsString("t/ops/repos")));
        // the page itself still answers, and says what is missing
        given().get("/t/ops/repos").then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void withRepositoriesTheEntryIsThere() {
        given().get("/t/acme").then().statusCode(200).body(containsString("t/acme/repos"));
    }
}
