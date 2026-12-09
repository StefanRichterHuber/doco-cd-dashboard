// The tenant's repositories: reachability, current revision, what each instance deployed, "Deploy now".
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import type { Can, RepoView, Repos } from '../api';
import { TRIGGER_LABEL, sha } from '../format';
import { compact, deploy } from './actions';

/** Styles of repoCard(). */
export const repoStyles = css`
      .repo-head {
        display: flex;
        justify-content: space-between;
        gap: var(--wa-space-m);
        flex-wrap: wrap;
        align-items: start;
      }
      .repo-head h2 {
        display: flex;
        gap: var(--wa-space-s);
        align-items: center;
      }
    `;

export class ReposPage extends LiveElement<Repos> {
  static styles = [shared, repoStyles];

  protected path() {
    return `api/t/${encodeURIComponent(this.tenant)}/repos`;
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    return html`<div class="stack">
      <h1>Repositories</h1>
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      ${d.repositories.length === 0
        ? html`<wa-callout variant="neutral">No repositories are configured for this tenant (dashboard.repositories).</wa-callout>`
        : d.repositories.map((r) => repoCard(r, d.can, this.tenant))}
    </div>`;
  }
}

/** A repository with its probe result and deploy targets; also used by the connections page. */
export function repoCard(r: RepoView, can: Can, tenant: string, withTargets = true) {
  const s = r.status;
  return html`<wa-card>
    <div class="repo-head">
      <div>
        <h2><wa-icon name="code-branch"></wa-icon> ${r.name}
          ${s.state === 'UP' && !s.checked
            ? html`<dcd-status variant="neutral" label="Not checked"></dcd-status>`
            : html`<dcd-status kind="state" value=${s.state}></dcd-status>`}</h2>
        <div class="muted small wrap">${r.url}${r.reference ? html` · ${r.reference}` : nothing}</div>
      </div>
      <div class="small">
        ${s.sha ? html`<span class="muted">${s.ref}</span> <span class="mono" title=${s.sha}>${sha(s.sha)}</span>` : nothing}
        ${s.state !== 'UP' || !s.checked ? html`<div class="muted wrap">${s.message ?? ''}</div>` : nothing}
        ${s.checkedAt ? html`<div class="muted">checked <wa-relative-time date=${s.checkedAt} sync></wa-relative-time>${s.latencyMs != null ? ` (${s.latencyMs} ms)` : ''}</div>` : nothing}
      </div>
    </div>
    ${withTargets
      ? r.targets.length === 0
        ? html`<div class="empty">No instance of this tenant deploys this repository.</div>`
        : html`<div class="scroll" style="margin-top: var(--wa-space-s)"><table class="cards">
            <thead><tr><th>Instance</th><th>Deployed revision</th><th>Last run</th><th>Sync window</th>
              ${can.operate ? html`<th class="right">Actions</th>` : nothing}</tr></thead>
            <tbody>
              ${r.targets.map(
                (t) => html`<tr>
                  <td class="full"><a href="t/${tenant}/i/${t.instance}">${t.instanceName}</a></td>
                  <td data-label="Deployed">${t.deployedRevisions.length
                    ? html`<span class="mono">${t.deployedRevisions.map(sha).join(', ')}</span>
                        ${t.drift === true
                          ? html` <dcd-status variant="warning" label="Behind ${sha(s.sha)}"></dcd-status>`
                          : t.drift === false ? html` <dcd-status variant="success" label="Current"></dcd-status>` : nothing}`
                    : html`<span class="muted">nothing deployed</span>`}</td>
                  <td data-label="Last run">${t.lastRun
                    ? html`<dcd-status kind="run" value=${t.lastRun.status}></dcd-status>
                        <wa-relative-time date=${t.lastRun.created_at} sync></wa-relative-time>
                        <span class="muted">(${TRIGGER_LABEL[t.lastRun.trigger] ?? t.lastRun.trigger})</span>`
                    : html`<span class="muted">none</span>`}</td>
                  <td data-label="Sync window">${t.blockingWindows?.length
                    ? html`<dcd-status variant="warning" label="Blocked: ${t.blockingWindows.join(', ')}"></dcd-status>`
                    : html`<span class="muted">open</span>`}</td>
                  ${can.operate
                    ? html`<td class="right full"><div class="actions">
                        <wa-button size="s" variant="brand" @click=${() => deploy(tenant, r.id, r.name, t.instance, t.instanceName)}>
                          <wa-icon slot="start" name="rocket"></wa-icon>Deploy now</wa-button>
                        ${can.admin
                          ? html`<wa-button size="s" appearance="plain" title="Compact Git mirror"
                              @click=${() => compact(tenant, t.instance, r.id, r.name)}>
                              <wa-icon name="box-archive" label="Compact Git mirror"></wa-icon></wa-button>`
                          : nothing}
                      </div></td>`
                    : nothing}
                </tr>`,
              )}
            </tbody>
          </table></div>`
      : nothing}
  </wa-card>`;
}

customElements.define('dcd-repos-page', ReposPage);
