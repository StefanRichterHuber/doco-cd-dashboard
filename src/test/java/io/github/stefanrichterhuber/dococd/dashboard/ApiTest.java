package io.github.stefanrichterhuber.dococd.dashboard;

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static io.github.stefanrichterhuber.dococd.dashboard.TestSupport.withCsrf;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import jakarta.inject.Inject;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient;
import io.github.stefanrichterhuber.dococd.dashboard.logs.LogsClient.LogFilter;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

/** The JSON API against two fake doco-cd instances (src/test/resources/wiremock). */
@QuarkusTest
@ConnectWireMock
class ApiTest {

    static final String SHOP_SHA = "3f1c2a9b8e7d6c5b4a3928170615f4e3d2c1b0a9";

    WireMock wiremock;

    @Inject
    InstanceMonitor monitor;

    @Inject
    GitRepoProbe git;

    @Inject
    LogsClient logs;

    @Inject
    Registry registry;

    @BeforeEach
    void refresh() {
        monitor.refreshAll();
        git.probeAll();
        wiremock.resetRequests();
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void anInstanceThatIsNoSwarmManagerIsNotAskedForStacksOnEveryRefresh() {
        // alpha (swarm: auto) answered "not a swarm manager" in the refresh before each test
        monitor.refreshAll();
        wiremock.verifyThat(0, getRequestedFor(urlPathEqualTo("/alpha/v1/api/stacks")));
        wiremock.verifyThat(getRequestedFor(urlPathEqualTo("/beta/v1/api/stacks")));
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("stacks.error", is("not a Swarm instance"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void viewerSeesTheTenantOverview() {
        given().get("/api/t/acme").then().statusCode(200)
                .body("tenant.role", is("viewer"))
                .body("can.operate", is(false))
                .body("instances", hasSize(2))
                .body("instances.find { it.id == 'alpha' }.connection.state", is("UP"))
                .body("instances.find { it.id == 'alpha' }.connection.version", is("v0.139.0"))
                .body("instances.find { it.id == 'alpha' }.projects", is(4))
                // manual-tool runs, nightly-cleanup only has a job that exited 0; shop-web's job failed, docs-site is down
                .body("instances.find { it.id == 'alpha' }.projectsHealthy", is(2))
                // beta's key lacks projects:inspect: reachable, but degraded
                .body("instances.find { it.id == 'beta' }.connection.state", is("DEGRADED"))
                .body("instances.find { it.id == 'beta' }.swarm", is(true))
                // unknown, not zero
                .body("instances.find { it.id == 'beta' }.containsKey('projects')", is(false))
                .body("containsKey('failingJobs')", is(false))
                .body("containsKey('runs')", is(false))
                .body("runTimes", hasSize(6))
                .body("activeWindows.window.name", hasItem("night-maintenance"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theOverviewListsWhatNeedsAttentionWorstFirst() {
        given().get("/api/t/acme").then().statusCode(200)
                // shop-web's db fails its health check, docs-site is stopped
                .body("signals.find { it.provider == 'container' && it.project == 'shop-web' }.title",
                        is("Health check failing"))
                .body("signals.find { it.provider == 'container' && it.project == 'shop-web' }.service", is("db"))
                .body("signals.find { it.provider == 'container' && it.project == 'shop-web' }.severity",
                        is("critical"))
                .body("signals.find { it.provider == 'container' && it.project == 'docs-site' }.title", is("Stopped"))
                // the backup job's last run failed: from doco-cd's job list, not the container
                .body("signals.findAll { it.provider == 'jobs' }.service", is(List.of("backup")))
                .body("signals.findAll { it.provider == 'container' && it.service == 'backup' }", empty())
                // 12 error lines of shop-web's app; old-thing is no project doco-cd runs
                .body("signals.find { it.provider == 'logs' }.service", is("app"))
                .body("signals.find { it.provider == 'logs' }.detail",
                        is("12 errors, 60 warnings in the last 15 minutes"))
                .body("signals.findAll { it.provider == 'logs' }", hasSize(1))
                // the check shop-web's db declares, and the one it declares wrong
                .body("signals.find { it.title == 'Too many connections' }.detail", is("shop: 93 connections"))
                .body("signals.find { it.title == 'Too many connections' }.severity", is("warning"))
                .body("signals.find { it.title == 'Check misdeclared: Bad_Check' }.severity", is("info"))
                // alerts: the firing host alert is critical and about no project
                .body("signals.find { it.title == 'DiskAlmostFull' }.severity", is("critical"))
                .body("signals.find { it.title == 'DiskAlmostFull' }.containsKey('project')", is(false))
                .body("signals.find { it.title == 'LogCrash (pending)' }.severity", is("info"))
                // beta's key lacks permissions
                .body("signals.find { it.instance == 'beta' && it.provider == 'connection' }.severity", is("warning"))
                .body("signals[0].severity", is("critical"))
                .body("signals[-1].severity", is("info"))
                .body("providers.findAll { it.instance == 'alpha' }.provider",
                        is(List.of("connection", "container", "jobs", "alerts", "deploy", "logs", "checks")))
                .body("providers.findAll { !it.ok }", empty())
                .body("kpis.signalsCritical", is(2))
                .body("kpis.jobsFailing", is(1));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void projectsAndInstancesCarryTheirSignals() {
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                .body("signals.project", everyItem(is("shop-web")))
                .body("signals.title", hasItem("Health check failing"));
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("signals.title", hasItem("Stopped"))
                .body("signals.instance", everyItem(is("alpha")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void sectionsShowAMissingKeyPermission() {
        given().get("/api/t/acme/i/beta").then().statusCode(200)
                .body("projects.status", is(403))
                .body("projects.permission", is("projects:inspect"))
                .body("projects.containsKey('data')", is(false))
                .body("stacks.data.name", hasItem("monitoring_grafana"))
                .body("stacks.data.find { it.name == 'monitoring_grafana' }.runningTasks", is(1))
                .body("stacks.data.find { it.name == 'monitoring_grafana' }.image", is("grafana/grafana:12.2.0"));
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("stacks.error", is("not a Swarm instance"))
                .body("projects.data.name", hasItem("manual-tool"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void scheduledJobContainersDoNotCountAsStopped() {
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("projects.data.find { it.name == 'nightly-cleanup' }.state", is("IDLE"))
                .body("projects.data.find { it.name == 'nightly-cleanup' }.jobs", is(1))
                .body("projects.data.find { it.name == 'nightly-cleanup' }.services", is(0))
                .body("projects.data.find { it.name == 'manual-tool' }.state", is("RUNNING"))
                .body("projects.data.find { it.name == 'docs-site' }.state", is("STOPPED"))
                // all services run, but the backup job's last run exited with 1
                .body("projects.data.find { it.name == 'shop-web' }.state", is("DEGRADED"))
                .body("projects.data.find { it.name == 'shop-web' }.services", is(2))
                .body("projects.data.find { it.name == 'shop-web' }.servicesRunning", is(2))
                .body("projects.data.find { it.name == 'shop-web' }.jobsFailed", is(1));
        given().get("/api/t/acme/i/alpha/projects/nightly-cleanup").then().statusCode(200)
                .body("project.state", is("IDLE"))
                .body("project.containers[0].job", is(true));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void secretLabelsAreMasked() {
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                .body("live", is(true))
                .body("project.revision", is(SHOP_SHA))
                .body("project.containers.find { it.service == 'app' }.labels.'shop.db_password'", is("••••••"))
                .body("project.containers.find { it.service == 'app' }.labels.'com.docker.compose.service'", is("app"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void containersCarryAnnotationsFromLabelsAndPorts() {
        String app = "project.containers.find { it.service == 'app' }";
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                // Traefik: the https router wins over the http one of the same host and path
                .body(app + ".annotations.findAll { it.kind == 'link' }.url",
                        hasItem("https://shop.example.com/store"))
                .body(app + ".annotations.findAll { it.kind == 'link' }.url",
                        not(hasItem("http://shop.example.com/store")))
                // published ports: the IPv4 and IPv6 binding are one link; exposed-only ports are not shown
                .body(app + ".annotations.findAll { it.kind == 'link' && it.icon == 'plug' }.url",
                        is(List.of("http://alpha.example.com:8081/")))
                .body(app + ".annotations.findAll { it.kind == 'text' }.text",
                        hasItem("127.0.0.1:9091 → 9090/tcp"))
                .body(app + ".ports.published", is(List.of(1514, 8081, 9091)))
                .body(app + ".annotations.findAll { it.kind == 'badge' }.text",
                        hasItem("private IPs only"))
                .body(app + ".annotations.findAll { it.kind == 'badge' }.text", hasItem("redirect to https"))
                .body(app + ".annotations.findAll { it.kind == 'badge' }.text", hasItem("middleware sso@file"))
                .body(app + ".annotations.findAll { it.kind == 'badge' }.text", hasItem("auto-update off"))
                // a masked label is neither shown nor used
                .body(not(containsString("hidden.example.com")))
                // the source is the project's, not each container's
                .body("project.annotations.url", is(List.of("https://git.example.com/acme/shop",
                        "https://git.example.com/acme/shop/commit/" + SHOP_SHA)))
                .body(app + ".annotations.findAll { it.scope == 'PROJECT' }", empty())
                // the backup job's schedule, with the next run from doco-cd's jobs list
                .body("project.containers.find { it.name == 'shop-web-backup-1' }.annotations.find { it.kind == 'schedule' }.description",
                        is("daily at 03:00"))
                .body("project.containers.find { it.name == 'shop-web-backup-1' }.annotations.find { it.kind == 'schedule' }.nextRunAt",
                        not(nullValue()));
        // the projects list carries the same annotations
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("projects.data.find { it.name == 'shop-web' }.annotations.url",
                        hasItem("https://git.example.com/acme/shop"))
                .body("projects.data.find { it.name == 'docs-site' }.annotations.url",
                        hasItem("https://git.example.com/acme/docs"));
        // Swarm services: Traefik link; the port has no link because beta's URL has no published host
        given().get("/api/t/acme/i/beta/stacks/monitoring").then().statusCode(200)
                .body("services.find { it.name == 'monitoring_grafana' }.annotations.findAll { it.kind == 'link' }.url",
                        hasItem("https://grafana.example.com/"))
                .body("services.find { it.name == 'monitoring_grafana' }.annotations.findAll { it.kind == 'text' }.text",
                        hasItem("3000 → 3000/tcp"));
    }

    @Test
    void withoutLoginNothingIsVisible() {
        // dashboard.auth.mode is oidc by default: the login-free mechanism must not let anonymous requests in
        given().get("/api/me").then().statusCode(401);
        given().get("/api/t/acme").then().statusCode(401);
        given().get("/t/acme").then().statusCode(401);
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void viewersCannotAct() {
        withCsrf("/t/acme").post("/api/t/acme/i/alpha/projects/shop-web/restart").then().statusCode(403);
        wiremock.verifyThat(0, postRequestedFor(urlPathMatching("/alpha/.*")));
    }

    @Test
    @TestSecurity(user = "stranger", roles = "someone-else")
    void otherTenantsDoNotExist() {
        given().get("/api/me").then().statusCode(200).body("tenants", empty());
        given().get("/api/t/acme").then().statusCode(404);
        given().get("/api/t/nope").then().statusCode(404);
        given().get("/api/t/acme/i/alpha").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "shop", roles = "shop-ops")
    void restrictedTenantsOnlySeeTheirRepositories() {
        given().get("/api/t/shop-team/i/alpha").then().statusCode(200)
                .body("projects.data.name", is(java.util.List.of("shop-web")))
                .body("jobs.data.name", is(java.util.List.of("shop-web-backup-1")))
                .body("runs.data.repository", everyItem(is("localhost/git/acme/shop")))
                .body("syncWindows.data.windows.name", hasItem("shop-freeze"))
                // only shop-web's signals: no host alerts, no other projects, no declared checks
                .body("signals.project", everyItem(is("shop-web")))
                .body("signals.provider", not(hasItem("checks")))
                .body("signals.title", hasItem("Health check failing"));
        given().get("/api/t/shop-team").then().statusCode(200)
                .body("signals.project", everyItem(is("shop-web")))
                .body("signals.instance", everyItem(is("alpha")))
                .body("providers.provider", not(hasItem("checks")));
        given().get("/api/t/shop-team/i/beta").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/projects/docs-site").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/projects/manual-tool").then().statusCode(404);
        given().get("/api/t/acme").then().statusCode(404);
        withCsrf("/t/shop-team").post("/api/t/shop-team/i/alpha/projects/docs-site/restart").then().statusCode(404);
        wiremock.verifyThat(0, postRequestedFor(urlPathMatching("/alpha/.*")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void operatorsRestartProjectsWithTheInstanceKey() {
        withCsrf("/t/acme").post("/api/t/acme/i/alpha/projects/shop-web/restart").then().statusCode(200)
                .body("ok", is(true)).body("message", is("project action done"));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/alpha/v1/api/project/shop-web/restart"))
                .withHeader("x-api-key", equalTo("alpha-key"))
                .withQueryParam("context", equalTo("default")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void operatorsCannotDelete() {
        withCsrf("/t/acme").delete("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(403);
        wiremock.verifyThat(0, deleteRequestedFor(urlPathMatching("/alpha/.*")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void aMissingKeyPermissionIsReportedAsSuch() {
        withCsrf("/t/acme").post("/api/t/acme/i/beta/stacks/monitoring/restart").then().statusCode(502)
                .body("permission", is("stacks:control"))
                .body("error", containsString("lacks the permission stacks:control"));
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void scalingNeedsReplicas() {
        withCsrf("/t/acme").post("/api/t/acme/i/beta/stacks/monitoring/scale?service=monitoring_grafana")
                .then().statusCode(400);
        withCsrf("/t/acme").post("/api/t/acme/i/beta/stacks/monitoring/scale?service=monitoring_grafana&replicas=3")
                .then().statusCode(200).body("message", is("service scaled"));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/beta/v1/api/stack/monitoring/scale"))
                .withQueryParam("replicas", equalTo("3")).withQueryParam("service", equalTo("monitoring_grafana")));
    }

    @Test
    @TestSecurity(user = "root", roles = "platform-admins")
    void globalAdminsDeleteProjects() {
        given().get("/api/me").then().body("globalAdmin", is(true)).body("tenants", hasSize(2));
        withCsrf("/t/acme").delete("/api/t/acme/i/alpha/projects/docs-site?volumes=true").then().statusCode(200);
        wiremock.verifyThat(deleteRequestedFor(urlPathEqualTo("/alpha/v1/api/project/docs-site"))
                .withQueryParam("volumes", equalTo("true")).withQueryParam("images", equalTo("false")));
    }

    @Test
    @TestSecurity(user = "shop", roles = "shop-ops")
    void deployPollsTheRepositoryOnce() {
        withCsrf("/t/shop-team").post("/api/t/shop-team/repos/shop/deploy?instance=alpha").then().statusCode(200)
                .body("jobId", is("poll-0001"));
        wiremock.verifyThat(postRequestedFor(urlPathEqualTo("/alpha/v1/api/poll/run"))
                .withQueryParam("wait", equalTo("false"))
                .withRequestBody(equalToJson("[{\"url\": \"${json-unit.any-string}\", \"reference\": \"main\"}]")));
        // the repository is not deployed by beta, and docs does not belong to the tenant
        withCsrf("/t/shop-team").post("/api/t/shop-team/repos/shop/deploy?instance=beta").then().statusCode(404);
        withCsrf("/t/shop-team").post("/api/t/shop-team/repos/public-docs/deploy?instance=alpha").then()
                .statusCode(404);
    }

    @Test
    @TestSecurity(user = "ops", roles = "acme-ops")
    void postsWithoutCsrfTokenAreRejected() {
        given().post("/api/t/acme/i/alpha/projects/shop-web/restart").then().statusCode(not(200));
        wiremock.verifyThat(0, anyRequestedFor(urlPathMatching("/alpha/v1/api/project/.*")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void repositoriesShowRevisionAndDrift() {
        given().get("/api/t/acme/repos").then().statusCode(200)
                .body("repositories.find { it.id == 'shop' }.status.state", is("UP"))
                .body("repositories.find { it.id == 'shop' }.status.sha", is(SHOP_SHA))
                .body("repositories.find { it.id == 'shop' }.url", not(containsString("git-token")))
                .body("repositories.find { it.id == 'shop' }.targets[0].drift", is(false))
                .body("repositories.find { it.id == 'public-docs' }.status.ref", is("refs/tags/v1.0"))
                .body("repositories.find { it.id == 'infra' }.status.checked", is(false));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void metricsAreScraped() {
        given().get("/api/t/acme/i/alpha/metrics?range=1h").then().statusCode(200)
                .body("metrics.version", is("v0.139.0"))
                .body("metrics.repositories.repository", hasItem("localhost/git/acme/shop"))
                .body("metrics.series", hasSize(16));
    }

    @Test
    void theAlertmanagerHookIsOffByDefault() {
        given().header("Authorization", "Bearer x").contentType("application/json").body("{}")
                .post("/hooks/alertmanager").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void connectionsAreForAdmins() {
        given().get("/api/t/acme/connections").then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "admin", roles = "acme-admin")
    void connectionsShowThePrometheusConnection() {
        given().get("/api/t/acme/connections").then().statusCode(200)
                .body("instances.find { it.id == 'alpha' }.prometheus.up", is(true))
                .body("instances.find { it.id == 'alpha' }.prometheus.url", org.hamcrest.Matchers.endsWith("/alpha-prometheus"))
                .body("instances.find { it.id == 'beta' }.prometheus", org.hamcrest.Matchers.nullValue());
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void pagesCarryTheirFirstData() {
        given().accept("text/html").get("/t/acme").then().statusCode(200)
                .body(containsString("<dcd-overview tenant=\"acme\">"))
                .body(containsString("id=\"dcd-initial\""))
                .body(containsString("name=\"csrf-token\""))
                .body(not(containsString("alpha-key")));
        given().accept("text/html").get("/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                .body(containsString("dcd-project-page"));
        given().accept("text/html").redirects().follow(false).get("/").then().statusCode(303);
    }

    @Test
    @TestSecurity(user = "nobody", roles = "unmapped")
    void usersWithoutTenantSeeAnExplanation() {
        given().accept("text/html").get("/").then().statusCode(200).body(containsString("No tenant for nobody"));
        given().get("/api/t/acme/i/alpha/metrics").then().statusCode(404).body("error", is("Not found"))
                .body("permission", nullValue());
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void projectsShowTheirLogsOldestFirst() {
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200).body("logs", is(true));
        given().queryParam("service", "app").queryParam("level", "error", "info").queryParam("q", "say \"hi\"")
                .queryParam("range", "6h")
                .get("/api/t/acme/i/alpha/projects/shop-web/logs").then().statusCode(200)
                .body("error", nullValue())
                .body("truncated", is(false))
                .body("lines", hasSize(3))
                .body("lines[0].message", is("checkpoint complete"))
                .body("lines[2].message", is("ERROR payment provider timed out"))
                .body("lines[2].level", is("error"))
                .body("lines[2].stream", is("stderr"))
                .body("query", containsString(
                        "host:=\"alpha-host\" project:=\"shop-web\" service:=\"app\" level:in(\"error\", \"info\") i(\"say \\\"hi\\\"\")"));
        wiremock.verifyThat(1, getRequestedFor(urlPathEqualTo("/alpha-logs/select/logsql/query"))
                .withQueryParam("query", containing("| sort by (_time desc) | limit 501")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theHistogramCountsLinesPerLevelAndMarksDeploys() {
        given().queryParam("range", "1h").queryParam("service", "app")
                .get("/api/t/acme/i/alpha/projects/shop-web/logs/histogram").then().statusCode(200)
                .body("error", nullValue())
                .body("step", is("PT2M"))
                .body("columns.size()", org.hamcrest.Matchers.greaterThanOrEqualTo(30))
                .body("levels.error.sum()", is(5))
                .body("levels.info.sum()", is(42)) // the bucket of 3 hours ago lies outside the hour
                .body("levels.unknown.sum()", is(2))
                .body("deploys", hasSize(1))
                .body("deploys[0].status", is("succeeded"))
                .body("deploys[0].trigger", is("webhook"))
                .body("deploys[0].revision", is(SHOP_SHA))
                .body("deploys[0].source", is("run"))
                .body("query", is("host:=\"alpha-host\" project:=\"shop-web\" service:=\"app\""));
        wiremock.verifyThat(1, getRequestedFor(urlPathEqualTo("/alpha-logs/select/logsql/hits"))
                .withQueryParam("field", equalTo("level")).withQueryParam("step", equalTo("120s")));
        // six hours: the failed deploy of 5 hours ago as well, oldest first
        given().queryParam("range", "6h").get("/api/t/acme/i/alpha/projects/shop-web/logs/histogram").then()
                .statusCode(200)
                .body("deploys.status", org.hamcrest.Matchers.contains("failed", "succeeded"));
        given().queryParam("range", "2y").get("/api/t/acme/i/alpha/projects/shop-web/logs/histogram").then()
                .statusCode(400);
        given().get("/api/t/acme/i/alpha/projects/nope/logs/histogram").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsGetNoHistogramOfOtherProjects() {
        given().get("/api/t/shop-team/i/alpha/projects/docs-site/logs/histogram").then().statusCode(404);
        wiremock.verifyThat(0, getRequestedFor(urlPathEqualTo("/alpha-logs/select/logsql/hits")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void aProjectShowsItsContainerMetricsAndTheMetricsItDeclares() {
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                .body("metrics.containers", is(true))
                .body("metrics.custom", org.hamcrest.Matchers.contains("Bad_ID", "connections", "requests"));
        given().get("/api/t/acme/i/beta/projects/shop-web").then().statusCode(404);
        given().queryParam("range", "1h").get("/api/t/acme/i/alpha/projects/shop-web/metrics").then().statusCode(200)
                .body("range", is("1h"))
                .body("step", is("PT1M"))
                .body("columns", hasSize(61))
                .body("charts.id", org.hamcrest.Matchers.contains("cpu", "memory", "network", "custom-Bad_ID",
                        "custom-connections", "custom-requests"))
                // per service, the points every 5 minutes fall on columns
                .body("charts[0].series.label", org.hamcrest.Matchers.contains("app", "db"))
                .body("charts[0].unit", is("cores"))
                .body("charts[0].series[1].values.findAll { it != null }.size()", is(11))
                .body("charts[0].series[1].values[60]", is(0.05f))
                .body("charts[0].queries[0]", org.hamcrest.Matchers.containsString(
                        "{host=\"alpha-host\",container_label_com_docker_compose_project=\"shop-web\"}"))
                .body("charts[2].series.label", org.hamcrest.Matchers.contains("received", "sent"))
                // CPU and memory per service and the declared requests by code start stacked; network can be switched to it
                .body("charts.stacked", org.hamcrest.Matchers.contains(true, true, false, false, false, true))
                .body("charts.stackable", org.hamcrest.Matchers.contains(true, true, true, false, false, true))
                .body("charts[3].error", org.hamcrest.Matchers.containsString("not a valid metric id"))
                .body("charts[3].queries", org.hamcrest.Matchers.empty())
                // a query that matches nothing: no series, no error
                .body("charts[4].series", org.hamcrest.Matchers.empty())
                .body("charts[4].error", nullValue())
                .body("charts[4].unit", is("count"))
                .body("charts[5].title", is("Requests"))
                .body("charts[5].series.label", org.hamcrest.Matchers.contains("HTTP 200", "HTTP 500"))
                .body("charts[5].queries[0]", is("sum by (code) (rate(shop_http_requests_total[120s]))"))
                // the gap and the NaN of the second series
                .body("charts[5].series[1].values.findAll { it != null }.size()", is(9));
        given().queryParam("range", "2y").get("/api/t/acme/i/alpha/projects/shop-web/metrics").then()
                .statusCode(400);
        given().get("/api/t/acme/i/alpha/projects/nope/metrics").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsGetContainerMetricsButNoDeclaredOnesAndNoHost() {
        given().get("/api/t/shop-team/i/alpha").then().statusCode(200)
                .body("instance.hostMetrics", is(false));
        given().get("/api/t/shop-team/i/alpha/projects/shop-web").then().statusCode(200)
                .body("metrics.containers", is(true))
                .body("metrics.custom", org.hamcrest.Matchers.empty());
        given().get("/api/t/shop-team/i/alpha/projects/shop-web/metrics").then().statusCode(200)
                .body("range", is("6h"))
                .body("charts.id", org.hamcrest.Matchers.contains("cpu", "memory", "network"));
        given().get("/api/t/shop-team/i/alpha/projects/docs-site/metrics").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/host-metrics").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/resources").then().statusCode(200)
                .body("projects.keySet()", org.hamcrest.Matchers.contains("shop-web"));
        wiremock.verifyThat(0, getRequestedFor(urlPathEqualTo("/alpha-prometheus/api/v1/query_range"))
                .withQueryParam("query", com.github.tomakehurst.wiremock.client.WireMock.containing("shop_http")));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theHostShowsItsChartsUptimeAndFilesystems() {
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("instance.hostMetrics", is(true));
        given().get("/api/t/acme/i/beta").then().statusCode(200)
                .body("instance.hostMetrics", is(false));
        given().get("/api/t/acme/i/alpha/host-metrics").then().statusCode(200)
                .body("metrics.charts.id", org.hamcrest.Matchers.contains("cpu", "memory", "load", "network"))
                .body("metrics.charts.findAll { it.error != null }", org.hamcrest.Matchers.empty())
                .body("metrics.charts[1].series.label", org.hamcrest.Matchers.contains("used", "total"))
                .body("metrics.charts[2].series.label",
                        org.hamcrest.Matchers.contains("1 min", "5 min", "15 min", "cores"))
                .body("now.uptime", is(864000.0f))
                .body("now.filesystems.mountpoint", org.hamcrest.Matchers.contains("/", "/data"))
                .body("now.filesystems[1].avail", is(1.4E11f));
        given().get("/api/t/acme/i/beta/host-metrics").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theProjectsTableGetsTheCurrentUsageOfKnownProjects() {
        given().get("/api/t/acme/i/alpha/resources").then().statusCode(200)
                .body("context", is("default"))
                .body("projects.keySet()", org.hamcrest.Matchers.containsInAnyOrder("docs-site", "shop-web"))
                .body("projects.shop-web.cpu", is(0.31f))
                .body("projects.shop-web.memory", is(2.5E8f))
                // the instance's sum, without old-thing, which doco-cd does not run
                .body("total.cpu", is(0.32f))
                .body("total.memory", is(2.7E8f));
        given().get("/api/t/acme/i/beta/resources").then().statusCode(200)
                .body("projects.size()", is(0))
                .body("total", org.hamcrest.Matchers.nullValue());
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void theInstanceChartsItsContainersByProject() {
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("instance.containerMetrics", is(true));
        given().get("/api/t/acme/i/beta").then().statusCode(200)
                .body("instance.containerMetrics", is(false));
        given().get("/api/t/acme/i/alpha/container-metrics?range=1h").then().statusCode(200)
                .body("range", is("1h"))
                .body("charts.id", org.hamcrest.Matchers.contains("cpu", "memory", "network"))
                .body("charts.findAll { it.error != null }", org.hamcrest.Matchers.empty())
                .body("charts[0].series.label", org.hamcrest.Matchers.containsInAnyOrder("shop-web", "docs-site"))
                .body("charts[1].series.label", org.hamcrest.Matchers.containsInAnyOrder("shop-web", "docs-site"))
                .body("charts[2].series.label", org.hamcrest.Matchers.contains("received", "sent"))
                .body("charts[0].queries[0]", org.hamcrest.Matchers.containsString(
                        "container_label_com_docker_compose_project!=\"\""));
        given().get("/api/t/acme/i/alpha/container-metrics?range=2y").then().statusCode(400);
        given().get("/api/t/acme/i/beta/container-metrics").then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsChartOnlyTheContainersOfTheirProjects() {
        given().get("/api/t/shop-team/i/alpha/container-metrics").then().statusCode(200)
                .body("charts[0].series.label", org.hamcrest.Matchers.contains("shop-web"))
                .body("charts[0].queries[0]", org.hamcrest.Matchers.containsString(
                        "container_label_com_docker_compose_project=~\"shop-web\""));
        given().get("/api/t/shop-team/i/alpha/resources").then().statusCode(200)
                .body("projects.keySet()", org.hamcrest.Matchers.contains("shop-web"))
                .body("total.cpu", is(0.31f));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void alertsShowOnTheirProjectAndHostAlertsOnTheInstance() {
        given().get("/api/t/acme/i/alpha").then().statusCode(200)
                .body("alerts.configured", is(true))
                // no project, or one doco-cd does not run (any more): the host's
                .body("alerts.host.name", org.hamcrest.Matchers.contains("DiskAlmostFull", "LogErrorsSustained"))
                .body("alerts.host[1].project", is("old-thing"))
                .body("alerts.projects.keySet()", org.hamcrest.Matchers.containsInAnyOrder("docs-site", "shop-web"))
                .body("alerts.projects.shop-web.name", org.hamcrest.Matchers.contains("LogErrorsSustained", "LogCrash"))
                .body("alerts.projects.docs-site.name", org.hamcrest.Matchers.contains("DocsDown"));
        given().get("/api/t/acme/i/alpha/projects/shop-web").then().statusCode(200)
                .body("alerts.configured", is(true))
                .body("alerts.alerts.state", org.hamcrest.Matchers.contains("firing", "pending"))
                .body("alerts.alerts[1].service", is("app"))
                .body("alerts.alerts[1].summary", is("app panicked"))
                .body("alerts.alerts[0].labels.host", is("alpha-host"));
        given().get("/api/t/acme/i/beta").then().statusCode(200)
                .body("alerts.configured", is(false));
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsSeeOnlyAlertsOfTheirProjects() {
        given().get("/api/t/shop-team/i/alpha").then().statusCode(200)
                .body("alerts.host", org.hamcrest.Matchers.empty())
                .body("alerts.projects.keySet()", org.hamcrest.Matchers.contains("shop-web"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void aLimitKeepsTheNewestLines() {
        given().get("/api/t/acme/i/alpha/projects/shop-web/logs?limit=2").then().statusCode(200)
                .body("truncated", is(true))
                .body("lines.message", org.hamcrest.Matchers.contains("GET /cart 200 12ms",
                        "ERROR payment provider timed out"));
    }

    @Test
    @TestSecurity(user = "dev", roles = "acme-dev")
    void logFiltersAreValidated() {
        given().get("/api/t/acme/i/alpha/projects/shop-web/logs?level=fatal").then().statusCode(400);
        given().get("/api/t/acme/i/alpha/projects/shop-web/logs?range=2y").then().statusCode(400);
        given().get("/api/t/acme/i/alpha/projects/shop-web/logs?end=yesterday").then().statusCode(400);
        given().queryParam("q", "x".repeat(201)).get("/api/t/acme/i/alpha/projects/shop-web/logs").then()
                .statusCode(400);
        // the log store only holds the host of the default context
        given().get("/api/t/acme/i/alpha/projects/shop-web/logs?context=remote").then().statusCode(404);
        wiremock.verifyThat(0, anyRequestedFor(urlPathMatching("/alpha-logs/.*")));
    }

    @Test
    @TestSecurity(user = "ops", roles = "shop-ops")
    void restrictedTenantsOnlySeeLogsOfTheirProjects() {
        given().get("/api/t/shop-team/i/alpha/projects/shop-web/logs").then().statusCode(200)
                .body("lines", hasSize(3));
        given().get("/api/t/shop-team/i/alpha/projects/docs-site/logs").then().statusCode(404);
        given().get("/api/t/shop-team/i/alpha/projects/docs-site/logs/stream").then().statusCode(404);
        wiremock.verifyThat(0, getRequestedFor(urlPathMatching("/alpha-logs/.*"))
                .withQueryParam("query", containing("docs-site")));
    }

    @Test
    void theLiveTailForwardsNewLines() {
        var alpha = registry.instance("alpha").orElseThrow();
        List<LogsClient.LogLine> lines = logs.tail(alpha, new LogFilter("alpha-host", "shop-web", null, List.of(), null))
                .collect().asList().await().atMost(Duration.ofSeconds(10));
        org.junit.jupiter.api.Assertions.assertEquals(List.of("slow query: 1200ms", "GET / 200"),
                lines.stream().map(LogsClient.LogLine::message).toList());
        org.junit.jupiter.api.Assertions.assertEquals("warn", lines.getFirst().level());
    }
}
