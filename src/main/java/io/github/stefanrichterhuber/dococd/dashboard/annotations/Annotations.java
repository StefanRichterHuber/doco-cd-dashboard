package io.github.stefanrichterhuber.dococd.dashboard.annotations;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Badge;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Schedule;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Text;
import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow.ContainerRow;
import io.quarkus.arc.All;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;

/**
 * Runs the enabled {@link AnnotationProvider}s over containers and Swarm services. Providers only see labels that are
 * not masked; links that are not absolute http(s) URLs are dropped; duplicates are removed. PROJECT-scope annotations
 * are moved from the containers to the project.
 */
@Startup
@Singleton
public class Annotations {

    private static final Logger LOG = Logger.getLogger(Annotations.class);

    private final List<AnnotationProvider> providers;
    private final Registry registry;

    @Inject
    public Annotations(@All List<AnnotationProvider> all, DashboardConfig config, Registry registry) {
        this(all, config.annotations().disabled().orElse(List.of()), registry);
    }

    /** all in the order they run; disabled: provider ids to leave out (an unknown id is a configuration error). */
    public Annotations(List<AnnotationProvider> all, List<String> disabled, Registry registry) {
        Set<String> ids = all.stream().map(AnnotationProvider::id).collect(Collectors.toCollection(TreeSet::new));
        List<String> unknown = disabled.stream().filter(d -> !ids.contains(d)).toList();
        if (!unknown.isEmpty()) {
            throw new ConfigurationException("Invalid dashboard configuration:\n - dashboard.annotations.disabled: "
                    + "unknown provider " + String.join(", ", unknown) + " (known: " + String.join(", ", ids) + ")");
        }
        this.providers = all.stream().filter(p -> !disabled.contains(p.id())).toList();
        this.registry = registry;
    }

    /** Ids of the providers that run. */
    public List<String> enabled() {
        return providers.stream().map(AnnotationProvider::id).toList();
    }

    /** The project with annotations on its containers and, once each, the project-wide ones on the project. */
    public ProjectRow annotate(InstanceDef def, ProjectRow row, List<ScheduledJob> jobs) {
        Map<String, Annotation> project = new LinkedHashMap<>();
        List<ContainerRow> containers = new ArrayList<>();
        for (ContainerRow c : row.containers()) {
            ScheduledJob job = job(jobs, row.context(), c.name());
            List<Annotation> all = annotate(new AnnotationSource(def, row.context(), row.name(), c.name(), c.service(),
                    visible(c.labels()), c.ports(), job));
            all.stream().filter(a -> a.scope() == Scope.PROJECT).forEach(a -> project.putIfAbsent(key(a), a));
            containers.add(c.withAnnotations(all.stream().filter(a -> a.scope() == Scope.CONTAINER).toList()));
        }
        return row.withAnnotations(containers, List.copyOf(project.values()));
    }

    /** A Swarm service with its annotations (no project level: a service shows all of its own). */
    public StackService annotate(InstanceDef def, StackService s, String context) {
        List<Annotation> all = annotate(new AnnotationSource(def, context, s.stack(), s.name(), s.name(),
                visible(s.labels()), s.ports(), null));
        return s.with(s.labels(), all);
    }

    /** Runs the providers for one container or service. */
    public List<Annotation> annotate(AnnotationSource source) {
        Map<String, Annotation> result = new LinkedHashMap<>();
        for (AnnotationProvider p : providers) {
            List<Annotation> found;
            try {
                found = p.annotate(source);
            } catch (RuntimeException e) {
                LOG.debugf(e, "Annotation provider %s failed for %s/%s", p.id(), source.project(), source.container());
                continue;
            }
            if (found == null) {
                continue;
            }
            for (Annotation a : found) {
                Annotation checked = checked(a);
                if (checked != null) {
                    result.putIfAbsent(key(checked), checked);
                }
            }
        }
        return List.copyOf(result.values());
    }

    /** The labels a provider may see: masked ones are left out entirely. */
    private Map<String, String> visible(Map<String, String> labels) {
        if (labels == null) {
            return Map.of();
        }
        Map<String, String> visible = new LinkedHashMap<>();
        labels.forEach((k, v) -> {
            if (k != null && v != null && !registry.masked(k)) {
                visible.put(k, v);
            }
        });
        return visible;
    }

    private static ScheduledJob job(List<ScheduledJob> jobs, String context, String container) {
        if (jobs == null || container == null) {
            return null;
        }
        String name = container.startsWith("/") ? container.substring(1) : container;
        return jobs.stream().filter(j -> name.equals(j.name()) && (j.context() == null || j.context().equals(context)))
                .findFirst().orElse(null);
    }

    /** The annotation as it may be shown, or null: links must be absolute http(s) URLs without credentials. */
    static Annotation checked(Annotation a) {
        if (a == null || a.scope() == null) {
            return null;
        }
        if (a instanceof Link l) {
            String url = httpUrl(l.url());
            return url == null || l.text() == null || l.text().isBlank() ? null
                    : new Link(l.scope(), labels(l.labels()), l.summary(), l.icon(), l.text(), url, l.title());
        }
        if (a instanceof Badge b) {
            return b.text() == null || b.text().isBlank() ? null
                    : new Badge(b.scope(), labels(b.labels()), b.summary(), b.variant() == null ? "neutral" : b.variant(),
                            b.text(), b.title());
        }
        if (a instanceof Text t) {
            return t.text() == null || t.text().isBlank() ? null
                    : new Text(t.scope(), labels(t.labels()), t.summary(), t.icon(), t.text(), t.title());
        }
        Schedule s = (Schedule) a;
        return new Schedule(s.scope(), labels(s.labels()), s.summary(), s.cron(), s.description(), s.nextRunAt(),
                s.lastRunAt(), s.lastStatus(), s.timeout(), s.notifyOn(), s.error());
    }

    /** The URL if it is an absolute http(s) URL with a host and without user info; otherwise null. */
    public static String httpUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            URI uri = new URI(value.strip());
            String scheme = uri.getScheme();
            if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getRawUserInfo() != null) {
                return null;
            }
            return uri.toASCIIString();
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    private static List<String> labels(List<String> labels) {
        return labels == null ? List.of() : List.copyOf(labels);
    }

    private static String key(Annotation a) {
        return switch (a) {
            case Link l -> "link|" + l.url();
            case Badge b -> "badge|" + b.text();
            case Text t -> "text|" + t.text();
            case Schedule _ -> "schedule";
        };
    }
}
