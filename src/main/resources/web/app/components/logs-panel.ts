// Container logs of one project from the instance's log store (VictoriaLogs): the lines of a time window, and on
// request the new lines as they arrive (server-sent events, bridged from the log store's live tail).
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, get, sessionValid, type LogEvent, type LogLine, type LogPage } from '../api';
import { dateTime } from '../format';

const LEVELS: [string, string][] = [
  ['error', 'Error'],
  ['warn', 'Warning'],
  ['info', 'Info'],
  ['debug', 'Debug'],
  ['unknown', 'No level'],
];
const RANGES = ['15m', '1h', '6h', '24h', '7d', '14d'];
/** Lines kept in the browser while following live; the oldest are dropped. */
const MAX_LINES = 2000;

const timeFormat = new Intl.DateTimeFormat(undefined, {
  month: 'short',
  day: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
});

export class LogsPanel extends LitElement {
  static properties = {
    tenant: {},
    instance: {},
    project: {},
    context: {},
    services: { attribute: false },
    service: { state: true },
    levels: { state: true },
    text: { state: true },
    range: { state: true },
    live: { state: true },
    page: { state: true },
    lines: { state: true },
    error: { state: true },
    loading: { state: true },
  };

  declare tenant: string;
  declare instance: string;
  declare project: string;
  declare context: string;
  declare services: string[];
  declare service: string;
  declare levels: string[];
  declare text: string;
  declare range: string;
  declare live: boolean;
  declare page: LogPage | null;
  declare lines: LogLine[];
  declare error: string | null;
  declare loading: boolean;
  private source?: EventSource;
  private textTimer?: number;
  private stickToBottom = true;

  constructor() {
    super();
    this.services = [];
    this.service = '';
    this.levels = [];
    this.text = '';
    this.range = '1h';
    this.live = false;
    this.page = null;
    this.lines = [];
    this.error = null;
    this.loading = false;
  }

  static styles = [
    shared,
    css`
      .log {
        max-height: 60vh;
        overflow: auto;
        font-family: var(--wa-font-family-code);
        font-size: var(--wa-font-size-xs);
        line-height: 1.5;
        border: var(--wa-border-width-s) solid var(--wa-color-surface-border);
        border-radius: var(--wa-border-radius-m);
        padding: var(--wa-space-xs) var(--wa-space-s);
      }
      .line {
        display: grid;
        grid-template-columns: max-content max-content max-content 1fr;
        gap: var(--wa-space-s);
      }
      .line.no-service {
        grid-template-columns: max-content max-content 1fr;
      }
      .t,
      .svc {
        color: var(--wa-color-text-quiet);
        white-space: nowrap;
      }
      .lvl {
        min-width: 3.5em;
        text-transform: uppercase;
        color: var(--wa-color-text-quiet);
      }
      .lvl.error {
        color: var(--wa-color-danger-on-quiet);
        font-weight: var(--wa-font-weight-semibold);
      }
      .lvl.warn {
        color: var(--wa-color-warning-on-quiet);
      }
      .msg {
        white-space: pre-wrap;
        overflow-wrap: anywhere;
      }
      .line.stderr .msg {
        color: var(--wa-color-danger-on-quiet);
      }
      .line.error {
        background: var(--wa-color-danger-fill-quiet);
      }
      .filters wa-input {
        width: 16em;
      }
      .filters wa-select {
        width: 11em;
      }
    `,
  ];

  connectedCallback() {
    super.connectedCallback();
    this.load();
  }

  disconnectedCallback() {
    this.stopLive();
    window.clearTimeout(this.textTimer);
    super.disconnectedCallback();
  }

  /** Query string of the current filters; level repeats. */
  private params(extra: Record<string, string> = {}): string {
    const q = new URLSearchParams();
    if (this.context) q.set('context', this.context);
    if (this.service) q.set('service', this.service);
    for (const l of this.levels) q.append('level', l);
    if (this.text.trim()) q.set('q', this.text.trim());
    for (const [k, v] of Object.entries(extra)) q.set(k, v);
    return q.toString();
  }

  private base() {
    return `api/t/${enc(this.tenant)}/i/${enc(this.instance)}/projects/${enc(this.project)}/logs`;
  }

  private async load() {
    this.loading = true;
    try {
      const page = await get<LogPage>(`${this.base()}?${this.params({ range: this.range })}`);
      this.page = page;
      this.lines = page.lines;
      this.error = page.error ?? null;
      this.stickToBottom = true;
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    } finally {
      this.loading = false;
    }
  }

  /** Filters changed: reload the window, and restart the live stream with the new filters. */
  private changed() {
    this.load();
    if (this.live) {
      this.stopLive();
      this.startLive();
    }
  }

  private startLive() {
    this.live = true;
    const source = new EventSource(`${this.base()}/stream?${this.params()}`);
    source.onmessage = (m) => {
      let event: LogEvent;
      try {
        event = JSON.parse(m.data) as LogEvent;
      } catch {
        return;
      }
      if (event.type === 'line' && event.line) {
        const lines = [...this.lines, event.line];
        this.lines = lines.length > MAX_LINES ? lines.slice(lines.length - MAX_LINES) : lines;
      } else if (event.type === 'error') {
        this.error = event.error ?? 'The live stream ended.';
        this.stopLive();
      }
    };
    source.onerror = async () => {
      // EventSource would reconnect forever (also after a 404 or a logout); stop and let the user retry
      this.error = 'The live stream was interrupted.';
      this.stopLive();
      await sessionValid(); // reloads the page when the login session has ended
    };
    this.source = source;
  }

  private stopLive() {
    this.source?.close();
    this.source = undefined;
    this.live = false;
  }

  private toggleLive() {
    if (this.live) {
      this.stopLive();
    } else {
      this.error = null;
      this.stickToBottom = true;
      this.startLive();
    }
  }

  private onScroll(e: Event) {
    const el = e.target as HTMLElement;
    this.stickToBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 40;
  }

  protected updated() {
    const box = this.renderRoot.querySelector<HTMLElement>('.log');
    if (box && this.stickToBottom) box.scrollTop = box.scrollHeight;
  }

  render() {
    const showService = !this.service;
    return html`<div class="stack">
      <div class="toolbar filters">
        <wa-select size="s" label="Service" value=${this.service} with-clear placeholder="All"
          @change=${(e: Event) => {
            this.service = (e.target as any).value ?? '';
            this.changed();
          }}>
          ${this.services.map((s) => html`<wa-option value=${s}>${s}</wa-option>`)}
        </wa-select>
        <wa-select size="s" label="Level" multiple with-clear placeholder="All" .value=${this.levels}
          @change=${(e: Event) => {
            const v = (e.target as any).value;
            this.levels = Array.isArray(v) ? v : v ? [v] : [];
            this.changed();
          }}>
          ${LEVELS.map(([v, l]) => html`<wa-option value=${v}>${l}</wa-option>`)}
        </wa-select>
        <wa-input size="s" label="Contains" placeholder="Text, any case" with-clear maxlength="200" value=${this.text}
          @input=${(e: Event) => {
            this.text = (e.target as any).value ?? '';
            window.clearTimeout(this.textTimer);
            this.textTimer = window.setTimeout(() => this.changed(), 500);
          }}>
          <wa-icon slot="start" name="magnifying-glass"></wa-icon>
        </wa-input>
        <wa-radio-group size="s" label="Last" orientation="horizontal" value=${this.range}
          @change=${(e: Event) => {
            this.range = (e.target as any).value;
            this.changed();
          }}>
          ${RANGES.map((r) => html`<wa-radio appearance="button" value=${r}>${r}</wa-radio>`)}
        </wa-radio-group>
        <wa-button size="s" variant=${this.live ? 'brand' : 'neutral'} appearance=${this.live ? 'accent' : 'outlined'}
          @click=${() => this.toggleLive()} title="Append new lines as they arrive (a few seconds late)">
          <wa-icon slot="start" name=${this.live ? 'stop' : 'satellite-dish'}></wa-icon>${this.live ? 'Stop' : 'Live'}
        </wa-button>
        <wa-button size="s" appearance="plain" @click=${() => this.load()} title="Reload">
          <wa-icon name="rotate-right" label="Reload"></wa-icon>
        </wa-button>
        ${this.loading ? html`<wa-spinner></wa-spinner>` : nothing}
      </div>
      ${this.error ? html`<wa-callout variant="warning">${this.error}</wa-callout>` : nothing}
      ${this.page?.truncated
        ? html`<div class="muted small">Showing the newest ${this.page.lines.length} lines of the last ${this.range}.
            Narrow the filters or the range to see older ones.</div>`
        : nothing}
      ${this.lines.length === 0
        ? html`<div class="empty">${this.loading ? '' : `No log lines in the last ${this.range}.`}</div>`
        : html`<div class="log" @scroll=${(e: Event) => this.onScroll(e)}>
            ${this.lines.map(
              (l) => html`<div class="line ${showService ? '' : 'no-service'} ${l.stream === 'stderr' ? 'stderr' : ''} ${l.level === 'error' ? 'error' : ''}">
                <span class="t" title=${dateTime(l.time)}>${l.time ? timeFormat.format(new Date(l.time)) : ''}</span>
                ${showService ? html`<span class="svc" title=${l.container ?? ''}>${l.service ?? ''}</span>` : nothing}
                <span class="lvl ${l.level ?? ''}">${l.level && l.level !== 'unknown' ? l.level : ''}</span>
                <span class="msg">${l.message}</span>
              </div>`,
            )}
          </div>`}
      ${this.page?.query
        ? html`<wa-details summary="LogsQL" appearance="plain">
            <div class="mono small wrap">${this.page.query}</div>
          </wa-details>`
        : nothing}
    </div>`;
  }
}

customElements.define('dcd-logs-panel', LogsPanel);
