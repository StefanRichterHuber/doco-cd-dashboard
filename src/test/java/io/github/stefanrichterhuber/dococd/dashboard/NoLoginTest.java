package io.github.stefanrichterhuber.dococd.dashboard;

import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static io.github.stefanrichterhuber.dococd.dashboard.TestSupport.withCsrf;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/** dashboard.auth.mode none: no login, everyone is "anonymous" with the configured role in every tenant. */
@QuarkusTest
@ConnectWireMock
@TestProfile(NoLoginTest.NoLogin.class)
class NoLoginTest {

    public static class NoLogin implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("dashboard.auth.mode", "none", "dashboard.auth.anonymous-role", "operator");
        }
    }

    WireMock wiremock;

    @Inject
    InstanceMonitor monitor;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
        wiremock.resetRequests();
    }

    @Test
    void everyoneSeesEveryTenantWithoutLogin() {
        given().get("/api/me").then().statusCode(200)
                .body("user", is("anonymous"))
                .body("noLogin", is(true))
                .body("globalAdmin", is(false))
                .body("tenants", hasSize(2))
                .body("tenants.role", is(List.of("operator", "operator")));
        given().get("/api/t/acme/i/alpha").then().statusCode(200).body("can.operate", is(true));
        given().get("/t/acme").then().statusCode(200)
                .body(containsString("No login<span class=\"long\"> · everyone is operator</span>"))
                .body(not(containsString("href=\"logout\"")));
        // admin only: the Connections page
        given().get("/api/t/acme/connections").then().statusCode(403);
    }

    @Test
    void operatorsActAndAreAuditedWithTheirAddress() {
        List<String> audit = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                audit.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger.getLogger("audit").addHandler(handler);
        try {
            // without login, forwarded headers are not trusted: a client cannot fake its address
            withCsrf("/t/acme").header("X-Forwarded-For", "203.0.113.9")
                    .post("/api/t/acme/i/alpha/projects/shop-web/restart").then().statusCode(200);
            wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/alpha/v1/api/project/shop-web/restart")));
            assertTrue(audit.stream().anyMatch(l -> l.contains("user=anonymous") && l.contains("address=127.0.0.1")),
                    audit.toString());
            assertTrue(audit.stream().noneMatch(l -> l.contains("203.0.113.9")), audit.toString());

            // operator, not admin
            withCsrf("/t/acme").delete("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(403);
            wiremock.verifyThat(0, deleteRequestedFor(urlPathMatching("/alpha/.*")));
            // the CSRF token is still required
            given().post("/api/t/acme/i/alpha/projects/shop-web/restart").then().statusCode(not(200));
        } finally {
            Logger.getLogger("audit").removeHandler(handler);
        }
    }
}
