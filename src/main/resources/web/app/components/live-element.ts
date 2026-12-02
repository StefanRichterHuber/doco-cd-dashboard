// Base class of the pages: starts with the data the page was rendered with, then reloads (debounced) when the
// server reports changes to what the page shows.
import { LitElement } from 'lit';
import { ApiError, get, initialData } from '../api';
import { subscribe, type LiveEvent } from '../live';

export abstract class LiveElement<T> extends LitElement {
  static properties = {
    tenant: {},
    data: { state: true },
    error: { state: true },
    loading: { state: true },
  };

  declare tenant: string;
  declare data: T | null;
  declare error: string | null;
  declare loading: boolean;

  private unsubscribe?: () => void;
  private timer?: number;

  constructor() {
    super();
    this.data = null;
    this.error = null;
    this.loading = false;
  }

  /** API path of the page's data, relative to the base URL. */
  protected abstract path(): string;

  /** Whether an event concerns this page; default: every change of the tenant except new metric samples. */
  protected relevant(event: LiveEvent): boolean {
    return event.type !== 'metrics';
  }

  connectedCallback() {
    super.connectedCallback();
    const initial = initialData<T>();
    if (initial) this.data = initial;
    else this.reload();
    this.unsubscribe = subscribe(this.tenant, (e) => {
      if (!this.relevant(e)) return;
      window.clearTimeout(this.timer);
      this.timer = window.setTimeout(() => this.reload(), 400);
    });
  }

  disconnectedCallback() {
    this.unsubscribe?.();
    window.clearTimeout(this.timer);
    super.disconnectedCallback();
  }

  async reload() {
    this.loading = true;
    try {
      this.data = await get<T>(this.path());
      this.error = null;
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    } finally {
      this.loading = false;
    }
  }
}
