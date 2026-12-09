package io.github.stefanrichterhuber.dococd.dashboard.signals;

import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.NOW;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.container;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.instance;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.project;
import static io.github.stefanrichterhuber.dococd.dashboard.signals.SignalFixtures.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceSnapshot;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.LiveEvents;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.AlertsMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.quarkus.runtime.configuration.ConfigurationException;

class SignalsTest {

    /** A provider that returns what the function gives, and counts its runs. */
    static class Fake implements SignalProvider {

        final String id;
        final boolean periodic;
        final Function<SignalSource, Found> body;
        final AtomicInteger runs = new AtomicInteger();

        Fake(String id, boolean periodic, Function<SignalSource, Found> body) {
            this.id = id;
            this.periodic = periodic;
            this.body = body;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public boolean periodic() {
            return periodic;
        }

        @Override
        public Found signals(SignalSource source) {
            runs.incrementAndGet();
            return body.apply(source);
        }
    }

    static Signals engine(LiveEvents events, SignalProvider... providers) {
        return new Signals(List.of(providers), List.of(), Duration.ofMinutes(1), events, id -> AlertsMonitor.State.NONE,
                name -> null, name -> false);
    }

    static Signal signal(String provider, Severity severity, String project, String service) {
        return Signal.about(provider, severity, "t-" + provider).project("default", project).service(service).build();
    }

    static final InstanceSnapshot SNAPSHOT = snapshot()
            .projects(project("shop", container("shop-app-1", "app", "running", null, 0, Map.of()),
                    container("shop-db-1", "db", "running", null, 0,
                            Map.of(Signals.LABEL_DISABLED, "logs, checks"))))
            .build();

    @Test
    void anUnknownDisabledProviderIsAConfigurationError() {
        var e = assertThrows(ConfigurationException.class, () -> new Signals(
                List.of(new Fake("logs", false, s -> SignalProvider.Found.of(List.of()))), List.of("log"),
                Duration.ofMinutes(1), new LiveEvents(), id -> AlertsMonitor.State.NONE, n -> null, n -> false));
        assertTrue(e.getMessage().contains("unknown provider log (known: logs)"), e.getMessage());
    }

    @Test
    void disabledProvidersDoNotRun() {
        Fake a = new Fake("a", false, s -> SignalProvider.Found.of(List.of()));
        Fake b = new Fake("b", false, s -> SignalProvider.Found.of(List.of()));
        Signals signals = new Signals(List.of(a, b), List.of("b"), Duration.ofMinutes(1), new LiveEvents(),
                id -> AlertsMonitor.State.NONE, n -> null, n -> false);
        assertEquals(List.of("a"), signals.enabled());
        signals.refresh(instance(), SNAPSHOT, NOW);
        assertEquals(0, b.runs.get());
    }

    @Test
    void signalsAreOnTheInstanceAndWorstFirst() {
        Fake p = new Fake("p", false, s -> SignalProvider.Found.of(List.of(signal("p", Severity.INFO, "shop", "app"),
                signal("p", Severity.CRITICAL, "shop", "db"), signal("p", Severity.WARNING, "shop", null))));
        var state = engine(new LiveEvents(), p).refresh(instance(), SNAPSHOT, NOW);
        assertEquals(List.of(Severity.CRITICAL, Severity.WARNING, Severity.INFO),
                state.signals().stream().map(Signal::severity).toList());
        assertTrue(state.signals().stream().allMatch(x -> "alpha".equals(x.instance())));
    }

    @Test
    void periodicProvidersRunOncePerInterval() {
        Fake periodic = new Fake("logs", true, s -> SignalProvider.Found.of(List.of()));
        Fake always = new Fake("container", false, s -> SignalProvider.Found.of(List.of()));
        Signals signals = engine(new LiveEvents(), periodic, always);
        signals.refresh(instance(), SNAPSHOT, NOW);
        signals.refresh(instance(), SNAPSHOT, NOW.plusSeconds(30));
        signals.refresh(instance(), SNAPSHOT, NOW.plusSeconds(60));
        assertEquals(2, periodic.runs.get());
        assertEquals(3, always.runs.get());
    }

    @Test
    void aProviderThatThrowsKeepsItsLastSignalsAndSaysWhy() {
        AtomicInteger calls = new AtomicInteger();
        Fake p = new Fake("p", false, s -> {
            if (calls.incrementAndGet() > 1) {
                throw new IllegalStateException("boom");
            }
            return SignalProvider.Found.of(List.of(signal("p", Severity.WARNING, "shop", "app")));
        });
        Signals signals = engine(new LiveEvents(), p);
        signals.refresh(instance(), SNAPSHOT, NOW);
        var state = signals.refresh(instance(), SNAPSHOT, NOW.plusSeconds(1));
        assertEquals(List.of("t-p", "Could not check: p"), state.signals().stream().map(Signal::title).toList());
        Signal error = state.signals().get(1);
        assertEquals(Severity.INFO, error.severity());
        assertEquals(null, error.project());
        assertEquals("failed: IllegalStateException: boom", error.detail());
        assertFalse(state.providers().getFirst().ok());
    }

    @Test
    void aProviderThatCannotCheckSaysWhy() {
        Fake p = new Fake("logs", true, s -> SignalProvider.Found.failed("VictoriaLogs not reachable"));
        var state = engine(new LiveEvents(), p).refresh(instance(), SNAPSHOT, NOW);
        assertEquals("VictoriaLogs not reachable", state.providers().getFirst().error());
        assertEquals("VictoriaLogs not reachable", state.signals().getFirst().detail());
    }

    @Test
    void servicesSwitchProvidersOffWithALabel() {
        Fake logs = new Fake("logs", false, s -> SignalProvider.Found.of(List.of(
                signal("logs", Severity.WARNING, "shop", "app"), signal("logs", Severity.WARNING, "shop", "db"))));
        Fake container = new Fake("container", false,
                s -> SignalProvider.Found.of(List.of(signal("container", Severity.CRITICAL, "shop", "db"))));
        var state = engine(new LiveEvents(), logs, container).refresh(instance(), SNAPSHOT, NOW);
        assertEquals(List.of("container|db", "logs|app"),
                state.signals().stream().map(x -> x.provider() + "|" + x.service()).toList());
    }

    @Test
    void projectSignalsAreDroppedOnlyWhenAllServicesSwitchedThemOff() {
        InstanceSnapshot allOff = snapshot()
                .projects(project("shop", container("shop-app-1", "app", "running", null, 0,
                        Map.of(Signals.LABEL_DISABLED, "all"))))
                .build();
        Fake p = new Fake("deploy", false,
                s -> SignalProvider.Found.of(List.of(signal("deploy", Severity.WARNING, "shop", null))));
        assertTrue(engine(new LiveEvents(), p).refresh(instance(), allOff, NOW).signals().isEmpty());
        assertEquals(1, engine(new LiveEvents(), p).refresh(instance(), SNAPSHOT, NOW).signals().size());
    }

    @Test
    void browsersAreToldOnlyWhenTheSignalsChange() {
        LiveEvents events = new LiveEvents();
        List<LiveEvents.LiveEvent> seen = new CopyOnWriteArrayList<>();
        events.stream().subscribe().with(seen::add);
        AtomicInteger severity = new AtomicInteger();
        Fake p = new Fake("p", false, s -> SignalProvider.Found
                .of(List.of(signal("p", Severity.values()[severity.get()], "shop", "app"))));
        Signals signals = engine(events, p);
        signals.refresh(instance(), SNAPSHOT, NOW);
        signals.refresh(instance(), SNAPSHOT, NOW.plusSeconds(10));
        assertEquals(1, seen.size());
        severity.set(1);
        signals.refresh(instance(), SNAPSHOT, NOW.plusSeconds(20));
        assertEquals(2, seen.size());
        assertEquals("instance", seen.getLast().type());
        assertEquals("alpha", seen.getLast().id());
    }
}
