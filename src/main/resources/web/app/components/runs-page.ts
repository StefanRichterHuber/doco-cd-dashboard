// All runs of the tenant's instances, with filters.
import { html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import type { Runs } from '../api';
import { STATUS_LABEL, TRIGGER_LABEL } from '../format';
import { heatmap } from './overview-page';

export class RunsPage extends LiveElement<Runs> {
  static properties = {
    instance: { state: true },
    status: { state: true },
    trigger: { state: true },
    repository: { state: true },
  };

  declare instance: string;
  declare status: string;
  declare trigger: string;
  declare repository: string;

  constructor() {
    super();
    this.instance = '';
    this.status = '';
    this.trigger = '';
    this.repository = '';
  }

  static styles = [shared];

  protected path() {
    return `api/t/${encodeURIComponent(this.tenant)}/runs`;
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    const rows = d.runs.filter(
      (r) =>
        (!this.instance || r.instance === this.instance) &&
        (!this.status || r.run.status === this.status) &&
        (!this.trigger || r.run.trigger === this.trigger) &&
        (!this.repository || r.run.repository === this.repository),
    );
    const select = (label: string, value: string, set: (v: string) => void, options: [string, string][]) =>
      html`<wa-select size="s" label=${label} value=${value} with-clear placeholder="All"
        @change=${(e: Event) => set((e.target as any).value ?? '')}>
        ${options.map(([v, l]) => html`<wa-option value=${v}>${l}</wa-option>`)}
      </wa-select>`;
    return html`<div class="stack">
      <h1>Runs</h1>
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      <wa-card>
        <div class="toolbar">
          ${select('Instance', this.instance, (v) => (this.instance = v), d.instances.map((i) => [i.id, i.name]))}
          ${select('Status', this.status, (v) => (this.status = v), Object.entries(STATUS_LABEL))}
          ${select('Trigger', this.trigger, (v) => (this.trigger = v), Object.entries(TRIGGER_LABEL))}
          ${select('Repository', this.repository, (v) => (this.repository = v), d.repositories.map((r) => [r, r]))}
          <span class="muted small">${rows.length} of ${d.runs.length} runs</span>
        </div>
        <dcd-run-table .rows=${rows} tenant=${this.tenant}></dcd-run-table>
      </wa-card>
      <wa-card>
        <div class="header"><h2>Activity</h2><span class="muted small">filtered runs by weekday and hour</span></div>
        <dcd-activity-heatmap .data=${heatmap(rows.map((r) => r.run.created_at))} zone=${Intl.DateTimeFormat().resolvedOptions().timeZone}></dcd-activity-heatmap>
      </wa-card>
    </div>`;
  }
}

customElements.define('dcd-runs-page', RunsPage);
