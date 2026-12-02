package io.github.stefanrichterhuber.dococd.dashboard.doco;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.rest.client.ext.ResponseExceptionMapper;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Envelope;

/** Turns doco-cd's error responses ({"error": "...", "content": "..."} or plain text) into a DocoCdException. */
public class DocoCdErrorMapper implements ResponseExceptionMapper<DocoCdException> {

    @Override
    public DocoCdException toThrowable(Response response) {
        String message = null;
        try {
            if (response.getMediaType() != null && response.getMediaType().isCompatible(MediaType.APPLICATION_JSON_TYPE)) {
                Envelope<?> body = response.readEntity(Envelope.class);
                message = body.error();
                if (body.content() instanceof String s && !s.isBlank()) {
                    message = message == null ? s : message + " (" + s + ")";
                }
            } else {
                message = response.readEntity(String.class);
            }
        } catch (RuntimeException e) {
            // no readable body
        }
        if (message == null || message.isBlank()) {
            message = response.getStatusInfo().getReasonPhrase();
        }
        return new DocoCdException(response.getStatus(), message.strip());
    }
}
