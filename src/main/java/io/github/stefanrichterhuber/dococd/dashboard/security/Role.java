package io.github.stefanrichterhuber.dococd.dashboard.security;

/** Dashboard roles in a tenant; each includes the ones before it. */
public enum Role {
    /** Sees everything of the tenant. */
    VIEWER,
    /** Starts, stops, restarts, recreates and scales; triggers jobs and deployments. */
    OPERATOR,
    /** Deletes projects and stacks; compacts Git mirrors; sees the connection details. */
    ADMIN;

    public boolean atLeast(Role other) {
        return compareTo(other) >= 0;
    }
}
