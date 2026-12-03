package io.github.stefanrichterhuber.dococd.dashboard.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;

/**
 * A browser that leaves a page, reloads it or changes a filter closes its open requests (and the live event stream).
 * Writing the answer then fails. Quarkus logs such failures at DEBUG, but only if the exception itself is an
 * IOException: Jackson 3 wraps it (JacksonIOException, DatabindException), and closed event streams fail with a plain
 * VertxException, so they would be logged as errors with a stack trace. This handler runs before Quarkus' own and logs
 * failures on a closed connection at DEBUG: nothing can be sent there anyway. Every other failure passes on unchanged,
 * including an IOException of the dashboard's own calls (to doco-cd, say) while the browser still waits.
 */
@ApplicationScoped
public class ClientDisconnects {

    private static final Logger LOG = Logger.getLogger(ClientDisconnects.class);

    void register(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).failureHandler(ClientDisconnects::handle);
    }

    static void handle(RoutingContext context) {
        if (!context.response().closed()) {
            context.next();
            return;
        }
        LOG.debugf("The client closed the connection during %s %s: %s", context.request().method(),
                context.request().path(), context.failure());
    }
}
