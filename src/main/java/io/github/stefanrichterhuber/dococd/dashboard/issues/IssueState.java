package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the dashboard knew when it last wrote an issue, kept as a hidden HTML comment at the end of the issue body (as
 * gitea-trivy does). It tells the dashboard's issues apart from others and which findings an issue already reports,
 * so a restart loses nothing.
 *
 * @param key  what the issue is about: instance/project/type
 * @param seen hashes of the findings already reported, oldest first (at most {@link #MAX_SEEN})
 * @param at   when the dashboard last wrote the issue
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IssueState(int v, String key, List<String> seen, String at) {

    public static final String MARKER_PREFIX = "<!-- doco-cd-dashboard:state ";
    static final String MARKER_SUFFIX = " -->";
    static final int MAX_SEEN = 200;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public IssueState {
        seen = seen == null ? List.of() : List.copyOf(seen);
    }

    public static IssueState of(String key, Collection<String> seen, String at) {
        return new IssueState(1, key, capped(new ArrayList<>(new LinkedHashSet<>(seen))), at);
    }

    /** The state with the given hashes added (the oldest drop out beyond {@link #MAX_SEEN}). */
    public IssueState plus(Collection<String> hashes, String now) {
        LinkedHashSet<String> all = new LinkedHashSet<>(seen);
        all.addAll(hashes);
        return new IssueState(1, key, capped(new ArrayList<>(all)), now);
    }

    private static List<String> capped(List<String> list) {
        return list.size() <= MAX_SEEN ? list : list.subList(list.size() - MAX_SEEN, list.size());
    }

    /** The last marker in the body; empty without one, or when it cannot be read (such an issue never matches). */
    public static Optional<IssueState> parse(String body) {
        if (body == null) {
            return Optional.empty();
        }
        int start = body.lastIndexOf(MARKER_PREFIX);
        if (start < 0) {
            return Optional.empty();
        }
        int end = body.indexOf(MARKER_SUFFIX, start + MARKER_PREFIX.length());
        if (end < 0) {
            return Optional.empty();
        }
        try {
            IssueState state = JSON.readValue(body.substring(start + MARKER_PREFIX.length(), end), IssueState.class);
            return state.key() == null || state.key().isBlank() ? Optional.empty() : Optional.of(state);
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    public String marker() {
        // "<" and ">" only occur inside JSON strings: escaped, a key can never end the HTML comment
        return MARKER_PREFIX + JSON.writeValueAsString(this).replace("<", "\\u003c").replace(">", "\\u003e")
                + MARKER_SUFFIX;
    }

    /** The body with its last marker replaced by this one, or with this one appended. */
    public String replaceIn(String body) {
        String text = body == null ? "" : body;
        int start = text.lastIndexOf(MARKER_PREFIX);
        int end = start < 0 ? -1 : text.indexOf(MARKER_SUFFIX, start + MARKER_PREFIX.length());
        if (end < 0) {
            return text.stripTrailing() + "\n\n" + marker();
        }
        return text.substring(0, start) + marker() + text.substring(end + MARKER_SUFFIX.length());
    }
}
