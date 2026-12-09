// How the dashboard reaches the tenant's doco-cd instances and Git repositories (admins).
import { html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import type { Connections } from '../api';
import { dateTime } from '../format';
import { repoCard, repoStyles } from './repos-page';

export class ConnectionsPage extends LiveElement<Connections> {
  static styles = [shared, repoStyles];

  protected path() {
    return `api/t/${encodeURIComponent(this.tenant)}/connections`;
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    return html`<div class="stack">
      <h1>Connections</h1>
      <p class="muted small">The same checks as the health endpoint /q/health/well, from the last background check.</p>
      <wa-card>
        <h2>doco-cd instances</h2>
        <div class="scroll"><table class="cards">
          <thead><tr><th>Instance</th><th>State</th><th>Version</th><th class="right">Latency</th><th>Last success</th><th>Metrics</th><th>Alerts</th><th>Details</th></tr></thead>
          <tbody>
            ${d.instances.map(
              (i) => html`<tr>
                <td class="grow lead"><a href="t/${this.tenant}/i/${i.id}">${i.name}</a><div class="muted small wrap">${i.url}</div></td>
                <td class="lead"><dcd-status kind="state" value=${i.connection.state}></dcd-status></td>
                <td class="inline" data-label="Version">${i.connection.version ?? '–'}</td>
                <td class="right num inline" data-label="Latency">${i.connection.latencyMs != null ? `${i.connection.latencyMs} ms` : '–'}</td>
                <td class="nowrap" data-label="Last success">${dateTime(i.connection.lastSuccess)}</td>
                <td data-label="Metrics">${i.connection.metricsUp == null
                  ? html`<span class="muted">not configured</span>`
                  : html`<dcd-status variant=${i.connection.metricsUp ? 'success' : 'danger'} label=${i.connection.metricsUp ? 'Up' : 'Down'}></dcd-status>
                      ${i.connection.metricsError ? html`<div class="muted small wrap">${i.connection.metricsError}</div>` : nothing}`}</td>
                <td data-label="Alerts">${!i.prometheus
                  ? html`<span class="muted">not configured</span>`
                  : html`${i.prometheus.up == null
                        ? html`<dcd-status variant="neutral" label="Not checked"></dcd-status>`
                        : html`<dcd-status variant=${i.prometheus.up ? 'success' : 'danger'} label=${i.prometheus.up ? 'Up' : 'Down'}></dcd-status>`}
                      <div class="muted small wrap">${i.prometheus.url}</div>
                      ${i.prometheus.error ? html`<div class="muted small wrap">${i.prometheus.error}</div>` : nothing}`}</td>
                <td class="small wrap full">${i.connection.state !== 'UP' ? i.connection.message : html`<span class="muted">healthy</span>`}</td>
              </tr>`,
            )}
          </tbody>
        </table></div>
      </wa-card>
      <h2>Git repositories</h2>
      ${d.repositories.length === 0
        ? html`<div class="empty">No repositories configured.</div>`
        : d.repositories.map((r) => repoCard(r, { operate: false, admin: false }, this.tenant, false))}
    </div>`;
  }
}

customElements.define('dcd-connections-page', ConnectionsPage);
