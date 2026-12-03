// Server-sent events of a tenant: tells pages which instance or repository has new data.
import { sessionValid } from './api';

export interface LiveEvent {
  type: 'instance' | 'repository' | 'metrics' | 'ping';
  id: string;
  at: string;
}

type Listener = (e: LiveEvent) => void;

interface Entry {
  source: EventSource;
  listeners: Set<Listener>;
  retry?: number;
}

const sources = new Map<string, Entry>();

function connect(tenant: string, entry: Entry) {
  const source = new EventSource(`api/t/${encodeURIComponent(tenant)}/events`);
  source.onmessage = (m) => {
    try {
      const event = JSON.parse(m.data) as LiveEvent;
      if (event.type !== 'ping') entry.listeners.forEach((l) => l(event));
    } catch {
      // ignore malformed events
    }
  };
  source.onerror = async () => {
    // A dropped connection is retried by the browser itself. A failed one (an error status, or the redirect to the
    // login page once the session ended) is closed for good: find out which, then reload or reconnect.
    if (source.readyState !== EventSource.CLOSED || sources.get(tenant) !== entry) return;
    if (!(await sessionValid()) || sources.get(tenant) !== entry) return;
    entry.retry = window.setTimeout(() => {
      if (sources.get(tenant) === entry) connect(tenant, entry);
    }, 10_000);
  };
  entry.source = source;
}

/** Subscribes to the tenant's events; returns the function that ends the subscription. */
export function subscribe(tenant: string, listener: Listener): () => void {
  let entry = sources.get(tenant);
  if (!entry) {
    entry = { listeners: new Set<Listener>() } as Entry;
    sources.set(tenant, entry);
    connect(tenant, entry);
  }
  entry.listeners.add(listener);
  return () => {
    entry!.listeners.delete(listener);
    if (entry!.listeners.size === 0) {
      window.clearTimeout(entry!.retry);
      entry!.source.close();
      sources.delete(tenant);
    }
  };
}
