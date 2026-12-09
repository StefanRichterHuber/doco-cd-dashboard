package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;

/**
 * A Compose project of an instance with its containers. repository, revision, reference and deployment come from the
 * labels doco-cd puts on the containers it deploys (cd.doco.*); they are null for projects doco-cd does not manage.
 * <p>
 * state is worked out from the containers rather than from Compose's status: containers of doco-cd scheduled jobs
 * (label cd.doco.job.enabled=true) are expected to be stopped between runs, so they only count when their last run
 * failed (non-zero exit code).
 * <p>
 * annotations: what the annotation providers found that concerns the whole project (e.g. its repository and commit);
 * those of single containers are on the containers.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectRow(String context, String name, String status, String configFiles, String reason,
        String repository, String revision, String reference, String deployment, String deployedAt,
        List<ContainerRow> containers, State state, int services, int servicesRunning, int jobs, int jobsFailed,
        List<Annotation> annotations) {

    public enum State {
        /** All services run (and are not unhealthy); no job failed. */
        RUNNING,
        /** Only scheduled jobs, none failed: nothing should be running. */
        IDLE,
        /** Some services are down or unhealthy, or a job's last run failed. */
        DEGRADED,
        /** No service runs. */
        STOPPED,
        /** No containers to judge by. */
        UNKNOWN
    }

    /**
     * job: a doco-cd scheduled job container; it is meant to exit between runs. ports: the published ports.
     * annotations: links, badges and the like the annotation providers found on this container.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContainerRow(String id, String name, String service, String image, String state, String status,
            String health, Integer exitCode, List<String> networks, Map<String, String> labels, boolean job,
            List<PortBinding> ports, List<Annotation> annotations) {

        public ContainerRow withAnnotations(List<Annotation> annotations) {
            return new ContainerRow(id, name, service, image, state, status, health, exitCode, networks, labels, job,
                    ports, annotations);
        }

        /** The same container without the age in Docker's status text: "Up 35 minutes (healthy)" is "Up (healthy)". */
        ContainerRow withoutAge() {
            String timeless = status == null ? null : AGE.matcher(status).replaceAll("").replaceAll("\\s+", " ").strip();
            return new ContainerRow(id, name, service, image, state, timeless, health, exitCode, networks, labels, job,
                    ports, annotations);
        }

        public boolean running() {
            return "running".equals(state);
        }

        /** A job that ran and exited with an error, or a job container that is dead or restarting. */
        public boolean jobFailed() {
            return "exited".equals(state) && exitCode != null && exitCode != 0 || "dead".equals(state)
                    || "restarting".equals(state);
        }
    }

    /**
     * The age phrases of Docker's status text ("35 minutes", "About an hour ago", "Less than a second"). They change
     * while nothing else does, so they do not count as a change of the project.
     */
    static final Pattern AGE = Pattern.compile(
            "(?i)\\b(?:less than a second|(?:about )?(?:an?|\\d+) (?:second|minute|hour|day|week|month|year)s?)(?: ago)?\\b");

    /** The same row with containers {@link ContainerRow#withoutAge() without their age}, to compare. */
    ProjectRow withoutAge() {
        return new ProjectRow(context, name, status, configFiles, reason, repository, revision, reference, deployment,
                deployedAt, containers == null ? null : containers.stream().map(ContainerRow::withoutAge).toList(),
                state, services, servicesRunning, jobs, jobsFailed, annotations);
    }

    /** A row whose state and counts are derived from its containers. */
    public static ProjectRow of(String context, String name, String status, String configFiles, String reason,
            String repository, String revision, String reference, String deployment, String deployedAt,
            List<ContainerRow> containers) {
        List<ContainerRow> services = containers.stream().filter(c -> !c.job()).toList();
        List<ContainerRow> jobs = containers.stream().filter(ContainerRow::job).toList();
        int running = (int) services.stream().filter(ContainerRow::running).count();
        boolean unhealthy = services.stream().anyMatch(c -> "unhealthy".equals(c.health()));
        int jobsFailed = (int) jobs.stream().filter(ContainerRow::jobFailed).count();
        State state;
        if (containers.isEmpty()) {
            state = State.UNKNOWN;
        } else if (services.isEmpty()) {
            state = jobsFailed > 0 ? State.DEGRADED : State.IDLE;
        } else if (running == 0) {
            state = State.STOPPED;
        } else if (running < services.size() || unhealthy || jobsFailed > 0) {
            state = State.DEGRADED;
        } else {
            state = State.RUNNING;
        }
        return new ProjectRow(context, name, status, configFiles, reason, repository, revision, reference, deployment,
                deployedAt, containers, state, services.size(), running, jobs.size(), jobsFailed, List.of());
    }

    /** The same project with annotated containers and the project-wide annotations. */
    public ProjectRow withAnnotations(List<ContainerRow> containers, List<Annotation> annotations) {
        return new ProjectRow(context, name, status, configFiles, reason, repository, revision, reference, deployment,
                deployedAt, containers, state, services, servicesRunning, jobs, jobsFailed, annotations);
    }

    public boolean managed() {
        return repository != null;
    }

    /** Compose label that hides a project from the dashboard when one of its containers sets it to true. */
    public static final String LABEL_HIDDEN = "doco-cd-dashboard.hidden";

    /** The labels of the project's containers (masked ones with their masked value), for tenants' label selectors. */
    public List<Map<String, String>> containerLabels() {
        return containers == null ? List.of()
                : containers.stream().map(ContainerRow::labels).filter(l -> l != null).toList();
    }

    /** Whether a container of the project carries {@link #LABEL_HIDDEN}=true (any case). */
    public boolean hidden() {
        return containers != null && containers.stream().map(ContainerRow::labels).filter(l -> l != null)
                .anyMatch(l -> "true".equalsIgnoreCase(l.getOrDefault(LABEL_HIDDEN, "").strip()));
    }

    /** Running as intended: all services up, or only jobs that did not fail. */
    public boolean healthy() {
        return state == State.RUNNING || state == State.IDLE;
    }
}
