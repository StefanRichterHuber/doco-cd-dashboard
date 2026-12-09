// Swarm stacks of an instance: services with replicas and update state, grouped by stack.
import { LitElement, html, nothing } from 'lit';
import { shared } from './shared';
import type { Can, StackService } from '../api';
import { deleteStack, scaleService, stackAction } from './actions';

export class StacksTable extends LitElement {
  static properties = { services: { attribute: false }, can: { attribute: false }, tenant: {}, instance: {}, detail: { type: Boolean } };

  declare services: StackService[];
  declare can: Can;
  declare tenant: string;
  declare instance: string;
  /** On the stack page: no links to it, no stack header actions. */
  declare detail: boolean;

  constructor() {
    super();
    this.services = [];
    this.detail = false;
  }

  static styles = [shared];

  render() {
    const stacks = new Map<string, StackService[]>();
    for (const s of this.services) stacks.set(s.stack, [...(stacks.get(s.stack) ?? []), s]);
    if (stacks.size === 0) return html`<div class="empty">No Swarm stacks.</div>`;
    return html`<div class="stack">
      ${[...stacks.entries()].map(
        ([stack, services]) => html`<div>
          <div class="header">
            ${this.detail ? html`<h2>Services</h2>` : html`<h2><a href="t/${this.tenant}/i/${this.instance}/stacks/${encodeURIComponent(stack)}">${stack}</a></h2>`}
            ${this.can.operate
              ? html`<div class="actions">
                  <wa-button size="s" @click=${() => stackAction(this.tenant, this.instance, stack, 'restart')}>
                    <wa-icon slot="start" name="rotate-right"></wa-icon>Restart stack</wa-button>
                  ${this.can.admin
                    ? html`<wa-button size="s" variant="danger" appearance="outlined" @click=${() => deleteStack(this.tenant, this.instance, stack)}>
                        <wa-icon slot="start" name="trash"></wa-icon>Remove…</wa-button>`
                    : nothing}
                </div>`
              : nothing}
          </div>
          <div class="scroll"><table class="cards">
            <thead><tr><th>Service</th><th>Image</th><th>Mode</th><th class="right">Tasks</th><th>Update</th>
              ${this.can.operate ? html`<th class="right">Actions</th>` : nothing}</tr></thead>
            <tbody>
              ${services.map((s) => {
                const desired = s.desiredTasks ?? s.replicas;
                const healthy = s.runningTasks == null || desired == null || s.runningTasks >= desired;
                return html`<tr>
                  <td class="grow lead">${s.name}</td>
                  <td class="wrap mono" data-label="Image">${s.image ?? '–'}</td>
                  <td class="inline" data-label="Mode">${s.mode}</td>
                  <td class="right lead">${s.runningTasks != null
                    ? html`<dcd-status variant=${healthy ? 'success' : 'warning'} label="${s.runningTasks} / ${desired ?? '?'}"></dcd-status>`
                    : html`<span class="num">${s.replicas ?? '–'}</span>`}</td>
                  <td class="inline" data-label="Update">${s.updateState ? html`<span title=${s.updateMessage ?? ''}>${s.updateState}</span>` : html`<span class="muted">–</span>`}</td>
                  ${this.can.operate
                    ? html`<td class="right lead"><div class="actions">
                        ${s.mode === 'replicated'
                          ? html`<wa-button size="s" appearance="plain" title="Scale"
                              @click=${() => scaleService(this.tenant, this.instance, stack, s.name, s.replicas ?? 1)}>
                              <wa-icon name="arrows-up-down" label="Scale"></wa-icon></wa-button>`
                          : nothing}
                        ${s.mode?.endsWith('job')
                          ? html`<wa-button size="s" appearance="plain" title="Run job"
                              @click=${() => stackAction(this.tenant, this.instance, stack, 'run', s.name)}>
                              <wa-icon name="play" label="Run job"></wa-icon></wa-button>`
                          : html`<wa-button size="s" appearance="plain" title="Restart service"
                              @click=${() => stackAction(this.tenant, this.instance, stack, 'restart', s.name)}>
                              <wa-icon name="rotate-right" label="Restart service"></wa-icon></wa-button>`}
                      </div></td>`
                    : nothing}
                </tr>`;
              })}
            </tbody>
          </table></div>
        </div>`,
      )}
    </div>`;
  }
}

customElements.define('dcd-stacks-table', StacksTable);
