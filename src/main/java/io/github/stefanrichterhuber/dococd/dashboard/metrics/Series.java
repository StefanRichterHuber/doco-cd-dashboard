package io.github.stefanrichterhuber.dococd.dashboard.metrics;

import java.util.List;
import java.util.function.Predicate;

import io.github.stefanrichterhuber.dococd.dashboard.metrics.PrometheusTextParser.Sample;

/**
 * The time series the dashboard keeps per instance, each the sum of one doco-cd metric family over all its label
 * values (optionally only the samples a tenant may see). Counters are charted as increase per interval, gauges as
 * their value.
 */
public enum Series {
    DEPLOYMENTS("doco_cd_deployments_total", "Deployments", Kind.COUNTER, ""),
    DEPLOYMENT_ERRORS("doco_cd_deployment_errors_total", "Deployment errors", Kind.COUNTER, ""),
    DEPLOYMENT_SECONDS("doco_cd_deployment_duration_seconds_sum", "Deployment time", Kind.COUNTER, "s"),
    DEPLOYMENT_COUNT("doco_cd_deployment_duration_seconds_count", "Timed deployments", Kind.COUNTER, ""),
    POLLS("doco_cd_polls_total", "Polls", Kind.COUNTER, ""),
    POLL_ERRORS("doco_cd_poll_errors_total", "Poll errors", Kind.COUNTER, ""),
    WEBHOOKS("doco_cd_webhook_requests_total", "Webhooks", Kind.COUNTER, ""),
    WEBHOOK_ERRORS("doco_cd_webhook_errors_total", "Webhook errors", Kind.COUNTER, ""),
    SCHEDULED_RUNS("doco_cd_scheduled_runs_total", "Scheduled job runs", Kind.COUNTER, ""),
    SCHEDULED_RUN_ERRORS("doco_cd_scheduled_run_errors_total", "Scheduled job errors", Kind.COUNTER, ""),
    SYNC_WINDOW_BLOCKED("doco_cd_sync_window_blocked_total", "Blocked by sync windows", Kind.COUNTER, ""),
    DEPLOYMENTS_ACTIVE("doco_cd_deployments_active", "Active deployments", Kind.GAUGE, ""),
    DEPLOYMENTS_QUEUED("doco_cd_deployments_queued", "Queued deployments", Kind.GAUGE, ""),
    MIRROR_BYTES("doco_cd_git_mirror_size_bytes", "Git mirror size", Kind.GAUGE, "B"),
    SERVICE_DESIRED("doco_cd_service_desired_tasks", "Desired Swarm tasks", Kind.GAUGE, ""),
    SERVICE_RUNNING("doco_cd_service_running_tasks", "Running Swarm tasks", Kind.GAUGE, "");

    public enum Kind {
        COUNTER,
        GAUGE
    }

    public final String metric;
    public final String label;
    public final Kind kind;
    public final String unit;

    Series(String metric, String label, Kind kind, String unit) {
        this.metric = metric;
        this.label = label;
        this.kind = kind;
        this.unit = unit;
    }

    /** Sum of the samples of this series that pass the filter; NaN when there is none. */
    public double sum(List<Sample> samples, Predicate<Sample> filter) {
        double sum = 0;
        boolean any = false;
        for (Sample s : samples) {
            if (s.name().equals(metric) && filter.test(s) && Double.isFinite(s.value())) {
                sum += s.value();
                any = true;
            }
        }
        return any ? sum : Double.NaN;
    }
}
