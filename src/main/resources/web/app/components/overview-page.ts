// Tenant overview: KPIs, what needs attention, instance cards, activity and active sync windows.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import type { Overview } from '../api';
import { dateTime } from '../format';

export class OverviewPage extends LiveElement<Overview> {
  static styles = [
    shared,
    css`
      .two {
        display: grid;
        grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
        gap: var(--wa-space-m);
        align-items: start;
      }
      @media (max-width: 1100px) {
        .two {
          grid-template-columns: minmax(0, 1fr);
        }
      }
      ul {
        list-style: none;
        margin: 0;
        padding: 0;
        display: flex;
        flex-direction: column;
        gap: var(--wa-space-s);
        font-size: var(--wa-font-size-s);
      }
    `,
  ];

  protected path() {
    return `api/t/${encodeURIComponent(this.tenant)}`;
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    const names = Object.fromEntries(d.instances.map((i) => [i.id, i.name]));
    return html`<div class="stack">
      <h1>${d.tenant.name}</h1>
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      <dcd-kpi-tiles .kpis=${d.kpis}></dcd-kpi-tiles>
      <wa-card>
        <div class="header">
          <h2>Needs attention</h2>
          <span class="muted small">unhealthy services, errors, alerts, failed deploys and jobs</span>
        </div>
        <dcd-attention .signals=${d.signals} .providers=${d.providers} .instanceNames=${names}
          tenant=${this.tenant}></dcd-attention>
      </wa-card>
      <div class="grid">
        ${d.instances.map((i) => html`<dcd-instance-card .instance=${i} tenant=${this.tenant}></dcd-instance-card>`)}
      </div>
      <div class="two">
        <wa-card>
          <div class="header">
            <h2>Activity</h2>
            <span class="muted small">runs by weekday and hour · <a href="t/${this.tenant}/runs">All runs</a></span>
          </div>
          <dcd-activity-heatmap .data=${heatmap(d.runTimes)}
            zone=${Intl.DateTimeFormat().resolvedOptions().timeZone}></dcd-activity-heatmap>
        </wa-card>
        <wa-card>
          <h2>Active sync windows</h2>
          ${d.activeWindows.length === 0
            ? html`<div class="empty">No sync window is active.</div>`
            : html`<ul>
                ${d.activeWindows.map(
                  (w) => html`<li>
                    <dcd-status variant=${w.window.kind === 'deny' ? 'warning' : 'success'}
                      label=${w.window.kind === 'deny' ? 'Deploys blocked' : 'Deploys allowed'}></dcd-status>
                    <strong>${w.window.name}</strong>
                    <span class="muted">on ${w.instanceName}, until ${dateTime(w.window.active_until)}</span>
                  </li>`,
                )}
              </ul>`}
        </wa-card>
      </div>
    </div>`;
  }
}

/** Runs per weekday (Monday first) and hour, in the browser's time zone, from their start times. */
export function heatmap(times: string[]): number[][] {
  const data = Array.from({ length: 7 }, () => Array(24).fill(0));
  for (const t of times) {
    const d = new Date(t);
    data[(d.getDay() + 6) % 7][d.getHours()]++;
  }
  return data;
}

customElements.define('dcd-overview', OverviewPage);
