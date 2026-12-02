package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** A deployment run tracked by doco-cd (webhook, poll, scheduled job or mirror compaction). In memory only. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Run(String jobId, String trigger, String status, String repository, String target, String revision,
        List<RunTarget> deployments, String message, OffsetDateTime createdAt, OffsetDateTime startedAt,
        OffsetDateTime finishedAt, OffsetDateTime updatedAt) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RunTarget(String stack, String context) {
    }

    public boolean finished() {
        return "succeeded".equals(status) || "failed".equals(status) || "skipped".equals(status);
    }
}
