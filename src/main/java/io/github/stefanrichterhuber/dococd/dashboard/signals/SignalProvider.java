package io.github.stefanrichterhuber.dococd.dashboard.signals;

import java.util.List;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;

/**
 * Finds {@link Signal}s of an instance: services that are unhealthy or otherwise need attention. Each provider is a
 * CDI bean (e.g. {@code @Singleton}); all of them are found automatically and run in the order of their
 * {@code @jakarta.annotation.Priority} (highest first), after every refresh of the instance. To add a kind of check:
 * write one more provider; the overview, projects table and project page show its signals without frontend code.
 * <p>
 * Providers that only look at the {@link SignalSource} (the snapshot, the alerts) run on every refresh. Those that ask
 * another system (VictoriaLogs, Prometheus) are {@link #periodic()}: they run at dashboard.signals.interval and their
 * result is kept in between. A provider that throws is skipped and keeps its last result.
 * <p>
 * Signals are filtered per tenant by their project: a tenant sees those of the projects and stacks it sees; those
 * without a project (about the instance or its host) only when it sees whole instances.
 */
public interface SignalProvider {

    /** Short id, used in dashboard.signals.disabled and the doco-cd-dashboard.signals.disabled label. */
    String id();

    /** Whether it asks another system, and so runs at dashboard.signals.interval rather than on every refresh. */
    default boolean periodic() {
        return false;
    }

    /** Whether it has anything to check on this instance (e.g. only with a log store); it is not listed otherwise. */
    default boolean appliesTo(InstanceDef instance) {
        return true;
    }

    /** The signals of one instance, or why they could not be found. */
    Found signals(SignalSource source);

    /** What a provider found; error: why it could not check (signals are then usually empty). */
    record Found(List<Signal> signals, String error) {

        public Found {
            signals = signals == null ? List.of() : List.copyOf(signals);
        }

        public static Found of(List<Signal> signals) {
            return new Found(signals, null);
        }

        public static Found failed(String error) {
            return new Found(List.of(), error);
        }
    }
}
