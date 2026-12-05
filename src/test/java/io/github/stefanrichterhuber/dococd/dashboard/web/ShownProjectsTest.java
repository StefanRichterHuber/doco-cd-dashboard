package io.github.stefanrichterhuber.dococd.dashboard.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig.SwarmMode;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;

/** Which projects the views show: none hidden by label, and with hide-unmanaged-projects only doco-cd's. */
class ShownProjectsTest {

    static InstanceDef instance(boolean hideUnmanaged) {
        return new InstanceDef("a", "A", URI.create("http://doco-cd"), "k", Optional.empty(), Optional.empty(),
                List.of("default"), SwarmMode.FALSE, Duration.ofSeconds(1), Duration.ofSeconds(1), false,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), hideUnmanaged);
    }

    static ProjectRow project(String repository, Map<String, String> labels) {
        var c = new ContainerRow("1", "p-web-1", "web", "img", "running", "Up", null, null, List.of(), labels, false,
                List.of(), List.of());
        return ProjectRow.of("default", "p", "running", null, null, repository, null, null, null, null, List.of(c));
    }

    @Test
    void unmanagedProjectsShowUnlessTheInstanceHidesThem() {
        var unmanaged = project(null, Map.of());
        assertTrue(TenantViews.shown(instance(false), unmanaged));
        assertFalse(TenantViews.shown(instance(true), unmanaged));
        assertTrue(TenantViews.shown(instance(true), project("acme/shop", Map.of())));
    }

    @Test
    void theLabelHidesManagedAndUnmanagedProjects() {
        var label = Map.of(ProjectRow.LABEL_HIDDEN, "true");
        assertFalse(TenantViews.shown(instance(false), project("acme/shop", label)));
        assertFalse(TenantViews.shown(instance(false), project(null, label)));
    }
}
