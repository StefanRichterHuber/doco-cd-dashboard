package io.github.stefanrichterhuber.dococd.dashboard.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class McpGateTest {

    @Test
    void requestsWithoutOriginAreNotFromABrowser() {
        assertFalse(McpGate.crossOrigin(null, "dashboard.lan:8091"));
    }

    @Test
    void theDashboardsOwnOriginIsAllowed() {
        assertFalse(McpGate.crossOrigin("http://dashboard.lan:8091", "dashboard.lan:8091"));
        assertFalse(McpGate.crossOrigin("https://Dashboard.example.com", "dashboard.example.com"));
        assertFalse(McpGate.crossOrigin("https://dashboard.example.com", "dashboard.example.com:443"));
        assertFalse(McpGate.crossOrigin("http://[::1]:8080", "[::1]:8080"));
    }

    @Test
    void otherOriginsAreRefused() {
        assertTrue(McpGate.crossOrigin("https://evil.example", "dashboard.lan:8091"));
        assertTrue(McpGate.crossOrigin("http://dashboard.lan:8092", "dashboard.lan:8091"));
        assertTrue(McpGate.crossOrigin("http://dashboard.lan", "dashboard.lan:8091"));
        assertTrue(McpGate.crossOrigin("null", "dashboard.lan:8091"), "sandboxed pages send the origin null");
        assertTrue(McpGate.crossOrigin("http://dashboard.lan:8091", null));
    }
}
