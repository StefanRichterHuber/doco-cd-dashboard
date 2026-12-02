package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A Compose project of an instance with its containers. repository, revision, reference and deployment come from the
 * labels doco-cd puts on the containers it deploys (cd.doco.*); they are null for projects doco-cd does not manage.
 * <p>
 * state is worked out from the containers rather than from Compose's status: containers of doco-cd scheduled jobs
 * (label cd.doco.job.enabled=true) are expected to be stopped between runs, so they only count when their last run
 * failed (non-zero exit code).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectRow(String context, String name, String status, String configFiles, String reason,
        String repository, String revision, String reference, String deployment, String deployedAt,
        List<ContainerRow> containers, State state, int services, int servicesRunning, int jobs, int jobsFailed) {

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

    /** job: a doco-cd scheduled job container; it is meant to exit between runs. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContainerRow(String id, String name, String service, String image, String state, String status,
            String health, Integer exitCode, List<String> networks, Map<String, String> labels, boolean job) {

        boolean running() {
            return "running".equals(state);
        }

        /** A job that ran and exited with an error, or a job container that is dead or restarting. */
        boolean jobFailed() {
            return "exited".equals(state) && exitCode != null && exitCode != 0 || "dead".equals(state)
                    || "restarting".equals(state);
        }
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
                deployedAt, containers, state, services.size(), running, jobs.size(), jobsFailed);
    }

    public boolean managed() {
        return repository != null;
    }

    /** Running as intended: all services up, or only jobs that did not fail. */
    public boolean healthy() {
        return state == State.RUNNING || state == State.IDLE;
    }
}
