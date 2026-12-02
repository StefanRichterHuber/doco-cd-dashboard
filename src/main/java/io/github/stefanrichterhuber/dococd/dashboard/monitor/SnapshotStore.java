package io.github.stefanrichterhuber.dococd.dashboard.monitor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/** The latest snapshot of every instance. */
@Singleton
public class SnapshotStore {

    private final Map<String, InstanceSnapshot> snapshots = new ConcurrentHashMap<>();
    private final LiveEvents events;

    @Inject
    public SnapshotStore(LiveEvents events) {
        this.events = events;
    }

    public InstanceSnapshot get(String instance) {
        return snapshots.getOrDefault(instance, InstanceSnapshot.empty(instance));
    }

    /** Stores the snapshot; browsers are told only when it shows something new, so open pages do not poll. */
    public void put(InstanceSnapshot snapshot) {
        InstanceSnapshot previous = snapshots.put(snapshot.instance(), snapshot);
        if (!snapshot.sameContentAs(previous)) {
            events.publish("instance", snapshot.instance());
        }
    }
}
