package io.github.stefanrichterhuber.dococd.dashboard.doco;

/**
 * A failed call to a doco-cd instance: an error response (status is its HTTP status) or no response at all (status
 * 0: unreachable, timeout, TLS error).
 */
public class DocoCdException extends RuntimeException {

    private final int status;
    private final String upstreamMessage;

    public DocoCdException(int status, String upstreamMessage) {
        super(status == 0 ? upstreamMessage : "doco-cd answered " + status + ": " + upstreamMessage);
        this.status = status;
        this.upstreamMessage = upstreamMessage;
    }

    public DocoCdException(String message, Throwable cause) {
        super(message, cause);
        this.status = 0;
        this.upstreamMessage = message;
    }

    /** HTTP status of doco-cd's answer, 0 when it did not answer. */
    public int status() {
        return status;
    }

    /** The error message doco-cd sent, or what went wrong when it did not answer. */
    public String upstreamMessage() {
        return upstreamMessage;
    }

    public boolean unreachable() {
        return status == 0;
    }
}
