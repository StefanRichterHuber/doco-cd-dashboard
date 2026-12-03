package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Badge;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Schedule;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Text;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;

class ProvidersTest {

    static InstanceDef instance(String publishedHost) {
        return new InstanceDef("pi", "Pi", URI.create("http://doco-cd"), "k", Optional.empty(), Optional.empty(),
                List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1), false,
                Optional.empty(), Optional.empty(), Optional.ofNullable(publishedHost));
    }

    static AnnotationSource source(Map<String, String> labels) {
        return source(labels, List.of(), null, "192.168.137.41");
    }

    static AnnotationSource source(Map<String, String> labels, List<PortBinding> ports, ScheduledJob job,
            String publishedHost) {
        return new AnnotationSource(instance(publishedHost), "default", "app", "app-web-1", "web", labels, ports, job);
    }

    static List<String> urls(List<Annotation> annotations) {
        return annotations.stream().filter(a -> a instanceof Link).map(a -> ((Link) a).url()).toList();
    }

    // ---- published ports ----

    @Test
    void publishedPortsLinkToThePublishedHost() {
        var ports = List.of(new PortBinding("0.0.0.0", 8081, 8080, "tcp"), new PortBinding("::", 8081, 8080, "tcp"),
                new PortBinding("", 0, 9000, "tcp"), new PortBinding("0.0.0.0", 443, 8443, "tcp"),
                new PortBinding("0.0.0.0", 80, 80, "tcp"));
        var result = new PublishedPorts().annotate(source(Map.of(), ports, null, "192.168.137.41"));
        assertEquals(List.of("http://192.168.137.41/", "https://192.168.137.41/", "http://192.168.137.41:8081/"),
                urls(result));
        assertEquals("8081 → 8080/tcp", ((Link) result.get(2)).text());
        assertTrue(result.get(2).summary());
    }

    @Test
    void localhostUdpAndUnknownHostsAreTextOnly() {
        var ports = List.of(new PortBinding("127.0.0.1", 9091, 9090, "tcp"), new PortBinding("0.0.0.0", 1514, 514, "udp"),
                new PortBinding("192.168.1.5", 8082, 80, "tcp"), new PortBinding("fd00::5", 8083, 80, "tcp"));
        var result = new PublishedPorts().annotate(source(Map.of(), ports, null, "nas.local"));
        assertEquals(List.of("http://192.168.1.5:8082/", "http://[fd00::5]:8083/"), urls(result));
        assertEquals(List.of("1514 → 514/udp", "127.0.0.1:9091 → 9090/tcp"),
                result.stream().filter(a -> a instanceof Text).map(a -> ((Text) a).text()).toList());

        var noHost = new PublishedPorts()
                .annotate(source(Map.of(), List.of(new PortBinding("", 8081, 8080, "tcp")), null, null));
        assertTrue(urls(noHost).isEmpty());
        assertTrue(((Text) noHost.getFirst()).title().contains("published-host"));
    }

    // ---- Traefik links ----

    @Test
    void traefikRoutersLinkToTheirHosts() {
        var labels = Map.of(
                "traefik.enable", "true",
                "traefik.http.routers.ntfy.entrypoints", "http",
                "traefik.http.routers.ntfy.rule", "Host(`ntfy.example.com`)",
                "traefik.http.routers.ntfy-secure.rule", "Host(`ntfy.example.com`)",
                "traefik.http.routers.ntfy-secure.tls.certresolver", "netcup",
                "traefik.http.routers.api.rule", "Host(`a.example.com`, `b.example.com`) && PathPrefix(`/api`)",
                "traefik.http.routers.api.entrypoints", "websecure",
                "traefik.http.routers.alt.rule", "Host(`c.example.com`) || Host(`d.example.com`) && Path(`/x`)",
                "traefik.http.routers.regex.rule", "HostRegexp(`{sub:[a-z]+}.example.com`)");
        var result = new TraefikLinks().annotate(source(labels));
        assertEquals(List.of("http://c.example.com/", "http://d.example.com/", "https://a.example.com/api",
                "https://b.example.com/api", "https://ntfy.example.com/"), urls(result).stream().sorted().toList());
        Link ntfy = (Link) result.stream().filter(a -> ((Link) a).url().contains("ntfy")).findFirst().orElseThrow();
        assertEquals(List.of("traefik.http.routers.ntfy-secure.rule"), ntfy.labels());
        assertTrue(ntfy.summary());
    }

    @Test
    void traefikDisabledOrUnsafeRulesGiveNoLinks() {
        assertTrue(new TraefikLinks().annotate(source(Map.of("traefik.enable", "false",
                "traefik.http.routers.x.rule", "Host(`x.example.com`)"))).isEmpty());
        assertTrue(new TraefikLinks().annotate(source(Map.of(
                "traefik.http.routers.x.rule", "Host(`javascript:alert(1)`)"))).isEmpty());
        assertEquals(List.of("http://x.example.com/"), urls(new TraefikLinks().annotate(source(Map.of(
                "traefik.http.routers.x.rule", "Host(`x.example.com`) && PathPrefix(`/a?b=<c>`)")))));
    }

    // ---- Traefik access ----

    @Test
    void middlewaresBecomeBadges() {
        var labels = Map.of(
                "traefik.http.routers.app.rule", "Host(`app.example.com`)",
                "traefik.http.routers.app.middlewares", "allow, login, to-https, sso@file, compress",
                "traefik.http.middlewares.allow.ipallowlist.sourcerange", "10.0.0.0/8,172.16.0.0/12, 192.168.0.0/16",
                "traefik.http.middlewares.login.basicauth.users", "admin:$apr1$x",
                "traefik.http.middlewares.to-https.redirectscheme.scheme", "https",
                "traefik.http.middlewares.compress.compress", "true");
        var badges = new TraefikAccess().annotate(source(labels)).stream().map(a -> ((Badge) a).text()).toList();
        assertEquals(List.of("private IPs only", "auth", "redirect to https", "middleware sso@file"), badges);
    }

    @Test
    void anAllowlistWithPublicRangesIsNotPrivate() {
        var labels = Map.of("traefik.http.routers.app.middlewares", "allow",
                "traefik.http.middlewares.allow.ipwhitelist.sourcerange", "192.168.0.0/16, 0.0.0.0/0");
        Badge b = (Badge) new TraefikAccess().annotate(source(labels)).getFirst();
        assertEquals("IP allowlist", b.text());
        assertTrue(b.title().contains("0.0.0.0/0"));
        assertTrue(TraefikAccess.privateRange("172.20.0.0/16"));
        assertTrue(TraefikAccess.privateRange("fd00::/8"));
        assertTrue(TraefikAccess.privateRange("127.0.0.1"));
        assertFalse(TraefikAccess.privateRange("172.32.0.0/16"));
        assertFalse(TraefikAccess.privateRange("10.0.0.0/7"));
        assertFalse(TraefikAccess.privateRange("example.com"));
    }

    // ---- doco-cd source ----

    @Test
    void theSourceBecomesRepositoryAndCommitLinks() {
        var result = new DocoSource().annotate(source(Map.of(
                "cd.doco.source.url", "https://gitea.example.com/stefan/stack.git",
                "cd.doco.source.name", "stefan/stack",
                "cd.doco.deployment.target.sha", "984C7CB70CA0987123A930401E634138A57794E7")));
        assertEquals(List.of("https://gitea.example.com/stefan/stack",
                "https://gitea.example.com/stefan/stack/commit/984c7cb70ca0987123a930401e634138a57794e7"), urls(result));
        assertEquals("stefan/stack", ((Link) result.get(0)).text());
        assertEquals("984c7cb7", ((Link) result.get(1)).text());
        assertTrue(result.stream().allMatch(a -> a.scope() == Scope.PROJECT));
    }

    @Test
    void cloneUrlsBecomeWebPages() {
        assertEquals("https://github.com/acme/app", DocoSource.webUrl("git@github.com:acme/app.git"));
        assertEquals("https://github.com/acme/app", DocoSource.webUrl("ssh://git@github.com:22/acme/app.git"));
        assertEquals("http://gitea:3000/acme/app", DocoSource.webUrl("http://user:secret@gitea:3000/acme/app.git/"));
        assertNull(DocoSource.webUrl("file:///srv/repo.git"));
        assertNull(DocoSource.webUrl("https://github.com"));
        assertNull(DocoSource.webUrl(null));
        // a revision that is not a commit hash gets no commit link
        assertEquals(1, new DocoSource().annotate(source(Map.of("cd.doco.source.url", "https://github.com/a/b.git",
                "cd.doco.deployment.target.sha", "main"))).size());
    }

    // ---- Watchtower ----

    @Test
    void watchtowerLabelBecomesABadge() {
        assertEquals("auto-update off", ((Badge) new Watchtower()
                .annotate(source(Map.of("com.centurylinklabs.watchtower.enable", "false"))).getFirst()).text());
        assertEquals("Watchtower updates", ((Badge) new Watchtower()
                .annotate(source(Map.of("com.centurylinklabs.watchtower.enable", "True"))).getFirst()).text());
        assertTrue(new Watchtower().annotate(source(Map.of())).isEmpty());
    }

    // ---- job schedule ----

    @Test
    void jobContainersShowTheirSchedule() {
        OffsetDateTime next = OffsetDateTime.parse("2026-12-04T03:00:00+01:00");
        ScheduledJob job = new ScheduledJob("app-web-1", "default", "app", "run", "0 3 * * *", "1h0m0s", "restart",
                "failure", "idle", null, null, null, null, true, true, true, null, next, null, null);
        Schedule s = (Schedule) new JobSchedule().annotate(source(Map.of("cd.doco.job.enabled", "true",
                "cd.doco.job.schedule", "0 3 * * *"), List.of(), job, null)).getFirst();
        assertEquals("daily at 03:00", s.description());
        assertEquals(next, s.nextRunAt());
        assertEquals("1h0m0s", s.timeout());
        assertEquals("failure", s.notifyOn());
        assertEquals(List.of("cd.doco.job.enabled", "cd.doco.job.schedule"), s.labels());

        // without jobs:read: from the labels only
        Schedule fromLabels = (Schedule) new JobSchedule().annotate(source(Map.of("cd.doco.job.enabled", "true",
                "cd.doco.job.schedule", "*/15 * * * *", "cd.doco.job.timeout", "5m"))).getFirst();
        assertNull(fromLabels.nextRunAt());
        assertEquals("5m", fromLabels.timeout());
        assertEquals("every 15 minutes", fromLabels.description());

        assertTrue(new JobSchedule().annotate(source(Map.of("cd.doco.job.schedule", "0 3 * * *"))).isEmpty());
    }

    @Test
    void cronExpressionsInWords() {
        assertEquals("daily at 06:25", CronText.describe("25 6 * * *"));
        assertEquals("Fridays at 18:00", CronText.describe("0 18 * * 5"));
        assertEquals("Mondays at 07:30", CronText.describe("30 7 * * mon"));
        assertEquals("monthly on day 1 at 01:00", CronText.describe("0 1 1 * *"));
        assertEquals("daily at 00:00", CronText.describe("@daily"));
        assertEquals("every 5m", CronText.describe("@every 5m"));
        assertEquals("every 6 hours at minute 0", CronText.describe("0 */6 * * *"));
        assertNull(CronText.describe("not a cron"));
    }
}
