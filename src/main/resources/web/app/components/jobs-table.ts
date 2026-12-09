// Scheduled jobs of an instance (from cd.doco.job.* labels), with "run now".
import { LitElement, html, nothing } from 'lit';
import { shared } from './shared';
import type { Can, ScheduledJob } from '../api';
import { dateTime } from '../format';
import { runJob } from './actions';

export class JobsTable extends LitElement {
  static properties = { jobs: { attribute: false }, can: { attribute: false }, tenant: {}, instance: {} };

  declare jobs: ScheduledJob[];
  declare can: Can;
  declare tenant: string;
  declare instance: string;

  constructor() {
    super();
    this.jobs = [];
  }

  static styles = [shared];

  render() {
    if (this.jobs.length === 0)
      return html`<div class="empty">No scheduled jobs. Jobs are defined with cd.doco.job.* labels on services.</div>`;
    return html`<div class="scroll"><table class="cards">
      <thead><tr><th>Job</th><th>Stack</th><th>Schedule</th><th>Last run</th><th>Next run</th><th>State</th>
        ${this.can.operate ? html`<th class="right">Actions</th>` : nothing}</tr></thead>
      <tbody>
        ${this.jobs.map(
          (j) => html`<tr>
            <td class="grow lead"><strong>${j.name}</strong>${j.mode ? html`<div class="muted small">${j.mode}${j.execution_mode ? ` · ${j.execution_mode}` : ''}</div>` : nothing}</td>
            <td data-label="Stack">${j.stack ?? '–'}</td>
            <td class="mono" data-label="Schedule">${j.schedule ?? '–'}${j.timeout ? html`<div class="muted small">timeout ${j.timeout}</div>` : nothing}</td>
            <td data-label="Last run">${j.last_run
              ? html`<dcd-status kind="run" value=${j.last_run.status}></dcd-status>
                  <div class="muted small">${dateTime(j.last_run_at ?? j.last_run.created_at)}</div>`
              : j.last_run_at ? dateTime(j.last_run_at) : html`<span class="muted">never</span>`}</td>
            <td data-label="Next run">${j.next_run_at ? html`<wa-relative-time date=${j.next_run_at} sync></wa-relative-time>` : '–'}</td>
            <td class="lead">${j.schedule_error
              ? html`<dcd-status variant="danger" label="Invalid"></dcd-status><div class="muted small wrap">${j.schedule_error}</div>`
              : j.enabled === false
                ? html`<dcd-status variant="neutral" label="Disabled"></dcd-status>`
                : html`<dcd-status variant=${j.status === 'running' ? 'brand' : 'success'} label=${j.status ?? 'Scheduled'}></dcd-status>`}</td>
            ${this.can.operate
              ? html`<td class="right full"><wa-button size="s" ?disabled=${j.enabled === false}
                  @click=${() => runJob(this.tenant, this.instance, j.name, j.context, j.stack)}>
                  <wa-icon slot="start" name="play"></wa-icon>Run now</wa-button></td>`
              : nothing}
          </tr>`,
        )}
      </tbody>
    </table></div>`;
  }
}

customElements.define('dcd-jobs-table', JobsTable);
