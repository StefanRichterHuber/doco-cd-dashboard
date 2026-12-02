package io.github.stefanrichterhuber.dococd.dashboard;

import static io.restassured.RestAssured.given;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

/** Helpers for the API tests: a CSRF token from a rendered page, as the browser would get it. */
public final class TestSupport {

    private static final Pattern META = Pattern.compile("<meta name=\"csrf-token\" content=\"([^\"]+)\">");

    private TestSupport() {
    }

    /** A request with the CSRF cookie and header, taken from the given page. */
    public static RequestSpecification withCsrf(String page) {
        Response response = given().get(page);
        Matcher m = META.matcher(response.asString());
        if (!m.find()) {
            throw new AssertionError("no CSRF token on " + page + ": " + response.statusCode());
        }
        String token = m.group(1);
        return given().cookie("csrf-token", response.getCookie("csrf-token")).header("X-CSRF-TOKEN", token);
    }
}
