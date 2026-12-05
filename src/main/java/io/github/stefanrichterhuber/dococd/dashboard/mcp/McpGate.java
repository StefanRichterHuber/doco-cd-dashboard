package io.github.stefanrichterhuber.dococd.dashboard.mcp;

import java.net.URI;
import java.net.URISyntaxException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.Router;

/**
 * Guards the MCP endpoint, before authentication:
 * <ul>
 * <li>Closed (404) unless dashboard.mcp.enabled is set. The extension's own switch (quarkus.mcp.server.http.enabled) is
 * fixed at build time; this one is read at startup, so the same image serves both.</li>
 * <li>Requests a browser sends from another website (an Origin of another host) are refused (403), so that a page
 * cannot use the visitor's login or trusted network to call the tools. MCP clients send no Origin. The extension
 * checks this only when the server listens on localhost; the container listens on every address.</li>
 * </ul>
 */
@ApplicationScoped
public class McpGate {

    @Inject
    DashboardConfig config;

    @ConfigProperty(name = "quarkus.mcp.server.http.root-path", defaultValue = "/mcp")
    String rootPath;

    void register(@Observes Router router) {
        boolean enabled = config.mcp().enabled();
        router.route().order(Integer.MIN_VALUE + 1).handler(context -> {
            if (!mcp(context.normalizedPath())) {
                context.next();
            } else if (!enabled) {
                context.response().setStatusCode(404).end();
            } else if (crossOrigin(context.request().getHeader(HttpHeaders.ORIGIN), context.request().authority()
                    == null ? null : context.request().authority().toString())) {
                context.response().setStatusCode(403).setStatusMessage("Cross-origin request refused").end();
            } else {
                context.next();
            }
        });
    }

    boolean mcp(String path) {
        return path.equals(rootPath) || path.startsWith(rootPath + "/");
    }

    /** Whether a browser sent the request from a page of another host (or port); no Origin: not a browser. */
    static boolean crossOrigin(String origin, String authority) {
        if (origin == null) {
            return false;
        }
        try {
            URI uri = new URI(origin);
            if (uri.getHost() == null || authority == null) {
                return true;
            }
            String host = uri.getPort() < 0 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
            String target = defaultPort(authority, uri.getScheme());
            return !defaultPort(host, uri.getScheme()).equalsIgnoreCase(target);
        } catch (URISyntaxException e) {
            return true;
        }
    }

    /** host:port, with the scheme's default port when none is given. */
    private static String defaultPort(String hostPort, String scheme) {
        boolean ipv6 = hostPort.startsWith("[");
        int colon = hostPort.lastIndexOf(':');
        boolean hasPort = ipv6 ? hostPort.indexOf("]:") > 0 : colon > 0;
        if (hasPort) {
            return hostPort;
        }
        return hostPort + ("https".equalsIgnoreCase(scheme) ? ":443" : ":80");
    }
}
