// Deployment runs, newest first.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import type { RunRow } from '../api';
import { TRIGGER_LABEL, between, dateTime, sha } from '../format';

export class RunTable extends LitElement {
  static properties = {
    rows: { attribute: false },
    tenant: {},
    showInstance: { type: Boolean, attribute: 'show-instance' },
    limit: { type: Number },
    compact: { type: Boolean },
  };

  declare rows: RunRow[];
  declare tenant: string;
  declare showInstance: boolean;
  declare limit: number;
  /** Leaves out trigger, revision and duration, for narrow places such as the overview. */
  declare compact: boolean;

  constructor() {
    super();
    this.rows = [];
    this.showInstance = true;
    this.limit = 0;
    this.compact = false;
  }

  static styles = [
    shared,
    css`
      .message {
        min-width: 16ch;
        max-width: 420px;
      }
    `,
  ];

  render() {
    const rows = this.limit ? this.rows.slice(0, this.limit) : this.rows;
    if (rows.length === 0) return html`<div class="empty">No runs. doco-cd keeps runs in memory, so they start over when it restarts.</div>`;
    return html`<div class="scroll"><table class="cards">
      <thead><tr>
        <th>Status</th>
        <th>Started</th>
        ${this.showInstance ? html`<th>Instance</th>` : nothing}
        ${this.compact ? nothing : html`<th>Trigger</th>`}
        <th>Repository</th>
        ${this.compact ? nothing : html`<th>Revision</th><th class="right">Duration</th>`}
        <th>Message</th>
      </tr></thead>
      <tbody>
        ${rows.map(
          (r) => html`<tr>
            <td><dcd-status kind="run" value=${r.run.status}></dcd-status></td>
            <td class="nowrap" title=${dateTime(r.run.created_at)}>
              <wa-relative-time date=${r.run.created_at} sync></wa-relative-time>
            </td>
            ${this.showInstance
              ? html`<td class="nowrap"><a href="t/${this.tenant}/i/${r.instance}">${r.instanceName}</a></td>`
              : nothing}
            ${this.compact ? nothing : html`<td class="nowrap">${trigger(r)}</td>`}
            <td class="wrap full">${r.run.repository ?? '–'}${r.run.target ? html` <span class="muted">(${r.run.target})</span>` : nothing}
              ${this.compact
                ? html`<div class="muted small">${trigger(r)}</div>`
                : r.run.deployments?.length
                  ? html`<div class="muted small">${r.run.deployments.map((d) => d.stack ?? d.context).join(', ')}</div>`
                  : nothing}</td>
            ${this.compact
              ? nothing
              : html`<td class="mono inline" data-label="Revision" title=${r.run.revision ?? ''}>${sha(r.run.revision)}</td>
                  <td class="right num nowrap inline" data-label="Duration">${between(r.run.started_at ?? r.run.created_at, r.run.finished_at)}</td>`}
            <td class="message wrap muted full">${r.run.message ?? ''}</td>
          </tr>`,
        )}
      </tbody>
    </table></div>`;
  }
}

function trigger(r: RunRow): string {
  return TRIGGER_LABEL[r.run.trigger] ?? r.run.trigger;
}

customElements.define('dcd-run-table', RunTable);
