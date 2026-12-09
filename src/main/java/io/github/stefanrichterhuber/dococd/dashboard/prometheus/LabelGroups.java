package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Splits labels of the form {@code <prefix><id>} and {@code <prefix><id>.<field>} into one map of fields per id. The
 * short form is the field {@value #DEFAULT_FIELD}. Masked labels are left out. Used for the metrics and checks a
 * project declares.
 */
public final class LabelGroups {

    public static final String DEFAULT_FIELD = "query";

    private LabelGroups() {
    }

    /** id -> field -> value (stripped), in the order of the labels; the first label of a field wins. */
    public static Map<String, Map<String, String>> group(String prefix, Map<String, String> labels, Set<String> fields,
            Predicate<String> masked) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        if (labels == null) {
            return result;
        }
        labels.forEach((name, value) -> {
            if (name == null || !name.startsWith(prefix) || masked.test(name)) {
                return;
            }
            String rest = name.substring(prefix.length());
            int dot = rest.lastIndexOf('.');
            String id = rest;
            String field = DEFAULT_FIELD;
            if (dot > 0 && fields.contains(rest.substring(dot + 1))) {
                id = rest.substring(0, dot);
                field = rest.substring(dot + 1);
            }
            result.computeIfAbsent(id, k -> new LinkedHashMap<>()).putIfAbsent(field,
                    value == null ? "" : value.strip());
        });
        return result;
    }
}
