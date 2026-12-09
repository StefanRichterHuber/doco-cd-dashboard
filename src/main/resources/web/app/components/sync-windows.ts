// Sync windows of an instance: active ones first, then when the others start next.
import { LitElement, html, nothing } from 'lit';
import { shared } from './shared';
import type { SyncWindow } from '../api';
import { dateTime } from '../format';

export class SyncWindows extends LitElement {
  static properties = { windows: { attribute: false } };

  declare windows: SyncWindow[];

  constructor() {
    super();
    this.windows = [];
  }

  static styles = [shared];

  render() {
    if (this.windows.length === 0)
      return html`<div class="empty">No sync windows: deployments are allowed at any time.</div>`;
    const sorted = [...this.windows].sort((a, b) => Number(!!b.active) - Number(!!a.active) || (a.next_start ?? '').localeCompare(b.next_start ?? ''));
    return html`<div class="scroll"><table class="cards">
      <thead><tr><th>Window</th><th>Kind</th><th>Schedule</th><th>State</th><th>Applies to</th></tr></thead>
      <tbody>
        ${sorted.map(
          (w) => html`<tr>
            <td class="grow lead"><strong>${w.name}</strong>${w.manual_sync ? html`<div class="muted small">manual deploys allowed</div>` : nothing}</td>
            <td class="inline" data-label="Kind">${w.kind === 'deny' ? 'Deny' : w.kind === 'allow' ? 'Allow' : (w.kind ?? '–')}</td>
            <td class="mono" data-label="Schedule">${w.schedule ?? '–'}<div class="muted small">${w.duration ?? ''} ${w.timezone ?? ''}</div></td>
            <td class="lead">${w.active
              ? html`<dcd-status variant=${w.kind === 'deny' ? 'warning' : 'success'} label="Active"></dcd-status>
                  <div class="muted small">until ${dateTime(w.active_until)}</div>`
              : html`<dcd-status variant="neutral" label="Inactive"></dcd-status>
                  ${w.next_start ? html`<div class="muted small">next ${dateTime(w.next_start)}</div>` : nothing}`}</td>
            <td class="small wrap full">
              ${list('Repositories', w.repositories)}${list('Deployments', w.deployments)}${list('Contexts', w.contexts)}
              ${!w.repositories?.length && !w.deployments?.length && !w.contexts?.length ? html`<span class="muted">everything</span>` : nothing}
            </td>
          </tr>`,
        )}
      </tbody>
    </table></div>`;
  }
}

function list(label: string, values: string[] | undefined) {
  return values?.length ? html`<div><span class="muted">${label}:</span> ${values.join(', ')}</div>` : nothing;
}

customElements.define('dcd-sync-windows', SyncWindows);
