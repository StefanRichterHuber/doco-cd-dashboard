package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.time.Instant;

import jakarta.inject.Singleton;

import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;

/** Change notifications for the browser (via SSE): which instance or repository has new data. */
@Singleton
public class LiveEvents {

    /** type: instance, repository or metrics; id: the instance or repository id. */
    public record LiveEvent(String type, String id, Instant at) {
    }

    private final BroadcastProcessor<LiveEvent> processor = BroadcastProcessor.create();

    public void publish(String type, String id) {
        processor.onNext(new LiveEvent(type, id, Instant.now()));
    }

    public Multi<LiveEvent> stream() {
        return processor;
    }
}
