// Firing and pending alerts from the instance's Prometheus: a list, and a badge that counts them.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import type { Alert } from '../api';
import { dateTime } from '../format';

/** danger when any alert fires, warning when all are pending. */
export function alertsVariant(alerts: Alert[]): string {
  return alerts.some((a) => a.state === 'firing') ? 'danger' : 'warning';
}

/** "2 alerts" with the alerts in its tooltip; nothing without alerts. */
export function alertsBadge(alerts: Alert[] | undefined) {
  if (!alerts?.length) return nothing;
  const title = alerts
    .map((a) => `${a.state === 'firing' ? 'Firing' : 'Pending'}: ${a.name}${a.service ? ` (${a.service})` : ''}${a.summary ? ` – ${a.summary}` : ''}`)
    .join('\n');
  return html`<wa-badge class="alerts" variant=${alertsVariant(alerts)} appearance="filled" title=${title}>
    <wa-icon name="bell"></wa-icon> ${alerts.length} ${alerts.length === 1 ? 'alert' : 'alerts'}</wa-badge>`;
}

export class AlertsList extends LitElement {
  static properties = {
    alerts: { attribute: false },
    showProject: { type: Boolean, attribute: 'show-project' },
    onReport: { attribute: false },
  };

  declare alerts: Alert[];
  declare showProject: boolean;
  /** When set, each alert gets "Create issue…", which calls it. */
  declare onReport?: (alert: Alert) => void;

  constructor() {
    super();
    this.alerts = [];
    this.showProject = false;
  }

  static styles = [
    shared,
    css`
      ul {
        list-style: none;
        margin: 0;
        padding: 0;
        display: grid;
        gap: var(--wa-space-s);
      }
      li {
        display: grid;
        grid-template-columns: auto 1fr auto;
        gap: 0 var(--wa-space-s);
        align-items: baseline;
      }
      .head {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-xs) var(--wa-space-s);
        align-items: baseline;
      }
      .name {
        font-weight: var(--wa-font-weight-semibold);
      }
      .text {
        grid-column: 2;
        font-size: var(--wa-font-size-s);
      }
      .firing {
        color: var(--wa-color-danger-fill-loud);
      }
      .pending {
        color: var(--wa-color-warning-fill-loud);
      }
    `,
  ];

  render() {
    if (!this.alerts.length) return html`<div class="empty">No alerts.</div>`;
    return html`<ul>
      ${this.alerts.map(
        (a) => html`<li>
          <wa-icon class=${a.state} name=${a.state === 'firing' ? 'circle-exclamation' : 'clock'}
            label=${a.state}></wa-icon>
          <div class="head">
            <span class="name">${a.name}</span>
            <dcd-status variant=${a.state === 'firing' ? 'danger' : 'warning'} label=${a.state}></dcd-status>
            ${a.severity ? html`<span class="muted small">${a.severity}</span>` : nothing}
            ${this.showProject && a.project ? html`<span class="small">project ${a.project}</span>` : nothing}
            ${a.service ? html`<span class="small">service <span class="mono">${a.service}</span></span>` : nothing}
            ${a.activeAt
              ? html`<span class="muted small" title=${dateTime(a.activeAt)}>since
                  <wa-relative-time date=${a.activeAt} sync></wa-relative-time></span>`
              : nothing}
          </div>
          ${this.onReport
            ? html`<wa-button size="s" appearance="plain" @click=${() => this.onReport!(a)}
                title="Open an issue about this alert in the project's repository">
                <wa-icon slot="start" name="plus"></wa-icon>Create issue…</wa-button>`
            : html`<span></span>`}
          ${a.summary ? html`<div class="text">${a.summary}</div>` : nothing}
          ${a.description ? html`<div class="text muted">${a.description}</div>` : nothing}
        </li>`,
      )}
    </ul>`;
  }
}

customElements.define('dcd-alerts', AlertsList);
