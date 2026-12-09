package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.util.List;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.monitor.Connection;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/** The instance itself: doco-cd does not answer (critical), or some of its API calls fail (warning). */
@Singleton
@Priority(100)
public class ConnectionSignals implements SignalProvider {

    @Override
    public String id() {
        return "connection";
    }

    @Override
    public Found signals(SignalSource s) {
        Connection c = s.snapshot().connection();
        if (c == null) {
            return Found.of(List.of());
        }
        return switch (c.state()) {
            case DOWN -> Found.of(List.of(Signal.about(id(), Severity.CRITICAL, "doco-cd not reachable")
                    .detail(c.message()).since(c.lastSuccess()).subject("connection").build()));
            case DEGRADED -> Found.of(List.of(Signal.about(id(), Severity.WARNING, "doco-cd answers in part")
                    .detail(c.message()).subject("connection").build()));
            default -> Found.of(List.of());
        };
    }
}
