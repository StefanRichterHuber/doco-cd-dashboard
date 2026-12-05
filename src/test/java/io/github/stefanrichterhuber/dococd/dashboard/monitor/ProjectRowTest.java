package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;

class ProjectRowTest {

    static ContainerRow container(String service, Map<String, String> labels) {
        return new ContainerRow(service, "p-" + service + "-1", service, "img", "running", "Up", null, null,
                List.of(), labels, false, List.of(), List.of());
    }

    static ProjectRow project(String repository, ContainerRow... containers) {
        return ProjectRow.of("default", "p", "running", null, null, repository, null, null, null, null,
                List.of(containers));
    }

    @Test
    void oneContainerWithTheLabelHidesTheProject() {
        assertTrue(project(null, container("a", Map.of()),
                container("b", Map.of(ProjectRow.LABEL_HIDDEN, "True"))).hidden());
        assertTrue(project(null, container("a", Map.of(ProjectRow.LABEL_HIDDEN, " true "))).hidden());
    }

    @Test
    void otherValuesOrNoLabelDoNotHide() {
        assertFalse(project(null, container("a", Map.of(ProjectRow.LABEL_HIDDEN, "false"))).hidden());
        assertFalse(project(null, container("a", Map.of(ProjectRow.LABEL_HIDDEN, "yes"))).hidden());
        assertFalse(project(null, container("a", null)).hidden());
        assertFalse(project(null).hidden());
    }
}
