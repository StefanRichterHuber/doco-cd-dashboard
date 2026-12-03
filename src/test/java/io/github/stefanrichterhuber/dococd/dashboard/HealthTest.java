package io.github.stefanrichterhuber.dococd.dashboard;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkus.test.junit.QuarkusTest;

/** Our own health checks: doco-cd instances and Git repositories, from the last background check. */
@QuarkusTest
class HealthTest {

    @Inject
    InstanceMonitor monitor;

    @Inject
    GitRepoProbe git;

    @Inject
    Registry registry;

    @ConfigProperty(name = "quarkus.management.test-port", defaultValue = "9001")
    int managementPort;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
        git.probeAll();
    }

    private String url(String path) {
        return "http://localhost:" + managementPort + path;
    }

    @Test
    void wellnessReportsInstancesAndRepositories() {
        given().get(url("/q/health/well")).then().statusCode(200)
                .body("status", is("UP"))
                .body("checks.find { it.name == 'doco-cd instances' }.data.alpha", startsWith("UP"))
                .body("checks.find { it.name == 'doco-cd instances' }.data.beta",
                        containsString("lacks the permission projects:inspect"))
                .body("checks.find { it.name == 'doco-cd instances' }.data.'alpha.metrics'", is("UP"))
                .body("checks.find { it.name == 'doco-cd instances' }.data.'alpha.prometheus'", is("UP"))
                .body("checks.find { it.name == 'doco-cd instances' }.data", not(org.hamcrest.Matchers.hasKey("beta.prometheus")))
                .body("checks.find { it.name == 'Git repositories' }.data.shop", containsString("refs/heads/main @ 3f1c2a9b8e7d"))
                .body("checks.find { it.name == 'Git repositories' }.data.infra", is("UP (not checked)"))
                .body(not(containsString("alpha-key")))
                .body(not(containsString("git-token")));
        given().get(url("/q/health/group/dependencies")).then().statusCode(200).body("status", is("UP"));
        given().get(url("/q/health/ready")).then().statusCode(200)
                .body("checks.find { it.name == 'dashboard configuration' }.data.instances", is(2));
    }

    @Test
    void anInstanceIsDownWhenItsKeyIsRejectedOrItIsUnreachable() {
        InstanceDef alpha = registry.instance("alpha").orElseThrow();
        InstanceDef wrongKey = new InstanceDef("alpha-wrong-key", "Alpha", alpha.url(), "wrong", Optional.empty(),
                Optional.empty(), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(2), Duration.ofSeconds(2), false,
                Optional.empty(), Optional.empty(), Optional.empty());
        var c = monitor.refresh(wrongKey).connection();
        org.junit.jupiter.api.Assertions.assertEquals(Connection.State.DOWN, c.state());
        org.junit.jupiter.api.Assertions.assertTrue(c.message().contains("rejected the API key"), c.message());

        InstanceDef unreachable = new InstanceDef("nowhere", "Nowhere", java.net.URI.create("http://127.0.0.1:1"),
                "k", Optional.empty(), Optional.empty(), List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1),
                Duration.ofSeconds(1), false, Optional.empty(), Optional.empty(), Optional.empty());
        var d = monitor.refresh(unreachable).connection();
        org.junit.jupiter.api.Assertions.assertEquals(Connection.State.DOWN, d.state());
        org.junit.jupiter.api.Assertions.assertTrue(d.message().contains("not reachable"), d.message());
    }

    @Test
    void aRepositoryIsDownWithoutTokenOrReference() {
        RepoDef shop = registry.repository("shop").orElseThrow();
        RepoDef noToken = new RepoDef("shop-no-token", "Shop", shop.url(), shop.repoName(), shop.reference(),
                List.of(), "x-access-token", Optional.empty(), true);
        RepoStatus s = git.probeAndStore(noToken);
        org.junit.jupiter.api.Assertions.assertEquals(RepoStatus.State.DOWN, s.state());
        org.junit.jupiter.api.Assertions.assertTrue(s.message().contains("needs a token"), s.message());

        RepoDef wrongRef = new RepoDef("shop-wrong-ref", "Shop", shop.url(), shop.repoName(), Optional.of("release"),
                List.of(), shop.username(), shop.token(), true);
        RepoStatus r = git.probeAndStore(wrongRef);
        org.junit.jupiter.api.Assertions.assertEquals(RepoStatus.State.DOWN, r.state());
        org.junit.jupiter.api.Assertions.assertTrue(r.message().contains("reference 'release' not found"), r.message());
    }
}
