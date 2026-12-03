package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Text;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.PortBinding;

/**
 * Published ports as links to the instance's host (dashboard.instances.&lt;id&gt;.published-host): http, or https for
 * 443 and 8443. Ports bound to localhost, UDP ports and ports of instances without a published host are shown as
 * text.
 */
@Singleton
@Priority(90)
public class PublishedPorts implements AnnotationProvider {

    @Override
    public String id() {
        return "ports";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        List<Annotation> result = new ArrayList<>();
        Optional<String> publishedHost = s.instance().publishedHost();
        for (PortBinding p : PortBinding.published(s.ports())) {
            String mapping = p.published() + " → " + p.target() + "/" + p.protocol();
            if (loopback(p.hostIp())) {
                result.add(new Text(Scope.CONTAINER, List.of(), false, "plug", p.hostIp() + ":" + mapping,
                        "Published on " + p.hostIp() + " only: reachable from the host itself"));
                continue;
            }
            if (!"tcp".equals(p.protocol())) {
                result.add(new Text(Scope.CONTAINER, List.of(), false, "plug", mapping, "Published port"));
                continue;
            }
            String host = p.wildcard() ? publishedHost.orElse(null) : p.hostIp();
            if (host == null) {
                result.add(new Text(Scope.CONTAINER, List.of(), false, "plug", mapping,
                        "Published port; set dashboard.instances." + s.instance().id()
                                + ".published-host to link it"));
                continue;
            }
            boolean https = p.target() == 443 || p.target() == 8443 || p.published() == 443 || p.published() == 8443;
            String scheme = https ? "https" : "http";
            boolean defaultPort = https ? p.published() == 443 : p.published() == 80;
            String url = scheme + "://" + bracketed(host) + (defaultPort ? "" : ":" + p.published()) + "/";
            result.add(new Link(Scope.CONTAINER, List.of(), true, "plug", mapping, url,
                    "Published port " + p.published() + " on " + host));
        }
        return result;
    }

    static boolean loopback(String ip) {
        return ip != null && (ip.startsWith("127.") || "::1".equals(ip) || "[::1]".equals(ip)
                || "localhost".equalsIgnoreCase(ip));
    }

    /** IPv6 addresses need brackets in a URL. */
    static String bracketed(String host) {
        return host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
    }
}
