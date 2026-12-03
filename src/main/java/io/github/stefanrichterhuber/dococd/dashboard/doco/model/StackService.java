package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;

/**
 * The parts of a Docker Swarm service (moby swarm.Service, as doco-cd returns it) that the dashboard shows.
 * runningTasks and desiredTasks are only known when doco-cd includes the service status. ports are the published ports
 * (Endpoint.Ports); annotations are added by the dashboard from labels and ports.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StackService(String id, String name, String stack, String image, String mode, Long replicas,
        Long runningTasks, Long desiredTasks, String updateState, String updateMessage, Map<String, String> labels,
        List<PortBinding> ports, List<Annotation> annotations) {

    public static StackService from(String stack, JsonNode s) {
        JsonNode spec = s.path("Spec");
        Map<String, String> labels = new LinkedHashMap<>();
        spec.path("Labels").properties().forEach(e -> labels.put(e.getKey(), e.getValue().asString()));
        String image = spec.path("TaskTemplate").path("ContainerSpec").path("Image").asString(null);
        if (image != null && image.contains("@sha256:")) {
            image = image.substring(0, image.indexOf("@sha256:"));
        }
        JsonNode modeNode = spec.path("Mode");
        String mode = "replicated";
        Long replicas = null;
        if (modeNode.has("Global")) {
            mode = "global";
        } else if (modeNode.has("ReplicatedJob")) {
            mode = "replicated-job";
        } else if (modeNode.has("GlobalJob")) {
            mode = "global-job";
        } else if (modeNode.path("Replicated").has("Replicas")) {
            replicas = modeNode.path("Replicated").path("Replicas").asLong();
        }
        List<PortBinding> ports = new ArrayList<>();
        for (JsonNode p : s.path("Endpoint").path("Ports")) {
            ports.add(new PortBinding("", p.path("PublishedPort").asInt(0), p.path("TargetPort").asInt(0),
                    p.path("Protocol").asString(null)));
        }
        JsonNode status = s.path("ServiceStatus");
        JsonNode update = s.path("UpdateStatus");
        return new StackService(s.path("ID").asString(null), spec.path("Name").asString(null), stack, image, mode,
                replicas, status.has("RunningTasks") ? status.path("RunningTasks").asLong() : null,
                status.has("DesiredTasks") ? status.path("DesiredTasks").asLong() : null,
                update.path("State").asString(null), update.path("Message").asString(null), labels,
                PortBinding.published(ports), List.of());
    }

    /** The same service with other (e.g. masked) labels and annotations. */
    public StackService with(Map<String, String> labels, List<Annotation> annotations) {
        return new StackService(id, name, stack, image, mode, replicas, runningTasks, desiredTasks, updateState,
                updateMessage, labels, ports, annotations);
    }
}
