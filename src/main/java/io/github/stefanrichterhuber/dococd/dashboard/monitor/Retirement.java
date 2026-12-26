package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.util.List;

import io.github.stefanrichterhuber.dococd.dashboard.git.DeployConfigs;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;

/**
 * Tells services that were stopped for good (e.g. moved to another host, the containers kept as a rollback copy) from
 * those that are down. A stopped service container is retired when
 * <ul>
 * <li>the instance's configuration lists its project or service (instances.&lt;id&gt;.retired), or</li>
 * <li>no service of the project runs and the repository's deploy config no longer lists the project.</li>
 * </ul>
 * Containers of scheduled jobs are never retired: doco-cd keeps starting them as long as they exist.
 */
final class Retirement {

    private Retirement() {
    }

    /**
     * The project with its retired containers marked.
     *
     * @param listed   entries "project" or "project/service"
     * @param declared the projects of the repository's deploy config; null when not known
     */
    static ProjectRow apply(ProjectRow p, List<String> listed, DeployConfigs.Projects declared) {
        String undeclared = undeclared(p, declared) ? "no longer in " + declared.file() : null;
        List<ContainerRow> containers = p.containers().stream().map(c -> {
            if (c.job() || !c.stopped()) {
                return c;
            }
            boolean named = listed.contains(p.name()) || listed.contains(p.name() + "/" + c.service());
            return c.withRetired(named ? "listed as retired" : undeclared);
        }).toList();
        return containers.stream().allMatch(c -> c.retired() == null) ? p : p.withContainers(containers);
    }

    private static boolean undeclared(ProjectRow p, DeployConfigs.Projects declared) {
        if (declared == null || !p.managed()) {
            return false;
        }
        if (p.reference() != null && declared.ref() != null && !p.reference().equals(declared.ref())) {
            return false; // deployed from another branch or tag than the one the file was read from
        }
        return p.containers().stream().allMatch(c -> c.job() || c.stopped())
                && !declared.names().contains(p.name())
                && (p.deployment() == null || !declared.names().contains(p.deployment()));
    }
}
