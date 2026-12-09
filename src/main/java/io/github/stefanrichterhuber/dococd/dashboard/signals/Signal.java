package io.github.stefanrichterhuber.dococd.dashboard.signals;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Something about a service, project or instance that needs attention: a failing health check, errors in the logs, a
 * firing alert, a failed deploy. Found by a {@link SignalProvider}; the overview lists them, worst first.
 * <p>
 * project is null for signals about the instance or its host (shown only to tenants that see whole instances); stack
 * tells that project is a Swarm stack rather than a Compose project. key identifies the signal across refreshes.
 *
 * @param provider id of the provider that found it
 * @param since    since when it holds, when known
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Signal(String provider, Severity severity, String instance, String context, String project,
        boolean stack, String service, String title, String detail, Instant since, String key) {

    public enum Severity {
        /** Broken: a service is down or unhealthy, an alert fires. */
        @JsonProperty("critical")
        CRITICAL,
        /** Something is wrong but the service runs: errors in the logs, a failed deploy or job. */
        @JsonProperty("warning")
        WARNING,
        /** Worth knowing: a deploy behind its branch, warnings in the logs, a check that could not run. */
        @JsonProperty("info")
        INFO
    }

    /** A signal about a project (or stack) of the instance; service may be null. */
    public static Builder about(String provider, Severity severity, String title) {
        return new Builder(provider, severity, title);
    }

    /** The same signal on the given instance. */
    public Signal on(String instance) {
        return new Signal(provider, severity, instance, context, project, stack, service, title, detail, since, key);
    }

    public static final class Builder {

        private final String provider;
        private final Severity severity;
        private final String title;
        private String context;
        private String project;
        private boolean stack;
        private String service;
        private String detail;
        private Instant since;
        private String subject;

        private Builder(String provider, Severity severity, String title) {
            this.provider = provider;
            this.severity = severity;
            this.title = title;
        }

        /** A Compose project in a Docker context. */
        public Builder project(String context, String project) {
            this.context = context;
            this.project = project;
            this.stack = false;
            return this;
        }

        /** A Swarm stack. */
        public Builder stack(String context, String stack) {
            this.context = context;
            this.project = stack;
            this.stack = true;
            return this;
        }

        public Builder service(String service) {
            this.service = service;
            return this;
        }

        public Builder detail(String detail) {
            this.detail = detail;
            return this;
        }

        public Builder since(Instant since) {
            this.since = since;
            return this;
        }

        /**
         * What the signal is about within the service (a container, a job, an alert, a check); with the provider,
         * project and service it makes the key. Default: the title.
         */
        public Builder subject(String subject) {
            this.subject = subject;
            return this;
        }

        public Signal build() {
            String key = String.join("|", provider, nullToEmpty(context), nullToEmpty(project), nullToEmpty(service),
                    subject != null ? subject : nullToEmpty(title));
            return new Signal(provider, severity, null, context, project, stack, service, title, detail, since, key);
        }

        private static String nullToEmpty(String s) {
            return s == null ? "" : s;
        }
    }
}
