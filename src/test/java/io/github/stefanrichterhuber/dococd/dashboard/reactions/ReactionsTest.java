package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.stefanrichterhuber.dococd.dashboard.TestSupport;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

/** Alertmanager's webhook with reactions on for tenant acme (labels on shop-web's containers, see the fixtures). */
@QuarkusTest
@ConnectWireMock
@TestProfile(ReactionsTest.On.class)
class ReactionsTest {

    public static class On implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("dashboard.reactions.enabled", "true", "dashboard.reactions.token", "hook-token",
                    "dashboard.reactions.max-per-hour", "3", "dashboard.tenants.acme.reactions", "true");
        }
    }

    WireMock wiremock;

    @Inject
    InstanceMonitor monitor;

    @Inject
    Reactions reactions;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
        reactions.reset();
        wiremock.resetRequests();
    }

    static Map<String, Object> alert(String status, Map<String, String> labels) {
        return Map.of("status", status, "labels", labels,
                "annotations", Map.of("summary", "shop-web logs errors", "description", "@everyone look"),
                "startsAt", "2026-12-03T09:00:00.123Z", "endsAt", "0001-01-01T00:00:00Z",
                "fingerprint", "abc123");
    }

    static Map<String, Object> message(List<Map<String, Object>> alerts) {
        return Map.of("version", "4", "status", "firing", "receiver", "dashboard", "groupKey", "{}:{}",
                "alerts", alerts);
    }

    static RequestSpecification hook() {
        return given().header("Authorization", "Bearer hook-token").contentType(ContentType.JSON);
    }

    static final Map<String, String> ERRORS = Map.of("alertname", "LogErrorsSustained", "host", "alpha-host",
            "project", "shop-web", "severity", "warning");

    @Test
    void theHookNeedsTheToken() {
        given().contentType(ContentType.JSON).body(message(List.of())).post("/hooks/alertmanager").then()
                .statusCode(401).header("WWW-Authenticate", "Bearer");
        given().header("Authorization", "Bearer wrong").contentType(ContentType.JSON).body(message(List.of()))
                .post("/hooks/alertmanager").then().statusCode(401);
        hook().body("{not json").post("/hooks/alertmanager").then().statusCode(400);
        hook().body(message(List.of())).post("/hooks/alertmanager").then().statusCode(200)
                .body("results", hasSize(0));
    }

    @Test
    void anAlertStartsTheDeclaredReactionsAsAlertmanager() {
        List<String> audit = TestSupport.audit(() -> hook().body(message(List.of(alert("firing", ERRORS))))
                .post("/hooks/alertmanager").then().statusCode(200)
                .body("results.reaction", contains("deploy", "issue", "restart", "job:shop-web-backup-1",
                        "job:other-job"))
                .body("results.outcome", contains("rejected", "done", "done", "done", "rejected"))
                // #9 is the closed issue of this alert: new findings reopen it
                .body("results[1].detail", is("reopen #9")));
        wiremock.verifyThat(patchRequestedFor(urlPathEqualTo("/gitea/api/v1/repos/acme/shop/issues/9"))
                .withRequestBody(containing("\"state\":\"open\"")));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/gitea/api/v1/repos/acme/shop/issues/9/comments"))
                .withRequestBody(containing("LogErrorsSustained: shop-web logs errors")));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/alpha/v1/api/project/shop-web/restart")));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/alpha/v1/api/job/shop-web-backup-1/run")));
        wiremock.verifyThat(0, anyRequestedFor(urlPathMatching("/alpha/v1/api/(poll|project/shop-web/(stop|recreate)).*")));
        assertTrue(audit.stream().anyMatch(l -> l.startsWith("user=alertmanager tenant=acme instance=alpha "
                + "action=project.restart target=shop-web outcome=ok reason=\"alert LogErrorsSustained\"")),
                audit.toString());
        assertTrue(audit.stream().anyMatch(l -> l.contains("action=issue.reopen")), audit.toString());

        // the same alert again: nothing until the cooldown is over
        hook().body(message(List.of(alert("firing", ERRORS)))).post("/hooks/alertmanager").then().statusCode(200)
                .body("results.findAll { it.outcome == 'skipped' }.detail", everyItem(startsWith("cooldown until")))
                .body("results.findAll { it.outcome == 'skipped' }", hasSize(3));
    }

    @Test
    void atMostSoManyReactionsPerHour() {
        hook().body(message(List.of(alert("firing", ERRORS)))).post("/hooks/alertmanager").then().statusCode(200);
        Map<String, String> crash = Map.of("alertname", "LogCrash", "host", "alpha-host", "project", "shop-web",
                "service", "app");
        hook().body(message(List.of(alert("firing", crash)))).post("/hooks/alertmanager").then().statusCode(200)
                .body("results.reaction", contains("recreate", "issue:missing-template"))
                .body("results[0].detail", is("limit of 3 reactions per hour reached"))
                .body("results[1].outcome", is("rejected"));
        wiremock.verifyThat(0, postRequestedFor(urlPathEqualTo("/alpha/v1/api/project/shop-web/recreate")));
    }

    @Test
    void alertsWithoutAProjectOfAnInstanceStartNothing() {
        hook().body(message(List.of(
                alert("resolved", ERRORS),
                alert("firing", Map.of("alertname", "LogErrorsSustained", "host", "other-host", "project", "shop-web")),
                alert("firing", Map.of("alertname", "DiskAlmostFull", "host", "alpha-host")),
                alert("firing", Map.of("alertname", "LogErrorsSustained", "host", "alpha-host", "project", "gone")),
                alert("firing", Map.of("alertname", "Undeclared", "host", "alpha-host", "project", "shop-web")))))
                .post("/hooks/alertmanager").then().statusCode(200)
                .body("results.outcome", everyItem(is("skipped")))
                .body("results.detail", containsInAnyOrder("not firing (resolved)",
                        "no instance whose prometheus.labels match the alert",
                        "no project label: reactions are declared per project", "unknown project",
                        "no label doco-cd-dashboard.on-alert.Undeclared"));
        wiremock.verifyThat(0, postRequestedFor(urlPathMatching("/(alpha|gitea)/.*")));
    }
}
