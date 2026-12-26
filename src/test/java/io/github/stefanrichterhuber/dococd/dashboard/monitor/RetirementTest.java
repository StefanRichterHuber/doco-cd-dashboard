package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.git.DeployConfigs.Projects;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.State;

class RetirementTest {

    static final String MAIN = "refs/heads/main";

    static ContainerRow container(String service, String state, Integer exitCode, boolean job) {
        return new ContainerRow(service, "p-" + service + "-1", service, "img", state, state, null, exitCode,
                List.of(), Map.of(), job, List.of(), List.of());
    }

    static ContainerRow service(String service, String state) {
        return container(service, state, "exited".equals(state) ? 137 : 0, false);
    }

    /** A project "p" that doco-cd deployed as "p" from main. */
    static ProjectRow managed(ContainerRow... containers) {
        return ProjectRow.of("default", "p", "exited", null, null, "git.example.com/acme/infra", "abc", MAIN, "p",
                null, List.of(containers));
    }

    static ProjectRow unmanaged(ContainerRow... containers) {
        return ProjectRow.of("default", "p", "exited", null, null, null, null, null, null, null, List.of(containers));
    }

    static Projects declared(String... names) {
        return new Projects(".doco-cd.yml", MAIN, Set.of(names));
    }

    @Test
    void aStoppedProjectThatGitNoLongerListsIsRetired() {
        ProjectRow p = Retirement.apply(managed(service("web", "exited"), service("db", "created")), List.of(),
                declared("other"));
        assertEquals(State.RETIRED, p.state());
        assertEquals(2, p.retired());
        assertEquals(0, p.services());
        assertEquals("no longer in .doco-cd.yml", p.containers().getFirst().retired());
        assertTrue(p.healthy());
    }

    @Test
    void aStoppedProjectThatGitListsIsStopped() {
        ProjectRow p = Retirement.apply(managed(service("web", "exited")), List.of(), declared("p", "other"));
        assertEquals(State.STOPPED, p.state());
        assertFalse(p.healthy());
    }

    @Test
    void withoutAKnownDeployConfigNothingChanges() {
        assertEquals(State.STOPPED, Retirement.apply(managed(service("web", "exited")), List.of(), null).state());
        assertEquals(State.STOPPED,
                Retirement.apply(unmanaged(service("web", "exited")), List.of(), declared("other")).state());
    }

    @Test
    void aProjectFromAnotherReferenceIsNotJudged() {
        Projects release = new Projects(".doco-cd.yml", "refs/heads/release", Set.of("other"));
        assertEquals(State.STOPPED, Retirement.apply(managed(service("web", "exited")), List.of(), release).state());
    }

    @Test
    void aProjectThatStillRunsInPartOrRestartsIsNotRetired() {
        assertEquals(State.DEGRADED, Retirement.apply(managed(service("web", "running"), service("db", "exited")),
                List.of(), declared("other")).state());
        assertEquals(State.STOPPED,
                Retirement.apply(managed(service("web", "restarting")), List.of("p"), declared("other")).state());
    }

    @Test
    void listedProjectsAndServicesAreRetiredWhileStopped() {
        assertEquals(State.RETIRED, Retirement.apply(unmanaged(service("web", "exited")), List.of("p"), null).state());
        ProjectRow one = Retirement.apply(unmanaged(service("web", "running"), service("auth", "exited")),
                List.of("p/auth"), null);
        assertEquals(State.RUNNING, one.state());
        assertEquals(1, one.services());
        assertEquals(1, one.retired());
        ProjectRow up = Retirement.apply(unmanaged(service("web", "running")), List.of("p"), null);
        assertEquals(State.RUNNING, up.state());
        assertEquals(0, up.retired());
    }

    @Test
    void jobsAreNeverRetired() {
        ProjectRow ok = Retirement.apply(managed(service("web", "exited"), container("job", "exited", 0, true)),
                List.of("p"), declared("other"));
        assertEquals(State.RETIRED, ok.state());
        assertEquals(1, ok.jobs());
        ProjectRow failed = Retirement.apply(managed(service("web", "exited"), container("job", "exited", 1, true)),
                List.of("p"), declared("other"));
        assertEquals(State.DEGRADED, failed.state());
        assertTrue(failed.allRetired());
    }
}
