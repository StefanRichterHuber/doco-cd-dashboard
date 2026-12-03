package io.github.stefanrichterhuber.dococd.dashboard.doco.model;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A container port: as doco-cd returns it in "Publishers" of a Compose container (URL = bind address, empty for a port
 * that is only exposed), or from "Endpoint.Ports" of a Swarm service. published is 0 when the port is not published.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PortBinding(@JsonAlias("URL") String hostIp, @JsonAlias("PublishedPort") int published,
        @JsonAlias("TargetPort") int target, @JsonAlias("Protocol") String protocol) {

    public PortBinding {
        hostIp = hostIp == null ? "" : hostIp.strip();
        protocol = protocol == null || protocol.isBlank() ? "tcp" : protocol.strip().toLowerCase();
    }

    /** Bound to every address of the host (0.0.0.0, :: or not given). */
    public boolean wildcard() {
        return hostIp.isEmpty() || "0.0.0.0".equals(hostIp) || "::".equals(hostIp);
    }

    /**
     * The published ports only, sorted, without duplicates: Docker lists a port published on all addresses twice
     * (0.0.0.0 and ::).
     */
    public static List<PortBinding> published(List<PortBinding> ports) {
        if (ports == null) {
            return List.of();
        }
        Map<String, PortBinding> unique = new LinkedHashMap<>();
        ports.stream().filter(p -> p != null && p.published() > 0)
                .sorted(Comparator.comparingInt((PortBinding p) -> p.published()).thenComparing(PortBinding::protocol)
                        .thenComparing(PortBinding::hostIp))
                .forEach(p -> unique.putIfAbsent(
                        (p.wildcard() ? "*" : p.hostIp()) + "|" + p.published() + "|" + p.protocol(),
                        p.wildcard() ? new PortBinding("", p.published(), p.target(), p.protocol()) : p));
        return List.copyOf(unique.values());
    }
}
