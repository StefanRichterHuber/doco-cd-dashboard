package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How the dashboard reaches an instance. UP: health and API answer; DEGRADED: reachable, but some API calls fail
 * (often a missing key permission); DOWN: no answer, unhealthy, or the API key is rejected; UNKNOWN: not checked yet.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Connection(State state, String message, Long latencyMs, Instant checkedAt, Instant lastSuccess,
        String version, Boolean metricsUp, String metricsError) {

    public enum State {
        UP,
        DEGRADED,
        DOWN,
        UNKNOWN
    }

    public static Connection unknown() {
        return new Connection(State.UNKNOWN, "not checked yet", null, null, null, null, null, null);
    }
}
