package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One thing to do when an alert fires, as declared in a service label
 * (doco-cd-dashboard.on-alert.&lt;alert&gt;: issue:bot-fix, restart): issue[:template], restart, recreate or
 * job:&lt;name&gt;. Nothing that removes or deploys: no stop, delete or deploy.
 *
 * @param arg the template (issue) or the job name (job); null otherwise
 */
public record Reaction(String kind, String arg) {

    public static final String LABEL_PREFIX = "doco-cd-dashboard.on-alert.";
    static final Set<String> KINDS = Set.of("issue", "restart", "recreate", "job");

    /** The reactions of a label value, and what was left out (unknown or not allowed). */
    public record Parsed(List<Reaction> reactions, List<String> rejected) {
    }

    public static Parsed parse(String value) {
        Set<Reaction> reactions = new LinkedHashSet<>();
        List<String> rejected = new ArrayList<>();
        for (String part : value.split(",")) {
            String p = part.strip();
            if (p.isEmpty()) {
                continue;
            }
            int colon = p.indexOf(':');
            String kind = (colon < 0 ? p : p.substring(0, colon)).strip().toLowerCase(java.util.Locale.ROOT);
            String arg = colon < 0 ? null : p.substring(colon + 1).strip();
            boolean ok = KINDS.contains(kind)
                    && switch (kind) {
                        case "job" -> arg != null && !arg.isEmpty();
                        case "issue" -> arg == null || !arg.isEmpty();
                        default -> arg == null;
                    };
            if (ok) {
                reactions.add(new Reaction(kind, arg));
            } else {
                rejected.add(p);
            }
        }
        return new Parsed(List.copyOf(reactions), rejected);
    }

    @Override
    public String toString() {
        return arg == null ? kind : kind + ":" + arg;
    }
}
