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

    public void put(InstanceSnapshot snapshot) {
        snapshots.put(snapshot.instance(), snapshot);
        events.publish("instance", snapshot.instance());
    }
}
