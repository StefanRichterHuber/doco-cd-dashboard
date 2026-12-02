package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A Compose project of an instance with its containers. repository, revision, reference and deployment come from the
 * labels doco-cd puts on the containers it deploys (cd.doco.*); they are null for projects doco-cd does not manage.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectRow(String context, String name, String status, String configFiles, String reason,
        String repository, String revision, String reference, String deployment, String deployedAt,
        List<ContainerRow> containers) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContainerRow(String id, String name, String service, String image, String state, String status,
            String health, Integer exitCode, List<String> networks, Map<String, String> labels) {
    }

    public boolean managed() {
        return repository != null;
    }
}
