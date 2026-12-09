// Metric charts from the instance's Prometheus connection: a project's containers and the metrics it declares
// (kind "project"), all containers of the instance by project (kind "instance"), or the Docker host with uptime and
// filesystems (kind "host"). Reloads once a minute. Charts whose series add up (stackable) can switch between lines
// and stacked areas, whose top is the sum of the series; they start as the server says (stacked), and a choice made
// here is kept per chart.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, get, type HostMetrics, type MetricChart, type MetricCharts } from '../api';
import { byUnit, bytes, duration, percent } from '../format';
import './line-chart';
import { store, stored } from './list-controls';

const RANGES: [string, string][] = [
  ['1h', '1 h'],
  ['6h', '6 h'],
  ['24h', '24 h'],
  ['7d', '7 d'],
];
const CONTAINER_CHARTS = ['cpu', 'memory', 'network'];
const RELOAD_MS = 60_000;
const SOURCE = {
  project: 'cAdvisor and the metrics the project declares',
  instance: "cAdvisor, the instance's Compose projects",
  host: 'node-exporter',
};

export class ResourcesPanel extends LitElement {
  static properties = {
    tenant: {},
    instance: {},
    project: {},
    context: {},
    kind: {},
    range: { state: true },
    charts: { state: true },
    host: { state: true },
    error: { state: true },
    stacked: { state: true },
  };

  declare tenant: string;
  declare instance: string;
  declare project: string;
  declare context: string;
  declare kind: 'project' | 'instance' | 'host';
  declare range: string;
  declare charts: MetricCharts | null;
  declare host: HostMetrics['now'] | null;
  declare error: string | null;
  /** The view chosen per chart (kind:id): true stacked areas, false lines; charts not in it start as the server says. */
  declare stacked: Record<string, boolean>;
  private timer?: number;

  constructor() {
    super();
    this.kind = 'project';
    this.range = '6h';
    this.charts = null;
    this.host = null;
    this.error = null;
    this.stacked = stored<Record<string, boolean>>('charts.stacked', {});
  }

  private setStacked(chart: MetricChart, on: boolean) {
    this.stacked = { ...this.stacked, [`${this.kind}:${chart.id}`]: on };
    store('charts.stacked', this.stacked);
  }

  static styles = [
    shared,
    css`
      .grid {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(min(420px, 100%), 1fr));
        gap: var(--wa-space-l) var(--wa-space-xl);
      }
      h3 {
        margin: 0 0 var(--wa-space-2xs);
        font-size: var(--wa-font-size-m);
      }
      .chart-head {
        display: flex;
        flex-wrap: wrap;
        justify-content: space-between;
        align-items: center;
        gap: var(--wa-space-s);
      }
      .chart-head wa-radio-group {
        margin-bottom: var(--wa-space-2xs);
      }
      .query {
        white-space: pre-wrap;
        word-break: break-all;
      }
      wa-details::part(header) {
        padding: var(--wa-space-2xs) 0;
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
      }
      .facts {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-xl);
        align-items: flex-start;
      }
      .facts > .scroll {
        max-width: 100%;
      }
      @media (max-width: 800px) {
        .facts > .scroll {
          flex: 1 1 100%;
        }
      }
    `,
  ];

  connectedCallback() {
    super.connectedCallback();
    this.load();
    this.timer = window.setInterval(() => this.load(), RELOAD_MS);
  }

  disconnectedCallback() {
    window.clearInterval(this.timer);
    super.disconnectedCallback();
  }

  private url(): string {
    const base = `api/t/${enc(this.tenant)}/i/${enc(this.instance)}`;
    if (this.kind === 'host') return `${base}/host-metrics?range=${this.range}`;
    if (this.kind === 'instance') return `${base}/container-metrics?range=${this.range}`;
    return `${base}/projects/${enc(this.project)}/metrics?range=${this.range}&context=${enc(this.context)}`;
  }

  private async load() {
    try {
      if (this.kind === 'host') {
        const h = await get<HostMetrics>(this.url());
        this.charts = h.metrics;
        this.host = h.now;
      } else {
        this.charts = await get<MetricCharts>(this.url());
      }
      this.error = null;
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    }
  }

  /** Whether none of the standard charts (not the declared ones) has data. */
  private standardEmpty(c: MetricCharts): boolean {
    const standard = c.charts.filter((x) => !x.id.startsWith('custom-'));
    return standard.length > 0 && standard.every((x) => x.series.length === 0 && !x.error);
  }

  render() {
    const c = this.charts;
    return html`<div class="stack">
      <div class="header">
        <div class="muted small">${SOURCE[this.kind]}, via Prometheus</div>
        <wa-radio-group size="s" orientation="horizontal" value=${this.range}
          @change=${(e: Event) => {
            this.range = (e.target as HTMLInputElement).value;
            this.load();
          }}>
          ${RANGES.map(([v, label]) => html`<wa-radio appearance="button" value=${v}>${label}</wa-radio>`)}
        </wa-radio-group>
      </div>
      ${this.error ? html`<wa-callout variant="danger" size="s">${this.error}</wa-callout>` : nothing}
      ${!c && !this.error ? html`<wa-spinner></wa-spinner>` : nothing}
      ${this.kind === 'host' && this.host ? this.renderHost(this.host) : nothing}
      ${c && this.standardEmpty(c)
        ? html`<wa-callout variant="neutral" size="s">
            ${this.kind === 'host'
              ? html`Prometheus has no node-exporter series with this instance's labels. Scrape node-exporter on this
                  host and give its job the labels of <span class="mono">prometheus.labels</span> (docs/metrics.md).`
              : this.kind === 'instance'
                ? html`Prometheus has no container series with this instance's labels. The dashboard reads cAdvisor's,
                    with the Compose project and service as labels (docs/metrics.md).`
                : html`Prometheus has no container series of this project. The dashboard reads cAdvisor's, with the
                  Compose project and service as labels (docs/metrics.md).`}
          </wa-callout>`
        : nothing}
      ${c
        ? html`<div class="grid">
            ${c.charts
              .filter((x) => !(this.standardEmpty(c) && CONTAINER_CHARTS.includes(x.id) && this.kind === 'project'))
              .filter((x) => !(this.standardEmpty(c) && this.kind !== 'project'))
              .map((x) => this.renderChart(x, c.columns))}
          </div>`
        : nothing}
    </div>`;
  }

  private renderChart(chart: MetricChart, columns: string[]) {
    const format = byUnit(chart.unit);
    const queries = chart.queries.map((q) => html`<div class="mono small query">${q}</div>`);
    const stackable = !!chart.stackable && chart.series.length > 1 && !chart.error;
    const stacked = stackable && (this.stacked[`${this.kind}:${chart.id}`] ?? chart.stacked);
    return html`<section>
      <div class="chart-head">
        <h3>${chart.title}</h3>
        ${stackable
          ? html`<wa-radio-group size="s" orientation="horizontal" value=${stacked ? 'stacked' : 'lines'}
              @change=${(e: Event) => this.setStacked(chart, (e.target as HTMLInputElement).value === 'stacked')}>
              <wa-radio appearance="button" value="lines" title="One line per series">Lines</wa-radio>
              <wa-radio appearance="button" value="stacked" title="Stacked areas: the top is the sum of all series">Stacked</wa-radio>
            </wa-radio-group>`
          : nothing}
      </div>
      ${chart.error
        ? html`<wa-callout variant="warning" size="s">${chart.error}</wa-callout>`
        : chart.series.length === 0
          ? html`<div class="empty">No data in this period.</div>`
          : html`<dcd-line-chart .columns=${columns} .series=${chart.series} .format=${format}
              ?binary=${chart.unit === 'bytes' || chart.unit === 'bytes/s'} ?stacked=${stacked}
              >${queries}</dcd-line-chart>`}
      ${chart.note ? html`<div class="muted small">${chart.note}</div>` : nothing}
      ${chart.series.length === 0 && chart.queries.length
        ? html`<wa-details summary="Query" appearance="plain">${queries}</wa-details>`
        : nothing}
    </section>`;
  }


  private renderHost(h: HostMetrics['now']) {
    return html`<div class="facts">
      ${h.error ? html`<wa-callout variant="warning" size="s">${h.error}</wa-callout>` : nothing}
      ${h.uptime != null
        ? html`<div><div class="muted small">Up for</div><strong>${duration(h.uptime * 1000)}</strong></div>`
        : nothing}
      ${h.filesystems.length
        ? html`<div class="scroll"><table class="cards">
            <thead><tr><th>Filesystem</th><th>Device</th><th class="right">Size</th><th class="right">Free</th><th class="right">Used</th></tr></thead>
            <tbody>
              ${h.filesystems.map((f) => {
                const used = f.size && f.avail != null ? 1 - f.avail / f.size : null;
                return html`<tr>
                  <td class="mono full">${f.mountpoint}</td>
                  <td class="mono small full">${f.device ?? ''} ${f.fstype ? html`<span class="muted">${f.fstype}</span>` : nothing}</td>
                  <td class="right num inline" data-label="Size">${bytes(f.size)}</td>
                  <td class="right num inline" data-label="Free">${bytes(f.avail)}</td>
                  <td class="right num inline" data-label="Used">${percent(used)}${used != null && used >= 0.9
                    ? html` <dcd-status variant="danger" label="almost full"></dcd-status>`
                    : nothing}</td>
                </tr>`;
              })}
            </tbody>
          </table></div>`
        : nothing}
    </div>`;
  }
}

customElements.define('dcd-resources-panel', ResourcesPanel);
