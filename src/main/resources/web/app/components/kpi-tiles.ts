// Headline numbers of a tenant.
import { LitElement, css, html } from 'lit';
import { shared } from './shared';
import type { Kpis } from '../api';
import { num, percent } from '../format';

interface Tile {
  label: string;
  value: string;
  detail: string;
  tip: string;
}

export class KpiTiles extends LitElement {
  static properties = { kpis: { attribute: false } };

  declare kpis: Kpis | null;

  constructor() {
    super();
    this.kpis = null;
  }

  static styles = [
    shared,
    css`
      .tiles {
        display: grid;
        grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
        gap: var(--wa-space-m);
      }
      .label {
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
      }
      .value {
        font-size: var(--wa-font-size-2xl);
        font-weight: var(--wa-font-weight-semibold);
        line-height: 1.2;
        margin: var(--wa-space-2xs) 0;
      }
      .detail {
        font-size: var(--wa-font-size-xs);
        color: var(--wa-color-text-quiet);
      }
    `,
  ];

  private tiles(k: Kpis): Tile[] {
    const attention = k.signalsCritical + k.signalsWarning;
    return [
      {
        label: 'Needs attention',
        value: num(attention),
        detail: attention ? `${k.signalsCritical} critical · ${k.signalsWarning} warnings` : 'all fine',
        tip: 'Critical and warning signals: services down or unhealthy, firing alerts, errors in the logs, failed deploys and jobs (info not counted)',
      },
      {
        label: 'Instances up',
        value: `${k.instancesUp} / ${k.instances}`,
        detail: k.instancesUp === k.instances ? 'all reachable' : `${k.instances - k.instancesUp} need attention`,
        tip: 'doco-cd instances whose health and API answer',
      },
      {
        label: 'Projects healthy',
        value: `${k.projectsHealthy} / ${k.projects}`,
        detail: 'Compose projects',
        tip: 'Compose projects whose services all run; scheduled jobs count unless their last run failed',
      },
      {
        label: 'Runs (24 h)',
        value: num(k.runs24h),
        detail: `${k.succeeded24h} succeeded · ${k.failed24h} failed`,
        tip: 'Deployment runs started in the last 24 hours (doco-cd keeps runs in memory only)',
      },
      {
        label: 'Success rate (24 h)',
        value: percent(k.successRate),
        detail: k.runningNow ? `${k.runningNow} running now` : 'nothing running',
        tip: 'Succeeded runs of the finished runs (skipped ones not counted)',
      },
      {
        label: 'Failing jobs',
        value: num(k.jobsFailing),
        detail: k.jobsFailing ? 'see below' : 'all fine',
        tip: 'Scheduled jobs whose last run failed or whose schedule is invalid',
      },
    ];
  }

  render() {
    if (!this.kpis) return html``;
    return html`<div class="tiles">
      ${this.tiles(this.kpis).map(
        (t) => html`<wa-card title=${t.tip}>
          <div class="label">${t.label}</div>
          <div class="value num">${t.value}</div>
          <div class="detail">${t.detail}</div>
        </wa-card>`,
      )}
    </div>`;
  }
}

customElements.define('dcd-kpi-tiles', KpiTiles);
