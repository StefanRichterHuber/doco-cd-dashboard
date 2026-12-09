// Charts from doco-cd's Prometheus metrics of one instance, narrowed to the tenant's repositories.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, get, type Metrics, type SeriesView } from '../api';
import { bytes, compact, dateTime, duration, num, time } from '../format';
import { subscribe } from '../live';
import type { BarColumn, BarSeries } from './bar-chart';

export class MetricsPanel extends LitElement {
  static properties = {
    tenant: {},
    instance: {},
    range: { state: true },
    data: { state: true },
    error: { state: true },
  };

  declare tenant: string;
  declare instance: string;
  declare range: string;
  declare data: Metrics | null;
  declare error: string | null;
  private unsubscribe?: () => void;
  private timer?: number;

  constructor() {
    super();
    this.range = '24h';
    this.data = null;
    this.error = null;
  }

  static styles = [
    shared,
    css`
      .charts {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(min(420px, 100%), 1fr));
        gap: var(--wa-space-m);
      }
      .gauges {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
        gap: var(--wa-space-m);
      }
      .gauge .value {
        font-size: var(--wa-font-size-xl);
        font-weight: var(--wa-font-weight-semibold);
      }
      .gauge .label {
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
      }
    `,
  ];

  connectedCallback() {
    super.connectedCallback();
    this.load();
    this.unsubscribe = subscribe(this.tenant, (e) => {
      if (e.type === 'metrics' && e.id === this.instance) {
        window.clearTimeout(this.timer);
        this.timer = window.setTimeout(() => this.load(), 1000);
      }
    });
  }

  disconnectedCallback() {
    this.unsubscribe?.();
    window.clearTimeout(this.timer);
    super.disconnectedCallback();
  }

  private async load() {
    try {
      this.data = await get<Metrics>(`api/t/${enc(this.tenant)}/i/${enc(this.instance)}/metrics?range=${this.range}`);
      this.error = null;
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    }
  }

  private series(key: string): SeriesView | undefined {
    return this.data?.metrics.series.find((s) => s.key === key);
  }

  /** Bar columns from series; derive maps a bucket's values to the shown ones. */
  private columns(keys: string[], derive?: (v: Record<string, number>) => Record<string, number>): BarColumn[] {
    const all = keys.map((k) => this.series(k));
    const points = all[0]?.points ?? [];
    return points.map((p, i) => {
      let values: Record<string, number> = {};
      keys.forEach((k, j) => (values[k] = all[j]?.points[i]?.v ?? 0));
      if (derive) values = derive(values);
      return { label: time(p.t), title: dateTime(p.t), values };
    });
  }

  private chart(title: string, series: BarSeries[], columns: BarColumn[], format: (v: number) => string = compact) {
    const empty = columns.every((c) => Object.values(c.values).every((v) => !v));
    return html`<wa-card>
      <h2>${title}</h2>
      ${empty
        ? html`<div class="empty">Nothing in this period.</div>`
        : html`<dcd-bar-chart .series=${series} .columns=${columns} .format=${format}></dcd-bar-chart>`}
    </wa-card>`;
  }

  private latest(key: string): number | null {
    const points = this.series(key)?.points ?? [];
    for (let i = points.length - 1; i >= 0; i--) if (points[i].v != null) return points[i].v;
    return null;
  }

  render() {
    const m = this.data?.metrics;
    return html`<div class="stack">
      <div class="header">
        <div class="muted small">
          ${m?.version ? html`doco-cd ${m.version}` : nothing}
          ${m?.startTime ? html` · started ${dateTime(m.startTime)}` : nothing}
          ${m?.lastScrape ? html` · scraped <wa-relative-time date=${m.lastScrape} sync></wa-relative-time>` : nothing}
        </div>
        <wa-radio-group size="s" orientation="horizontal" value=${this.range}
          @change=${(e: Event) => {
            this.range = (e.target as any).value;
            this.load();
          }}>
          <wa-radio appearance="button" value="1h">1 h</wa-radio>
          <wa-radio appearance="button" value="6h">6 h</wa-radio>
          <wa-radio appearance="button" value="24h">24 h</wa-radio>
        </wa-radio-group>
      </div>
      ${this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : nothing}
      ${!m
        ? html`<wa-spinner></wa-spinner>`
        : !m.lastScrape
          ? html`<wa-callout variant="neutral">No metrics yet. The dashboard keeps them in memory from its own start on.</wa-callout>`
          : html`
              <div class="gauges">
                ${this.gauge('Active deployments', num(this.latest('DEPLOYMENTS_ACTIVE')))}
                ${this.gauge('Queued deployments', num(this.latest('DEPLOYMENTS_QUEUED')))}
                ${this.gauge('Git mirror size', bytes(this.latest('MIRROR_BYTES')))}
                ${this.latest('SERVICE_DESIRED') != null
                  ? this.gauge('Swarm tasks running', `${num(this.latest('SERVICE_RUNNING'))} / ${num(this.latest('SERVICE_DESIRED'))}`)
                  : nothing}
              </div>
              <div class="charts">
                ${this.chart(
                  'Deployments',
                  [
                    { key: 'ok', label: 'Succeeded', color: 'var(--dcd-series)' },
                    { key: 'failed', label: 'Failed', color: 'var(--dcd-critical)' },
                  ],
                  this.columns(['DEPLOYMENTS', 'DEPLOYMENT_ERRORS'], (v) => ({
                    ok: Math.max(0, v.DEPLOYMENTS - v.DEPLOYMENT_ERRORS),
                    failed: v.DEPLOYMENT_ERRORS,
                  })),
                )}
                ${this.chart(
                  'Average deployment time',
                  [{ key: 'avg', label: 'Average', color: 'var(--dcd-series)' }],
                  this.columns(['DEPLOYMENT_SECONDS', 'DEPLOYMENT_COUNT'], (v) => ({
                    avg: v.DEPLOYMENT_COUNT ? v.DEPLOYMENT_SECONDS / v.DEPLOYMENT_COUNT : 0,
                  })),
                  (v) => duration(v * 1000),
                )}
                ${this.chart(
                  'Polls and webhooks',
                  [
                    { key: 'POLLS', label: 'Polls', color: 'var(--dcd-series)' },
                    { key: 'WEBHOOKS', label: 'Webhooks', color: 'var(--dcd-series-2)' },
                    { key: 'errors', label: 'Errors', color: 'var(--dcd-critical)' },
                  ],
                  this.columns(['POLLS', 'WEBHOOKS', 'POLL_ERRORS', 'WEBHOOK_ERRORS'], (v) => ({
                    POLLS: Math.max(0, v.POLLS - v.POLL_ERRORS),
                    WEBHOOKS: Math.max(0, v.WEBHOOKS - v.WEBHOOK_ERRORS),
                    errors: v.POLL_ERRORS + v.WEBHOOK_ERRORS,
                  })),
                )}
                ${this.chart(
                  'Scheduled job runs',
                  [
                    { key: 'ok', label: 'Succeeded', color: 'var(--dcd-series)' },
                    { key: 'failed', label: 'Failed', color: 'var(--dcd-critical)' },
                  ],
                  this.columns(['SCHEDULED_RUNS', 'SCHEDULED_RUN_ERRORS'], (v) => ({
                    ok: Math.max(0, v.SCHEDULED_RUNS - v.SCHEDULED_RUN_ERRORS),
                    failed: v.SCHEDULED_RUN_ERRORS,
                  })),
                )}
              </div>
              <wa-card>
                <h2>Per repository <span class="muted small">(since doco-cd started)</span></h2>
                ${m.repositories.length === 0
                  ? html`<div class="empty">No repository metrics yet.</div>`
                  : html`<div class="scroll"><table class="cards">
                      <thead><tr><th>Repository</th><th class="right">Deployments</th><th class="right">Failed</th>
                        <th class="right">Polls</th><th class="right">Poll errors</th><th class="right">Avg. time</th></tr></thead>
                      <tbody>${m.repositories.map(
                        (r) => html`<tr><td class="wrap full">${r.repository}</td>
                          <td class="right num inline" data-label="Deployments">${num(r.deployments)}</td>
                          <td class="right num inline" data-label="Failed">${num(r.errors)}</td>
                          <td class="right num inline" data-label="Polls">${num(r.polls)}</td>
                          <td class="right num inline" data-label="Poll errors">${num(r.pollErrors)}</td>
                          <td class="right num inline" data-label="Avg. time">${r.avgDeploymentSeconds != null ? duration(r.avgDeploymentSeconds * 1000) : '–'}</td></tr>`,
                      )}</tbody>
                    </table></div>`}
              </wa-card>
            `}
    </div>`;
  }

  private gauge(label: string, value: string) {
    return html`<wa-card class="gauge"><div class="label">${label}</div><div class="value num">${value}</div></wa-card>`;
  }
}

customElements.define('dcd-metrics-panel', MetricsPanel);
