package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** A scheduled job doco-cd found in container or service labels (cd.doco.job.*). */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ScheduledJob(String name, String context, String stack, String mode, String schedule, String timeout,
        String executionMode, String notifyOn, String status, String repository, String scheduleError,
        List<String> stopServices, Long replicas, Boolean enabled, Boolean skipRunning, Boolean valid,
        OffsetDateTime lastRunAt, OffsetDateTime nextRunAt, OffsetDateTime labelNextRunAt, Run lastRun) {
}
