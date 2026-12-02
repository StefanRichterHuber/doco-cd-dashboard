package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One poll configuration for POST /v1/api/poll/run; doco-cd reads the deployments from the repository. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PollRequest(String url, String reference) {
}
