package io.github.stefanrichterhuber.dococd.dashboard;

import static io.restassured.RestAssured.given;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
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

    /** The audit lines written while the action runs. */
    public static List<String> audit(Runnable action) {
        List<String> lines = new CopyOnWriteArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                lines.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Logger.getLogger("audit").addHandler(handler);
        try {
            action.run();
        } finally {
            Logger.getLogger("audit").removeHandler(handler);
        }
        return lines;
    }
}
