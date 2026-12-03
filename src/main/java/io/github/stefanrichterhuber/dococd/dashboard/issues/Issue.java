package io.github.stefanrichterhuber.dococd.dashboard.issues;

/** An issue as the Git hosts' APIs return it, reduced to what the dashboard needs. */
public record Issue(long number, String title, boolean open, String body, String url, String author,
        String createdAt, String updatedAt) {
}
