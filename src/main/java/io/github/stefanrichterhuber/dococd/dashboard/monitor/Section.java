package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.github.stefanrichterhuber.dococd.dashboard.doco.DocoCdException;

/**
 * One part of an instance snapshot (runs, projects ...): the data of the last successful fetch, or why the fetch
 * failed. status is doco-cd's HTTP status of the failure (0: no answer).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Section<T>(T data, String error, Integer status, String permission) {

    public static <T> Section<T> ok(T data) {
        return new Section<>(data, null, null, null);
    }

    /** A failed fetch; for 403 the API key permission that is missing. */
    public static <T> Section<T> failed(DocoCdException e, String permission, T previous) {
        String message = switch (e.status()) {
            case 401 -> "doco-cd rejected the API key";
            case 403 -> "the API key lacks the permission " + permission;
            default -> e.getMessage();
        };
        return new Section<>(previous, message, e.status(), e.status() == 403 ? permission : null);
    }

    public static <T> Section<T> notApplicable(String reason) {
        return new Section<>(null, reason, null, null);
    }

    public boolean ok() {
        return error == null;
    }
}
