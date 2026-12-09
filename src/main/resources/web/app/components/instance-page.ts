// One instance: connection, then tabs for projects, stacks, jobs, sync windows, runs, doco-cd's metrics, the
// containers by project and the host.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import { get, type InstanceView, type Resources } from '../api';
import type { LiveEvent } from '../live';
import { compact as compactMirrors } from './actions';
import { alertsVariant } from './alerts-list';

export class InstancePage extends LiveElement<InstanceView> {
  static properties = { instance: {}, tab: { state: true }, resources: { state: true } };

  declare instance: string;
  declare tab: string;
  /** Current CPU and memory per project (Prometheus), reloaded once a minute; null until known. */
  declare resources: Resources | null;
  private resourcesTimer?: number;

  constructor() {
    super();
    this.tab = new URLSearchParams(window.location.search).get('tab') ?? 'projects';
    this.resources = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this.loadResources();
    this.resourcesTimer = window.setInterval(() => this.loadResources(), 60_000);
  }

  disconnectedCallback() {
    window.clearInterval(this.resourcesTimer);
    super.disconnectedCallback();
  }

  private async loadResources() {
    try {
      this.resources = await get<Resources>(`${this.path()}/resources`);
    } catch {
      this.resources = null; // the table simply shows no usage columns
    }
  }

  static styles = [
    shared,
    css`
      /* phones: the tabs wrap onto a second line instead of scrolling sideways */
      @media (max-width: 600px) {
        wa-tab-group::part(tabs) {
          flex-wrap: wrap;
          min-width: 0;
        }
        wa-tab::part(base) {
          padding: 0.6em 0.8em;
        }
      }
      .meta {
        display: flex;
        gap: var(--wa-space-l);
        flex-wrap: wrap;
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
        margin-bottom: var(--wa-space-m);
      }
      wa-tab-panel::part(base) {
        padding: var(--wa-space-m) 0 0;
      }
    `,
  ];

  protected path() {
    return `api/t/${encodeURIComponent(this.tenant)}/i/${encodeURIComponent(this.instance)}`;
  }

  protected relevant(e: LiveEvent) {
    return e.type === 'instance' && e.id === this.instance;
  }

  private showTab(e: CustomEvent<{ name: string }>) {
    this.tab = e.detail.name;
    const url = new URL(window.location.href);
    url.searchParams.set('tab', this.tab);
    history.replaceState(null, '', url);
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    const i = d.instance;
    const c = i.connection;
    const runs = (d.runs.data ?? []).map((run) => ({ instance: i.id, instanceName: i.name, run }));
    return html`
      <h1>
        <wa-icon name="server"></wa-icon> ${i.name}
        <dcd-status kind="state" value=${c.state}></dcd-status>
        ${this.loading ? html`<wa-spinner></wa-spinner>` : nothing}
      </h1>
      <div class="meta">
        <span>${i.url}</span>
        ${c.version ? html`<span>doco-cd ${c.version}</span>` : nothing}
        ${c.checkedAt ? html`<span>checked <wa-relative-time date=${c.checkedAt} sync></wa-relative-time></span>` : nothing}
        ${c.latencyMs != null ? html`<span>${c.latencyMs} ms</span>` : nothing}
      </div>
      ${c.state !== 'UP' && c.message ? html`<wa-callout variant=${c.state === 'DOWN' ? 'danger' : 'warning'}>${c.message}</wa-callout>` : nothing}
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      ${d.alerts.error ? html`<wa-callout variant="warning">Alerts unknown: ${d.alerts.error}</wa-callout>` : nothing}
      ${d.alerts.host.length
        ? html`<wa-callout variant=${alertsVariant(d.alerts.host)}>
            <wa-icon slot="icon" name="bell"></wa-icon>
            <strong>${d.alerts.host.length} ${d.alerts.host.length === 1 ? 'alert' : 'alerts'} of the host</strong>
            <dcd-alerts show-project .alerts=${d.alerts.host} style="margin-top: var(--wa-space-s)"></dcd-alerts>
          </wa-callout>`
        : nothing}
      <wa-tab-group active=${this.tab} @wa-tab-show=${this.showTab}>
        <wa-tab slot="nav" panel="projects">Projects${count(d.projects.data)}</wa-tab>
        ${i.swarm ? html`<wa-tab slot="nav" panel="stacks">Stacks</wa-tab>` : nothing}
        <wa-tab slot="nav" panel="jobs">Jobs${count(d.jobs.data)}</wa-tab>
        <wa-tab slot="nav" panel="windows">Sync windows</wa-tab>
        <wa-tab slot="nav" panel="runs">Runs${count(d.runs.data)}</wa-tab>
        ${i.metrics ? html`<wa-tab slot="nav" panel="metrics">Metrics</wa-tab>` : nothing}
        ${i.containerMetrics ? html`<wa-tab slot="nav" panel="containers">Containers</wa-tab>` : nothing}
        ${i.hostMetrics ? html`<wa-tab slot="nav" panel="host">Host</wa-tab>` : nothing}

        <wa-tab-panel name="projects">
          <dcd-section-error .section=${d.projects}></dcd-section-error>
          <dcd-projects-table .projects=${d.projects.data ?? []} .alerts=${d.alerts.projects}
            .signals=${d.signals} .resources=${this.resources}
            .can=${d.can} tenant=${this.tenant} instance=${i.id}></dcd-projects-table>
        </wa-tab-panel>
        ${i.swarm
          ? html`<wa-tab-panel name="stacks">
              <dcd-section-error .section=${d.stacks}></dcd-section-error>
              <dcd-stacks-table .services=${d.stacks.data ?? []} .can=${d.can} tenant=${this.tenant} instance=${i.id}></dcd-stacks-table>
            </wa-tab-panel>`
          : nothing}
        <wa-tab-panel name="jobs">
          <dcd-section-error .section=${d.jobs}></dcd-section-error>
          <dcd-jobs-table .jobs=${d.jobs.data ?? []} .can=${d.can} tenant=${this.tenant} instance=${i.id}></dcd-jobs-table>
        </wa-tab-panel>
        <wa-tab-panel name="windows">
          <dcd-section-error .section=${d.syncWindows}></dcd-section-error>
          <dcd-sync-windows .windows=${d.syncWindows.data?.windows ?? []}></dcd-sync-windows>
        </wa-tab-panel>
        <wa-tab-panel name="runs">
          <dcd-section-error .section=${d.runs}></dcd-section-error>
          ${d.can.admin
            ? html`<div class="toolbar"><wa-button size="s" @click=${() => compactMirrors(this.tenant, i.id)}>
                <wa-icon slot="start" name="box-archive"></wa-icon>Compact Git mirrors…</wa-button></div>`
            : nothing}
          <dcd-run-table .rows=${runs} tenant=${this.tenant} .showInstance=${false}></dcd-run-table>
        </wa-tab-panel>
        ${i.metrics
          ? html`<wa-tab-panel name="metrics">
              ${this.tab === 'metrics' ? html`<dcd-metrics-panel tenant=${this.tenant} instance=${i.id}></dcd-metrics-panel>` : nothing}
            </wa-tab-panel>`
          : nothing}
        ${i.containerMetrics
          ? html`<wa-tab-panel name="containers">
              ${this.tab === 'containers'
                ? html`<dcd-resources-panel kind="instance" tenant=${this.tenant} instance=${i.id}></dcd-resources-panel>`
                : nothing}
            </wa-tab-panel>`
          : nothing}
        ${i.hostMetrics
          ? html`<wa-tab-panel name="host">
              ${this.tab === 'host'
                ? html`<dcd-resources-panel kind="host" tenant=${this.tenant} instance=${i.id}></dcd-resources-panel>`
                : nothing}
            </wa-tab-panel>`
          : nothing}
      </wa-tab-group>
    `;
  }
}

customElements.define('dcd-instance-page', InstancePage);

/** " (n)" for a tab label; nothing when the section could not be loaded, so a failure never reads as "0". */
function count(data: unknown[] | null | undefined): string {
  return data == null ? '' : ` (${data.length})`;
}
