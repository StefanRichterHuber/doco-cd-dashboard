package io.github.stefanrichterhuber.dococd.dashboard.annotations;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * Something the dashboard shows about a container or service, worked out by an {@link AnnotationProvider} from its
 * labels and ports. Sent to the browser with a "kind"; each kind is rendered by its own web component
 * (components/annotations/ in the frontend), unknown kinds as plain text.
 * <p>
 * Common fields: scope (shown per container, or once for the project), labels (the label names it was derived from,
 * so the label table can show it next to them) and summary (also shown in the projects list).
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Annotation.Link.class, name = "link"),
        @JsonSubTypes.Type(value = Annotation.Badge.class, name = "badge"),
        @JsonSubTypes.Type(value = Annotation.Text.class, name = "text"),
        @JsonSubTypes.Type(value = Annotation.Schedule.class, name = "schedule") })
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface Annotation {

    enum Scope {
        /** Shown with the container (or Swarm service) it was found on. */
        CONTAINER,
        /** The same for the whole project (e.g. its repository); shown once. */
        PROJECT
    }

    Scope scope();

    List<String> labels();

    boolean summary();

    /** A link (opens in a new tab). Only absolute http(s) URLs get through {@link Annotations}. */
    record Link(Scope scope, List<String> labels, boolean summary, String icon, String text, String url, String title)
            implements Annotation {
    }

    /** A short state, shown as a badge. variant: neutral, brand, success, warning or danger. */
    record Badge(Scope scope, List<String> labels, boolean summary, String variant, String text, String title)
            implements Annotation {
    }

    /** A plain piece of information, optionally with an icon. */
    record Text(Scope scope, List<String> labels, boolean summary, String icon, String text, String title)
            implements Annotation {
    }

    /**
     * A doco-cd scheduled job: its cron expression, the expression in words, and the next and last run as doco-cd
     * reports them (null when the API key lacks jobs:read). The browser counts down to nextRunAt.
     */
    record Schedule(Scope scope, List<String> labels, boolean summary, String cron, String description,
            OffsetDateTime nextRunAt, OffsetDateTime lastRunAt, String lastStatus, String timeout, String notifyOn,
            String error) implements Annotation {
    }
}
