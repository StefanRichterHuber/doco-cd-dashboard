package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.oneOf;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/** dry-run: reactions are decided and answered, nothing is changed. */
@QuarkusTest
@ConnectWireMock
@TestProfile(ReactionsDryRunTest.DryRun.class)
class ReactionsDryRunTest {

    public static class DryRun implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("dashboard.reactions.enabled", "true", "dashboard.reactions.token", "hook-token",
                    "dashboard.reactions.dry-run", "true", "dashboard.tenants.acme.reactions", "true");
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
    void nothingChanges() {
        ReactionsTest.hook().body(ReactionsTest.message(List.of(ReactionsTest.alert("firing", ReactionsTest.ERRORS))))
                .post("/hooks/alertmanager").then().statusCode(200)
                .body("results.outcome", everyItem(is(oneOf("dry-run", "rejected"))))
                .body("results.detail", contains("allowed: issue[:template], restart, recreate, job:<name>",
                        "would reopen #9", "would restart", "would run job shop-web-backup-1",
                        "no job other-job in project shop-web"));
        wiremock.verifyThat(0, WireMock.postRequestedFor(urlPathMatching("/(alpha|gitea)/.*")));
        wiremock.verifyThat(0, WireMock.patchRequestedFor(urlPathMatching("/gitea/.*")));
    }
}
