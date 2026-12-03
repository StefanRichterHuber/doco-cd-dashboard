package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import java.util.List;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;

/**
 * POST /hooks/alertmanager: Alertmanager's webhook receiver (http_config.authorization with the bearer token of
 * dashboard.reactions.token). Outside the login and the browser's CSRF protection, which a webhook cannot take part
 * in. Answers 404 while reactions are off, 401 without the token, and otherwise 200 with what happened to each alert:
 * Alertmanager retries only on 5xx, and a failed reaction would fail the same way again.
 */
@ApplicationScoped
public class AlertmanagerHook {

    public static final String PATH = "/hooks/alertmanager";
    static final long MAX_BODY = 1024 * 1024;

    @Inject
    Reactions reactions;

    @Inject
    ObjectMapper json;

    void register(@Observes Router router) {
        router.post(PATH).order(-10).handler(BodyHandler.create().setBodyLimit(MAX_BODY));
        router.post(PATH).order(-9).blockingHandler(this::handle, false);
    }

    void handle(RoutingContext ctx) {
        if (!reactions.on()) {
            ctx.response().setStatusCode(404).end();
            return;
        }
        if (!reactions.authorized(ctx.request().getHeader("Authorization"))) {
            ctx.response().setStatusCode(401).putHeader("WWW-Authenticate", "Bearer").end();
            return;
        }
        JsonNode message;
        try {
            message = json.readTree(ctx.body().asString());
        } catch (JacksonException | NullPointerException e) {
            reply(ctx, 400, Map.of("error", "not an Alertmanager webhook message (JSON)"));
            return;
        }
        List<Reactions.Result> results = reactions.handle(message);
        reply(ctx, 200, Map.of("results", results));
    }

    private void reply(RoutingContext ctx, int status, Object body) {
        ctx.response().setStatusCode(status).putHeader("Content-Type", "application/json")
                .end(json.writeValueAsString(body));
    }
}
