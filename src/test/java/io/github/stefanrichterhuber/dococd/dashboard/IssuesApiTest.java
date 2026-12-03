package io.github.stefanrichterhuber.dococd.dashboard;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static io.github.stefanrichterhuber.dococd.dashboard.TestSupport.withCsrf;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Issues in the shop repository, on a fake Gitea (src/test/resources/wiremock, mappings gitea-*). */
@QuarkusTest
@ConnectWireMock
class IssuesApiTest {

    static final String ISSUES = "/api/t/acme/i/alpha/projects/shop-web/issues";
    static final String GITEA = "/gitea/api/v1/repos/acme/shop";

    WireMock wiremock;

    @Inject
    InstanceMonitor monitor;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
        wiremock.resetRequests();
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void viewersSeeTheDashboardsIssuesOfTheProject() {
        // not #8 (broken marker), #5 (written by a person), #3 (another project)
        given().get(ISSUES).then().statusCode(200)
                .body("configured", is(true))
                .body("repository", is("shop"))
                .body("issues.number", contains(12, 9))
                .body("issues.type", contains("logs", "alert:LogErrorsSustained"))
                .body("issues.open", contains(true, false))
                .body("issuesPage", containsString("/acme/shop/issues"));
        // the docs repository has no issues configured
        given().get("/api/t/acme/i/alpha/projects/docs-site/issues").then().statusCode(200)
                .body("configured", is(false)).body("issues", hasSize(0));
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().body("issues", is(true));
        given().get("/api/t/acme/i/alpha/projects/docs-site").then().body("issues", is(false));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void viewersCannotOpenIssues() {
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs"))
                .post(ISSUES + "/preview").then().statusCode(403);
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs"))
                .post(ISSUES).then().statusCode(403);
        wiremock.verifyThat(0, anyRequestedFor(urlPathMatching("/gitea/.*")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void thePreviewShowsTheTextsAndTheExistingIssue() {
        given().contentType(ContentType.JSON).body(Map.of("type", "logs")).post(ISSUES + "/preview").then()
                .statusCode(not(200));
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs", "range", "1h"))
                .post(ISSUES + "/preview").then().statusCode(200)
                .body("key", is("alpha/shop-web/logs"))
                .body("template", is("default"))
                .body("templates", hasItem("default"))
                .body("title", is("[shop-web] 3 error lines on Alpha"))
                // two lines of the same error: one finding
                .body("findings", hasSize(2))
                .body("findings[0].count", is(2))
                .body("findings[0].text", is("ERROR payment provider timed out after <n> ms (order <n>)"))
                .body("findings[1].service", is("db"))
                // #12 already reports the db error
                .body("existing.number", is(12))
                .body("fresh", is(1))
                .body("body", containsString("| Deployed revision | 3f1c2a9b8e7d6c5b4a3928170615f4e3d2c1b0a9"))
                .body("body", containsString(
                        "https://dashboard.example.com/t/acme/i/alpha/projects/shop-web?context=default"))
                .body("body", containsString("```text\n"))
                .body("comment", containsString("payment provider"))
                // only the new finding; the log lines below it are all of the window
                .body("comment", not(containsString("`db`")))
                .body("labels", hasSize(0));
        wiremock.verifyThat(0, postRequestedFor(urlPathMatching("/gitea/.*")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void aNewIssueCarriesTheMarker() {
        List<String> audit = TestSupport.audit(() -> withCsrf("/t/acme").contentType(ContentType.JSON)
                .body(Map.of("type", "logs", "title", "Payments time out", "body", "Please look.",
                        "labels", List.of("incident", "not-in-the-repo")))
                .post(ISSUES).then().statusCode(200)
                .body("number", is(13)).body("action", is("created")));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo(GITEA + "/issues"))
                .withRequestBody(equalToJson("{\"title\":\"Payments time out\",\"labels\":[1]}", true, true))
                .withRequestBody(containing("Please look.\\n\\n<!-- doco-cd-dashboard:state "))
                .withRequestBody(containing("\\\"key\\\":\\\"alpha/shop-web/logs\\\"")));
        assertTrue(audit.stream().anyMatch(l -> l.contains("action=issue.create")
                && l.contains("target=\"localhost/git/acme/shop#13\"") && l.contains("outcome=ok")), audit.toString());
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void addingToAnIssueCommentsAndRemembersTheFindings() {
        withCsrf("/t/acme").contentType(ContentType.JSON)
                .body(Map.of("type", "logs", "appendTo", 12, "comment", "Again."))
                .post(ISSUES).then().statusCode(200)
                .body("number", is(12)).body("action", is("commented"));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo(GITEA + "/issues/12/comments"))
                .withRequestBody(equalToJson("{\"body\":\"Again.\"}")));
        // the marker now holds both findings; the issue stays open
        wiremock.verifyThat(patchRequestedFor(urlPathEqualTo(GITEA + "/issues/12"))
                .withRequestBody(containing("Errors.\\n\\n<!-- doco-cd-dashboard:state "))
                .withRequestBody(notContaining("\"state\"")));

        // #9 is not the issue of the logs key
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs", "appendTo", 9))
                .post(ISSUES).then().statusCode(409);
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void anIssueAboutAnAlertReopensItsClosedIssue() {
        withCsrf("/t/acme").contentType(ContentType.JSON)
                .body(Map.of("type", "alert", "alert", "LogErrorsSustained"))
                .post(ISSUES + "/preview").then().statusCode(200)
                .body("key", is("alpha/shop-web/alert:LogErrorsSustained"))
                .body("title", is("[shop-web] LogErrorsSustained: shop-web logs errors"))
                .body("existing.number", is(9))
                .body("existing.open", is(false))
                .body("findings[0].kind", is("alert"))
                .body("fresh", is(3));
        withCsrf("/t/acme").contentType(ContentType.JSON)
                .body(Map.of("type", "alert", "alert", "LogErrorsSustained", "appendTo", 9))
                .post(ISSUES).then().statusCode(200).body("action", is("reopened"));
        wiremock.verifyThat(patchRequestedFor(urlPathEqualTo(GITEA + "/issues/9"))
                .withRequestBody(containing("\"state\":\"open\"")));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo(GITEA + "/issues/9/comments"))
                .withRequestBody(containing("New since the last report")));

        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "alert", "alert", "Nope"))
                .post(ISSUES + "/preview").then().statusCode(409).body("error", containsString("not active"));
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs", "template", "nope"))
                .post(ISSUES + "/preview").then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsOnlyReachTheirProjects() {
        withCsrf("/t/shop-team").contentType(ContentType.JSON).body(Map.of("type", "logs"))
                .post("/api/t/shop-team/i/alpha/projects/shop-web/issues/preview").then().statusCode(200)
                .body("existing.number", is(12))
                .body("body", not(containsString("dashboard.example.com/t/acme")));
        withCsrf("/t/shop-team").contentType(ContentType.JSON).body(Map.of("type", "logs"))
                .post("/api/t/shop-team/i/alpha/projects/docs-site/issues/preview").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/projects/docs-site/issues").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void projectsWithoutIssuesConfiguredSaySo() {
        withCsrf("/t/acme").contentType(ContentType.JSON).body(Map.of("type", "logs"))
                .post("/api/t/acme/i/alpha/projects/docs-site/issues/preview").then().statusCode(409)
                .body("error", containsString("Issues are not configured"))
                .body("permission", nullValue());
    }
}
