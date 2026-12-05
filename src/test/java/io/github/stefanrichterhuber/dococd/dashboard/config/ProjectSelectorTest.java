package io.github.stefanrichterhuber.dococd.dashboard.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ProjectSelectorTest {

    private static ProjectSelector selector(Map<String, List<String>> labels) {
        List<String> problems = new ArrayList<>();
        ProjectSelector s = ProjectSelector.of(labels, name -> false, "t", problems);
        assertEquals(List.of(), problems);
        return s;
    }

    @Test
    void globsMatchTheWholeValue() {
        var s = selector(Map.of("team", List.of("shop-*")));
        assertTrue(s.matches(Map.of("team", "shop-web")));
        assertTrue(s.matches(Map.of("team", "shop-")));
        assertFalse(s.matches(Map.of("team", "my-shop-web")), "anchored at the start");
        assertFalse(s.matches(Map.of("team", "Shop-web")), "case-sensitive");
        var one = selector(Map.of("env", List.of("prod-?")));
        assertTrue(one.matches(Map.of("env", "prod-1")));
        assertFalse(one.matches(Map.of("env", "prod-12")));
    }

    @Test
    void otherCharactersAreLiteral() {
        var s = selector(Map.of("host", List.of("a.b+(c)[d]")));
        assertTrue(s.matches(Map.of("host", "a.b+(c)[d]")));
        assertFalse(s.matches(Map.of("host", "aXb+(c)[d]")), "a dot is not 'any character'");
    }

    @Test
    void everyLabelMustMatchAndAnyOfItsPatterns() {
        Map<String, List<String>> labels = new LinkedHashMap<>();
        labels.put("team", List.of("shop", "docs"));
        labels.put("env", List.of("*"));
        var s = selector(labels);
        assertTrue(s.matches(Map.of("team", "docs", "env", "")), "* also matches an empty value");
        assertFalse(s.matches(Map.of("team", "docs")), "env must be present");
        assertFalse(s.matches(Map.of("team", "infra", "env", "prod")));
        assertFalse(s.matches(null));
    }

    @Test
    void aProjectMatchesWhenOneContainerMatchesEverything() {
        Map<String, List<String>> labels = new LinkedHashMap<>();
        labels.put("team", List.of("shop"));
        labels.put("env", List.of("prod"));
        var s = selector(labels);
        assertTrue(s.matchesAny(List.of(Map.of("team", "shop"), Map.of("team", "shop", "env", "prod"))));
        // the labels split over two containers are not enough
        assertFalse(s.matchesAny(List.of(Map.of("team", "shop"), Map.of("env", "prod"))));
        assertFalse(s.matchesAny(List.of()));
    }

    @Test
    void noSelectorMatchesEverything() {
        assertSame(ProjectSelector.NONE, selector(Map.of()));
        assertTrue(ProjectSelector.NONE.isEmpty());
        assertTrue(ProjectSelector.NONE.matchesAny(List.of()));
        assertTrue(ProjectSelector.NONE.matches(null));
    }

    @Test
    void emptyPatternsAndMaskedLabelsAreProblems() {
        List<String> problems = new ArrayList<>();
        Map<String, List<String>> labels = new LinkedHashMap<>();
        labels.put("team", List.of(" "));
        labels.put("db.password", List.of("x"));
        labels.put("ok", List.of("y"));
        var s = ProjectSelector.of(labels, name -> name.contains("password"), "dashboard.tenants.t.projects.labels",
                problems);
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.get(0).startsWith("dashboard.tenants.t.projects.labels.db.password: the label is masked"),
                problems.get(0));
        assertTrue(problems.get(1).contains(".team: a pattern must not be empty"), problems.get(1));
        assertTrue(s.matches(Map.of("ok", "y")));
    }
}
