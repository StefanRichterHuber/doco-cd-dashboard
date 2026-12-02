package io.github.stefanrichterhuber.dococd.dashboard.health;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;

/**
 * Readiness: the configuration was loaded (an invalid one stops the application at startup). Only with
 * dashboard.health.dependencies-in-readiness=true do unreachable instances or repositories make it fail.
 */
@Readiness
@ApplicationScoped
public class ReadinessHealthCheck implements HealthCheck {

    @Inject
    Registry registry;

    @Inject
    DashboardConfig config;

    @Inject
    DependencyHealth dependencies;

    @Override
    public HealthCheckResponse call() {
        var b = HealthCheckResponse.named("dashboard configuration")
                .withData("instances", registry.instances().size())
                .withData("repositories", registry.repositories().size())
                .withData("tenants", registry.tenants().size());
        boolean up = true;
        if (config.health().dependenciesInReadiness()) {
            var instances = dependencies.instances();
            var repositories = dependencies.repositories();
            up = instances.getStatus() == HealthCheckResponse.Status.UP
                    && repositories.getStatus() == HealthCheckResponse.Status.UP;
            b.withData("dependencies", up ? "UP" : "DOWN (see /q/health/group/dependencies)");
        }
        return b.status(up).build();
    }
}
