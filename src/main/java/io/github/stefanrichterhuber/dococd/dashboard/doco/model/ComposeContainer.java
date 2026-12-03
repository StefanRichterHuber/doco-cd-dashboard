package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** A container of a Compose project (GET /v1/api/project/{name}). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ComposeContainer(@JsonProperty("ID") String id, @JsonProperty("Name") String name,
        @JsonProperty("Image") String image, @JsonProperty("Project") String project,
        @JsonProperty("Service") String service, @JsonProperty("State") String state,
        @JsonProperty("Status") String status, @JsonProperty("Health") String health,
        @JsonProperty("ExitCode") Integer exitCode, @JsonProperty("Labels") Map<String, String> labels,
        @JsonProperty("Networks") List<String> networks, @JsonProperty("Publishers") List<PortBinding> publishers) {
}
