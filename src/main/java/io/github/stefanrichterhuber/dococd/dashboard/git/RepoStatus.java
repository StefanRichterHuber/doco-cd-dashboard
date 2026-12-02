package io.github.stefanrichterhuber.dococd.dashboard.git;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Result of probing a repository. checked is false for SSH URLs, which are not probed (state stays UP). sha is the
 * commit the configured reference points to, ref the full ref name.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RepoStatus(String repository, State state, boolean checked, String message, Long latencyMs,
        String ref, String sha, Instant checkedAt, Instant lastSuccess) {

    public enum State {
        UP,
        DOWN,
        UNKNOWN
    }

    public static RepoStatus unknown(String repository) {
        return new RepoStatus(repository, State.UNKNOWN, false, "not checked yet", null, null, null, null, null);
    }
}
