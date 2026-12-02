package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * doco-cd's response envelope: the payload in content, the request id in job_id, and on errors a message in error
 * (with details in content).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Envelope<T>(T content, @JsonProperty("job_id") String jobId, String error) {
}
