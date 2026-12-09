// Tenant overview: KPIs, instance cards, recent runs, failing jobs and active sync windows.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import type { Overview, RunRow } from '../api';
import { dateTime } from '../format';

export class OverviewPage extends LiveElement<Overview> {
  static styles = [
    shared,
    css`
      .two {
        display: grid;
        grid-template-columns: minmax(0, 2fr) minmax(400px, 1fr);
        gap: var(--wa-space-m);
      }
      @media (max-width: 1100px) {
        .two {
          grid-template-columns: minmax(0, 1fr); /* not 1fr: a wide table must scroll, not widen the page */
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
    return html`<div class="stack">
      <h1>${d.tenant.name}</h1>
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      <dcd-kpi-tiles .kpis=${d.kpis}></dcd-kpi-tiles>
      <div class="grid">
        ${d.instances.map((i) => html`<dcd-instance-card .instance=${i} tenant=${this.tenant}></dcd-instance-card>`)}
      </div>
      <div class="two">
        <wa-card>
          <div class="header">
            <h2>Recent runs</h2>
            <a class="small" href="t/${this.tenant}/runs">All runs</a>
          </div>
          <dcd-run-table .rows=${d.runs} tenant=${this.tenant} compact></dcd-run-table>
        </wa-card>
        <div class="stack">
          <wa-card>
            <div class="header"><h2>Activity</h2><span class="muted small">runs by weekday and hour</span></div>
            <dcd-activity-heatmap .data=${heatmap(d.runs)}
              zone=${Intl.DateTimeFormat().resolvedOptions().timeZone}></dcd-activity-heatmap>
          </wa-card>
          <wa-card>
            <h2>Failing jobs</h2>
            ${d.failingJobs.length === 0
              ? html`<div class="empty">No failing scheduled jobs.</div>`
              : html`<ul>
                  ${d.failingJobs.map(
                    (j) => html`<li>
                      <dcd-status variant="danger" label="Failing"></dcd-status>
                      <strong>${j.job.name}</strong>
                      <span class="muted">on <a href="t/${this.tenant}/i/${j.instance}">${j.instanceName}</a></span>
                      <div class="muted wrap">${j.job.schedule_error || j.job.last_run?.message || 'last run failed'}</div>
                    </li>`,
                  )}
                </ul>`}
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
      </div>
    </div>`;
  }
}

/** Runs per weekday (Monday first) and hour, in the browser's time zone. */
export function heatmap(rows: RunRow[]): number[][] {
  const data = Array.from({ length: 7 }, () => Array(24).fill(0));
  for (const r of rows) {
    const d = new Date(r.run.created_at);
    data[(d.getDay() + 6) % 7][d.getHours()]++;
  }
  return data;
}

customElements.define('dcd-overview', OverviewPage);
