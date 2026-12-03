package io.github.stefanrichterhuber.dococd.dashboard.annotations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Badge;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.providers.DocoSource;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.providers.TraefikLinks;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.RegistryTest;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.quarkus.runtime.configuration.ConfigurationException;

class AnnotationsTest {

    static final Registry REGISTRY = RegistryTest.registry(RegistryTest.valid());

    /** A provider that returns whatever it is given, to test what Annotations lets through. */
    static AnnotationProvider fixed(String id, Annotation... annotations) {
        return new AnnotationProvider() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public List<Annotation> annotate(AnnotationSource source) {
                return List.of(annotations);
            }
        };
    }

    static AnnotationSource source(Map<String, String> labels) {
        return new AnnotationSource(REGISTRY.instance("a").orElseThrow(), "default", "p", "c", "s", labels, List.of(),
                null);
    }

    @Test
    void onlyAbsoluteHttpLinksGetThrough() {
        Annotations annotations = new Annotations(List.of(fixed("x",
                new Link(Scope.CONTAINER, null, false, "globe", "ok", "https://ok.example.com/a", null),
                new Link(Scope.CONTAINER, null, false, "globe", "js", "javascript:alert(1)", null),
                new Link(Scope.CONTAINER, null, false, "globe", "relative", "/admin", null),
                new Link(Scope.CONTAINER, null, false, "globe", "creds", "https://u:p@example.com/", null),
                new Link(Scope.CONTAINER, null, false, "globe", "ftp", "ftp://example.com/", null),
                new Link(Scope.CONTAINER, null, false, "globe", "", "https://empty.example.com/", null),
                new Badge(Scope.CONTAINER, null, false, null, "badge", null))), List.of(), REGISTRY);
        List<Annotation> result = annotations.annotate(source(Map.of()));
        assertEquals(2, result.size(), result.toString());
        assertEquals("https://ok.example.com/a", ((Link) result.getFirst()).url());
        assertEquals("neutral", ((Badge) result.getLast()).variant());
        assertNull(Annotations.httpUrl("https://ok.example.com/a b")); // not a valid URI
        assertNull(Annotations.httpUrl("HTTPS:/missing-host"));
    }

    @Test
    void duplicatesAreRemovedAndFailingProvidersSkipped() {
        AnnotationProvider failing = new AnnotationProvider() {
            @Override
            public String id() {
                return "boom";
            }

            @Override
            public List<Annotation> annotate(AnnotationSource source) {
                throw new IllegalStateException("bug");
            }
        };
        Link link = new Link(Scope.CONTAINER, List.of(), true, "globe", "a", "https://a.example.com/", null);
        Annotations annotations = new Annotations(List.of(fixed("one", link), failing, fixed("two", link)), List.of(),
                REGISTRY);
        assertEquals(List.of(link), annotations.annotate(source(Map.of())));
        assertEquals(List.of("one", "boom", "two"), annotations.enabled());
    }

    @Test
    void maskedLabelsAreNeverSeenByProviders() {
        Annotations annotations = new Annotations(List.of(new TraefikLinks()), List.of(), REGISTRY);
        Map<String, String> labels = new HashMap<>();
        labels.put("traefik.http.routers.web.rule", "Host(`web.example.com`)");
        labels.put("traefik.http.routers.secret-admin.rule", "Host(`hidden.example.com`)");
        ContainerRow c = new ContainerRow("1", "p-web-1", "web", "nginx", "running", "Up", null, 0, List.of(), labels,
                false, List.of(), List.of());
        ProjectRow row = ProjectRow.of("default", "p", null, null, null, null, null, null, null, null, List.of(c));
        ProjectRow annotated = annotations.annotate(REGISTRY.instance("a").orElseThrow(), row, null);
        assertEquals(List.of("http://web.example.com/"),
                annotated.containers().getFirst().annotations().stream().map(a -> ((Link) a).url()).toList());
    }

    @Test
    void projectWideAnnotationsMoveToTheProject() {
        Annotations annotations = new Annotations(List.of(new DocoSource(), new TraefikLinks()), List.of(), REGISTRY);
        Map<String, String> labels = Map.of("cd.doco.source.url", "https://github.com/acme/app.git",
                "traefik.http.routers.web.rule", "Host(`app.example.com`)");
        List<ContainerRow> containers = List.of(
                new ContainerRow("1", "app-web-1", "web", "x", "running", "Up", null, 0, List.of(), labels, false,
                        List.of(new PortBinding("", 80, 80, "tcp")), List.of()),
                new ContainerRow("2", "app-db-1", "db", "y", "running", "Up", null, 0, List.of(),
                        Map.of("cd.doco.source.url", "https://github.com/acme/app.git"), false, List.of(), List.of()));
        ProjectRow row = ProjectRow.of("default", "app", null, null, null, null, null, null, null, null, containers);
        ProjectRow annotated = annotations.annotate(REGISTRY.instance("a").orElseThrow(), row, List.of());
        assertEquals(1, annotated.annotations().size());
        assertEquals("https://github.com/acme/app", ((Link) annotated.annotations().getFirst()).url());
        assertEquals(1, annotated.containers().get(0).annotations().size());
        assertTrue(annotated.containers().get(1).annotations().isEmpty());
    }

    @Test
    void unknownProvidersInTheConfigurationAreAnError() {
        var e = assertThrows(ConfigurationException.class,
                () -> new Annotations(List.of(new TraefikLinks()), List.of("traefik", "nope"), REGISTRY));
        assertTrue(e.getMessage().contains("unknown provider nope (known: traefik)"), e.getMessage());
        assertEquals(List.of(), new Annotations(List.of(new TraefikLinks()), List.of("traefik"), REGISTRY).enabled());
    }

    @Test
    void theKindIsPartOfTheJson() throws Exception {
        ContainerRow c = new ContainerRow("1", "p-web-1", "web", "nginx", "running", "Up", null, 0, List.of(), Map.of(),
                false, List.of(), List.of(new Badge(Scope.CONTAINER, List.of("l"), false, "neutral", "auto-update off",
                        null)));
        String json = JsonMapper.builder().build().writeValueAsString(c);
        assertTrue(json.contains("\"kind\":\"badge\""), json);
        assertFalse(json.contains("\"title\""), json);
    }
}
