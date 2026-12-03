package io.github.stefanrichterhuber.dococd.dashboard.annotations;

import java.util.List;
import java.util.Map;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;

/**
 * What a provider may look at: the instance, where the container belongs, its labels without masked ones, its
 * published ports, and the doco-cd scheduled job of the container (null when there is none or the API key lacks
 * jobs:read). For a Swarm service, container is the service name and job is null.
 */
public record AnnotationSource(InstanceDef instance, String context, String project, String container,
        String service, Map<String, String> labels, List<PortBinding> ports, ScheduledJob job) {

    public AnnotationSource {
        labels = labels == null ? Map.of() : Map.copyOf(labels);
        ports = ports == null ? List.of() : List.copyOf(ports);
    }

    public String label(String name) {
        return labels.get(name);
    }
}
