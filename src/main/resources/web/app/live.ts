// Server-sent events of a tenant: tells pages which instance or repository has new data.

export interface LiveEvent {
  type: 'instance' | 'repository' | 'metrics' | 'ping';
  id: string;
  at: string;
}

type Listener = (e: LiveEvent) => void;

const sources = new Map<string, { source: EventSource; listeners: Set<Listener> }>();

/** Subscribes to the tenant's events; returns the function that ends the subscription. */
export function subscribe(tenant: string, listener: Listener): () => void {
  let entry = sources.get(tenant);
  if (!entry) {
    const source = new EventSource(`api/t/${encodeURIComponent(tenant)}/events`);
    const listeners = new Set<Listener>();
    source.onmessage = (m) => {
      try {
        const event = JSON.parse(m.data) as LiveEvent;
        if (event.type !== 'ping') listeners.forEach((l) => l(event));
      } catch {
        // ignore malformed events
      }
    };
    entry = { source, listeners };
    sources.set(tenant, entry);
  }
  entry.listeners.add(listener);
  return () => {
    entry!.listeners.delete(listener);
    if (entry!.listeners.size === 0) {
      entry!.source.close();
      sources.delete(tenant);
    }
  };
}
