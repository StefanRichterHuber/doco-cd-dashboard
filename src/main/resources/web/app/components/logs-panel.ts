// Container logs of one project from the instance's log store (VictoriaLogs): lines per level over time with the
// project's deploys marked, the lines of a time window, and on request the new lines as they arrive (server-sent
// events, bridged from the log store's live tail). A click on a histogram column shows the lines up to that time.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, get, sessionValid, type LogEvent, type LogHistogram, type LogLine, type LogPage } from '../api';
import { dateTime } from '../format';
import type { BarColumn, BarMarker, BarSeries } from './bar-chart';
import { openIssueDialog } from './issue-dialog';

const LEVELS: [string, string][] = [
  ['error', 'Error'],
  ['warn', 'Warning'],
  ['info', 'Info'],
  ['debug', 'Debug'],
  ['unknown', 'No level'],
];
const RANGES = ['15m', '1h', '6h', '24h', '7d', '14d'];
/** Stacking order of the histogram, bottom to top. */
const HISTOGRAM_SERIES: BarSeries[] = [
  { key: 'error', label: 'Error', color: 'var(--dcd-critical)' },
  { key: 'warn', label: 'Warning', color: 'var(--dcd-warning)' },
  { key: 'info', label: 'Info', color: 'var(--dcd-series)' },
  { key: 'debug', label: 'Debug', color: 'var(--dcd-neutral)' },
  { key: 'unknown', label: 'No level', color: 'var(--dcd-axis)' },
];
/** How often the histogram follows along in live mode. */
const HISTOGRAM_LIVE_MS = 60_000;
/** Lines kept in the browser while following live; the oldest are dropped. */
const MAX_LINES = 2000;

const shortTime = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });
const shortDate = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric', hour: '2-digit' });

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
    canReport: { type: Boolean, attribute: 'can-report' },
    service: { state: true },
    levels: { state: true },
    text: { state: true },
    range: { state: true },
    live: { state: true },
    page: { state: true },
    histogram: { state: true },
    end: { state: true },
    lines: { state: true },
    error: { state: true },
    loading: { state: true },
  };

  declare tenant: string;
  declare instance: string;
  declare project: string;
  declare context: string;
  declare services: string[];
  /** Operators of a project whose repository has issues: "Create issue" about the errors of the window. */
  declare canReport: boolean;
  declare service: string;
  declare levels: string[];
  declare text: string;
  declare range: string;
  declare live: boolean;
  declare page: LogPage | null;
  declare histogram: LogHistogram | null;
  /** End of the shown window (ISO time) after a click on a histogram column; null: now. */
  declare end: string | null;
  declare lines: LogLine[];
  declare error: string | null;
  declare loading: boolean;
  private source?: EventSource;
  private textTimer?: number;
  private histogramTimer?: number;
  private stickToBottom = true;

  constructor() {
    super();
    this.services = [];
    this.canReport = false;
    this.service = '';
    this.levels = [];
    this.text = '';
    this.range = '1h';
    this.live = false;
    this.page = null;
    this.histogram = null;
    this.end = null;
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
      .window {
        display: flex;
        align-items: center;
        gap: var(--wa-space-s);
      }
      .filters wa-input {
        width: 16em;
      }
      .filters wa-select {
        width: 11em;
      }
      /* phones: time, service and level on one row, the message across the full width below it */
      @media (max-width: 600px) {
        .log {
          max-height: 70dvh;
          padding: var(--wa-space-2xs) var(--wa-space-xs);
        }
        .line,
        .line.no-service {
          grid-template-columns: max-content max-content 1fr;
          gap: 0 var(--wa-space-xs);
        }
        .line + .line {
          border-top: var(--wa-border-width-s) solid var(--wa-color-surface-border);
          padding-top: 2px;
          margin-top: 2px;
        }
        .msg {
          grid-column: 1 / -1;
        }
        .filters wa-select {
          flex: 1 1 9em;
          width: auto;
        }
        .filters wa-input {
          width: 100%;
        }
        /* all six ranges in one row */
        .filters wa-radio {
          --wa-form-control-padding-inline: var(--wa-space-xs);
        }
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

  /** The histogram's filters: service and text, never levels (it shows all of them). */
  private histogramParams(): string {
    const q = new URLSearchParams();
    if (this.context) q.set('context', this.context);
    if (this.service) q.set('service', this.service);
    if (this.text.trim()) q.set('q', this.text.trim());
    q.set('range', this.range);
    return q.toString();
  }

  private async loadHistogram() {
    try {
      this.histogram = await get<LogHistogram>(`${this.base()}/histogram?${this.histogramParams()}`);
    } catch (e) {
      this.histogram = null;
      this.error = e instanceof ApiError ? e.message : String(e);
    }
  }

  private async load() {
    this.loading = true;
    this.loadHistogram();
    try {
      const extra: Record<string, string> = { range: this.range };
      if (this.end) extra.end = this.end;
      const page = await get<LogPage>(`${this.base()}?${this.params(extra)}`);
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

  private report() {
    openIssueDialog(
      { tenant: this.tenant, instance: this.instance, project: this.project, context: this.context },
      {
        type: 'logs',
        range: this.range,
        end: this.end ?? undefined,
        service: this.service || undefined,
        q: this.text || undefined,
      },
    );
  }

  /** Filters changed: reload the window, and restart the live stream with the new filters. */
  private changed() {
    this.end = null;
    this.load();
    if (this.live) {
      this.stopLive();
      this.startLive();
    }
  }

  private startLive() {
    this.live = true;
    if (this.end) {
      // live lines continue the present, not a window in the past
      this.end = null;
      this.load();
    }
    this.histogramTimer = window.setInterval(() => this.loadHistogram(), HISTOGRAM_LIVE_MS);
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
    window.clearInterval(this.histogramTimer);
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

  /** A click on a histogram column: the lines of the range up to that column's end. */
  private showUpTo(index: number) {
    const h = this.histogram;
    if (!h) return;
    const start = Date.parse(h.columns[index]);
    const end = Math.min(start + this.stepMs(h), Date.parse(h.to));
    this.stopLive();
    this.end = new Date(end).toISOString();
    this.load();
  }

  private backToNow() {
    this.end = null;
    this.load();
  }

  private stepMs(h: LogHistogram): number {
    if (h.columns.length > 1) return Date.parse(h.columns[1]) - Date.parse(h.columns[0]);
    return Date.parse(h.to) - Date.parse(h.from);
  }

  private renderHistogram() {
    const h = this.histogram;
    if (!h || h.columns.length === 0) return nothing;
    const step = this.stepMs(h);
    const long = Date.parse(h.to) - Date.parse(h.from) > 36 * 3600_000;
    const columns: BarColumn[] = h.columns.map((c, i) => {
      const t = new Date(c);
      const values: Record<string, number> = {};
      for (const [level, counts] of Object.entries(h.levels)) values[level] = counts[i] ?? 0;
      return {
        label: long ? shortDate.format(t) : shortTime.format(t),
        title: `${dateTime(c)} – ${shortTime.format(new Date(t.getTime() + step))}`,
        values,
      };
    });
    const from = Date.parse(h.from);
    const markers: BarMarker[] = h.deploys.map((d) => ({
      position: (Date.parse(d.at) - from) / step,
      label: `Deploy${d.revision ? ' ' + d.revision.slice(0, 7) : ''} at ${dateTime(d.at)}`
        + (d.status ? ` (${d.status}${d.trigger ? ', ' + d.trigger : ''})` : '')
        + (d.source === 'label' ? ' – from the containers\' deployment label' : ''),
      color: d.status === 'failed' ? 'var(--dcd-critical)' : 'var(--dcd-series-2)',
    }));
    const present = HISTOGRAM_SERIES.filter((s) => (h.levels[s.key] ?? []).some((v) => v > 0));
    return html`<dcd-bar-chart class="histogram" height="130" clickable .series=${present.length ? present : HISTOGRAM_SERIES.slice(0, 1)}
      .columns=${columns} .markers=${markers} .format=${(v: number) => compactCount(v)}
      @column-click=${(e: CustomEvent<{ index: number }>) => this.showUpTo(e.detail.index)}></dcd-bar-chart>`;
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
        ${this.canReport
          ? html`<wa-button size="s" appearance="outlined" @click=${() => this.report()}
              title="Open an issue about the error lines of this window (service and text filter apply)">
              <wa-icon slot="start" name="plus"></wa-icon>Create issue…</wa-button>`
          : nothing}
        ${this.loading ? html`<wa-spinner></wa-spinner>` : nothing}
      </div>
      ${this.error ? html`<wa-callout variant="warning">${this.error}</wa-callout>` : nothing}
      ${this.histogram?.error ? html`<wa-callout variant="warning">${this.histogram.error}</wa-callout>` : nothing}
      ${this.renderHistogram()}
      ${this.end
        ? html`<div class="window small">
            <span>Lines up to ${dateTime(this.end)}.</span>
            <wa-button size="s" appearance="plain" variant="brand" @click=${() => this.backToNow()}>Back to now</wa-button>
          </div>`
        : nothing}
      ${this.page?.truncated
        ? html`<div class="muted small">Showing the newest ${this.page.lines.length} lines of the last ${this.range}.
            Narrow the filters or the range to see older ones.</div>`
        : nothing}
      ${this.lines.length === 0
        ? html`<div class="empty">${this.loading ? '' : this.end ? 'No log lines in this window.' : `No log lines in the last ${this.range}.`}</div>`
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

/** 1234 → 1.2k: short enough for the axis. */
function compactCount(v: number): string {
  return v >= 1000 ? `${(v / 1000).toFixed(v >= 10_000 ? 0 : 1)}k` : String(Math.round(v));
}

customElements.define('dcd-logs-panel', LogsPanel);
