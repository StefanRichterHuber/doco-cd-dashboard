package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** GET /v1/api/sync-windows: the configured windows and, for a given target, whether deploying is allowed now. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SyncWindowReport(OffsetDateTime time, List<Window> windows, Decision decision) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Window(String name, String kind, String schedule, String duration, String timezone,
            List<String> repositories, List<String> deployments, List<String> contexts, Boolean manualSync,
            Boolean active, OffsetDateTime activeSince, OffsetDateTime activeUntil, OffsetDateTime nextStart) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Decision(Boolean allowed, Boolean manualOverride, List<String> windows, OffsetDateTime nextOpen) {
    }
}
