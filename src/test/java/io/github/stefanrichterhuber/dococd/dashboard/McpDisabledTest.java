package io.github.stefanrichterhuber.dococd.dashboard;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Without dashboard.mcp.enabled, the MCP endpoint is not there, even for an admin. */
@QuarkusTest
class McpDisabledTest {

    @Test
    @TestSecurity(user = "root", roles = "platform-admins")
    void theEndpointIsNotFound() {
        given().contentType(ContentType.JSON)
                .body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}")
                .post("/mcp").then().statusCode(404);
        given().get("/mcp/sse").then().statusCode(404);
        // other paths are not affected
        given().get("/api/me").then().statusCode(200);
    }
}
