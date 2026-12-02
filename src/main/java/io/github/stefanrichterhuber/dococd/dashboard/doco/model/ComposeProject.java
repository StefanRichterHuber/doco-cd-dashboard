package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** An item of GET /v1/api/projects, as docker compose ls reports it; Status is e.g. "running(2)". */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ComposeProject(@JsonProperty("ID") String id, @JsonProperty("Name") String name,
        @JsonProperty("Status") String status, @JsonProperty("ConfigFiles") String configFiles,
        @JsonProperty("Reason") String reason) {
}
