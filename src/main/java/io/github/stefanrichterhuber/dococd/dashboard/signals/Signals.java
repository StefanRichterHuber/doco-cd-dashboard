package io.github.stefanrichterhuber.dococd.dashboard.signals;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.jboss.logging.Logger;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdClients;
import io.github.stefanrichterhuber.dococd.dashboard.git.GitRepoProbe;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider.Found;
import io.quarkus.arc.All;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;

/**
 * Runs the enabled {@link SignalProvider}s after every refresh of an instance and keeps what they found. Browsers are
 * told (event "instance") only when the signals changed. Services can switch providers off for themselves with the
 * label {@value #LABEL_DISABLED} (provider ids separated by commas, or "all").
 */
@Startup
@Singleton
public class Signals {

    private static final Logger LOG = Logger.getLogger(Signals.class);

    /** Service label: provider ids (comma-separated) whose signals this service does not want, or "all". */
    public static final String LABEL_DISABLED = "doco-cd-dashboard.signals.disabled";

    /** Order of the list: worst first, then the oldest, then by key. */
    public static final Comparator<Signal> ORDER = Comparator.comparing(Signal::severity)
            .thenComparing(Signal::since, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Signal::key);

    /** When a provider last ran on an instance, and whether it could check (error: why not). */
    public record ProviderStatus(String provider, String error, Instant checkedAt) {

        public boolean ok() {
            return error == null;
        }
    }

    /** The signals of an instance, in {@link #ORDER}, and the state of each provider that applies to it. */
    public record State(List<Signal> signals, List<ProviderStatus> providers) {

        public static final State NONE = new State(List.of(), List.of());
    }

    private record Last(Found found, Instant at) {
    }

    private final List<SignalProvider> providers;
    private final Duration interval;
    private final LiveEvents events;
    private final Function<String, AlertsMonitor.State> alerts;
    private final Function<String, RepoStatus> repositories;
    private final Predicate<String> masked;
    private final Map<String, Map<String, Last>> last = new ConcurrentHashMap<>();
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    @Inject
    public Signals(@All List<SignalProvider> all, DashboardConfig config, Registry registry, LiveEvents events,
            AlertsMonitor alerts, GitRepoProbe git) {
        this(all, config.signals().disabled().orElse(List.of()), config.signals().interval(), events, alerts::get,
                name -> registry.repositoryNamed(name).map(RepoDef::id).map(git::status).orElse(null),
                registry::masked);
    }

    /**
     * all: in the order they run; disabled: provider ids to leave out (an unknown id is a configuration error);
     * interval: how often periodic providers run.
     */
    public Signals(List<SignalProvider> all, List<String> disabled, Duration interval, LiveEvents events,
            Function<String, AlertsMonitor.State> alerts, Function<String, RepoStatus> repositories,
            Predicate<String> masked) {
        Set<String> ids = all.stream().map(SignalProvider::id).collect(Collectors.toCollection(TreeSet::new));
        List<String> unknown = disabled.stream().filter(d -> !ids.contains(d)).toList();
        if (!unknown.isEmpty()) {
            throw new ConfigurationException("Invalid dashboard configuration:\n - dashboard.signals.disabled: "
                    + "unknown provider " + String.join(", ", unknown) + " (known: " + String.join(", ", ids) + ")");
        }
        this.providers = all.stream().filter(p -> !disabled.contains(p.id())).toList();
        this.interval = interval;
        this.events = events;
        this.alerts = alerts;
        this.repositories = repositories;
        this.masked = masked;
    }

    /** Ids of the providers that run. */
    public List<String> enabled() {
        return providers.stream().map(SignalProvider::id).toList();
    }

    public State get(String instance) {
        return states.getOrDefault(instance, State.NONE);
    }

    /** Runs the providers that are due on the instance's new snapshot; tells browsers when the signals changed. */
    public void refresh(InstanceDef def, InstanceSnapshot snapshot) {
        refresh(def, snapshot, Instant.now());
    }

    State refresh(InstanceDef def, InstanceSnapshot snapshot, Instant now) {
        synchronized (locks.computeIfAbsent(def.id(), k -> new Object())) {
            SignalSource source = new SignalSource(def, snapshot, alerts.apply(def.id()), repositories, masked, now);
            Map<String, Last> results = last.computeIfAbsent(def.id(), k -> new HashMap<>());
            List<Signal> signals = new ArrayList<>();
            List<ProviderStatus> statuses = new ArrayList<>();
            for (SignalProvider p : providers) {
                if (!p.appliesTo(def)) {
                    continue;
                }
                Last previous = results.get(p.id());
                Last current = previous;
                if (previous == null || !p.periodic() || !now.isBefore(previous.at().plus(interval))) {
                    current = run(p, source, previous, now);
                    results.put(p.id(), current);
                }
                signals.addAll(current.found().signals());
                if (current.found().error() != null) {
                    signals.add(Signal.about(p.id(), Severity.INFO, "Could not check: " + p.id())
                            .detail(current.found().error()).subject("error").build());
                }
                statuses.add(new ProviderStatus(p.id(), current.found().error(), current.at()));
            }
            List<Signal> shown = wanted(signals, snapshot).stream().map(x -> x.on(def.id())).sorted(ORDER)
                    .toList();
            State next = new State(shown, List.copyOf(statuses));
            State before = states.put(def.id(), next);
            if (before == null ? !shown.isEmpty() : !before.signals().equals(shown)) {
                events.publish("instance", def.id());
            }
            return next;
        }
    }

    private static Last run(SignalProvider p, SignalSource source, Last previous, Instant now) {
        try {
            Found found = p.signals(source);
            return new Last(found == null ? Found.of(List.of()) : found, now);
        } catch (RuntimeException e) {
            LOG.debugf(e, "Signal provider %s failed for %s", p.id(), source.instance().id());
            List<Signal> kept = previous == null ? List.of() : previous.found().signals();
            return new Last(new Found(kept, "failed: " + DocoCdClients.rootMessage(e)), now);
        }
    }

    /** The signals without those the services switched off with {@value #LABEL_DISABLED}. */
    static List<Signal> wanted(List<Signal> signals, InstanceSnapshot snapshot) {
        // context|project|service -> disabled provider ids; context|project -> the services of the project
        Map<String, Set<String>> disabled = new HashMap<>();
        Map<String, Set<String>> services = new HashMap<>();
        if (snapshot.projects().data() != null) {
            for (ProjectRow p : snapshot.projects().data()) {
                for (ProjectRow.ContainerRow c : p.containers()) {
                    String service = c.service() != null ? c.service() : c.name();
                    services.computeIfAbsent(p.context() + "|" + p.name(), k -> new HashSet<>()).add(service);
                    Set<String> off = ids(c.labels() == null ? null : c.labels().get(LABEL_DISABLED));
                    if (!off.isEmpty()) {
                        disabled.computeIfAbsent(p.context() + "|" + p.name() + "|" + service, k -> new HashSet<>())
                                .addAll(off);
                    }
                }
            }
        }
        if (snapshot.stacks().data() != null) {
            snapshot.stacks().data().forEach(s -> {
                Set<String> off = ids(s.labels() == null ? null : s.labels().get(LABEL_DISABLED));
                services.computeIfAbsent("*|" + s.stack(), k -> new HashSet<>()).add(s.name());
                if (!off.isEmpty()) {
                    disabled.computeIfAbsent("*|" + s.stack() + "|" + s.name(), k -> new HashSet<>()).addAll(off);
                }
            });
        }
        if (disabled.isEmpty()) {
            return signals;
        }
        return signals.stream().filter(x -> {
            if (x.project() == null) {
                return true;
            }
            String project = (x.stack() ? "*" : x.context()) + "|" + x.project();
            if (x.service() != null) {
                return !off(disabled.get(project + "|" + x.service()), x.provider());
            }
            // about the whole project: dropped when all of its services switched the provider off
            Set<String> all = services.getOrDefault(project, Set.of());
            return all.isEmpty() || !all.stream().allMatch(s -> off(disabled.get(project + "|" + s), x.provider()));
        }).toList();
    }

    private static boolean off(Set<String> disabled, String provider) {
        return disabled != null && (disabled.contains(provider) || disabled.contains("all"));
    }

    private static Set<String> ids(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        if ("true".equalsIgnoreCase(value.strip())) {
            return Set.of("all");
        }
        return Arrays.stream(value.split(",")).map(String::strip).map(String::toLowerCase)
                .filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }
}
