package io.github.stefanrichterhuber.dococd.dashboard.health;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;

import io.smallrye.health.api.HealthGroup;
import io.smallrye.health.api.Wellness;

/** Reachability of every doco-cd instance: /q/health/well and /q/health/group/dependencies. */
@Wellness
@HealthGroup("dependencies")
@ApplicationScoped
public class InstancesHealthCheck implements HealthCheck {

    @Inject
    DependencyHealth health;

    @Override
    public HealthCheckResponse call() {
        return health.instances();
    }
}
