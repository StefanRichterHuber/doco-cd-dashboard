// One Compose project: source, containers with state, labels and networks, actions and recent runs.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { containerBadge, projectBadge, shared } from './shared';
import { enc, query, type Annotation, type Container, type ProjectView } from '../api';
import type { LiveEvent } from '../live';
import { dateTime, sha } from '../format';
import { deleteProject, projectAction } from './actions';
import { alertsBadge } from './alerts-list';
import { openIssueDialog } from './issue-dialog';

export class ProjectPage extends LiveElement<ProjectView> {
  static properties = { instance: {}, project: {}, context: {} };

  declare instance: string;
  declare project: string;
  declare context: string;

  static styles = [
    shared,
    css`
      dl {
        display: grid;
        grid-template-columns: max-content 1fr;
        gap: var(--wa-space-2xs) var(--wa-space-l);
        margin: 0;
        font-size: var(--wa-font-size-s);
      }
      dt {
        color: var(--wa-color-text-quiet);
      }
      dd {
        margin: 0;
        overflow-wrap: anywhere;
      }
      .labels {
        font-size: var(--wa-font-size-xs);
      }
      .labels td {
        padding: 2px var(--wa-space-s);
      }
      tr.has-annotations > td {
        border-bottom: none;
      }
      tr.annotations > td {
        padding-top: 0;
      }
    `,
  ];

  protected path() {
    return `api/t/${enc(this.tenant)}/i/${enc(this.instance)}/projects/${enc(this.project)}${query({ context: this.context })}`;
  }

  protected relevant(e: LiveEvent) {
    return e.type === 'instance' && e.id === this.instance;
  }

  private async act(action: string) {
    const p = this.data!.project;
    const result =
      action === 'delete'
        ? await deleteProject(this.tenant, this.instance, p.name, p.context)
        : await projectAction(this.tenant, this.instance, p.name, p.context, action);
    if (result) {
      if (action === 'delete') window.location.href = `t/${this.tenant}/i/${this.instance}`;
      else this.reload();
    }
  }

  /** The container's annotations derived from a label, for the label table. */
  private fromLabel(c: Container, label: string): Annotation[] {
    return (c.annotations ?? []).filter((a) => a.labels?.includes(label));
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    const p = d.project;
    return html`<div class="stack">
      <h1>
        <wa-icon name="cubes"></wa-icon> ${p.name}
        <span title=${p.status ? `docker compose: ${p.status}` : ''}>
          <dcd-status variant=${projectBadge(p).variant} label=${projectBadge(p).label}></dcd-status></span>
        ${alertsBadge(d.alerts.alerts)}
        ${this.loading ? html`<wa-spinner></wa-spinner>` : nothing}
      </h1>
      ${d.error ? html`<wa-callout variant="warning">${d.error}</wa-callout>` : nothing}
      ${this.error ? html`<wa-callout variant="warning">Could not refresh: ${this.error}</wa-callout>` : nothing}
      ${d.can.operate
        ? html`<div class="toolbar">
            <wa-button size="s" @click=${() => this.act('start')}><wa-icon slot="start" name="play"></wa-icon>Start</wa-button>
            <wa-button size="s" @click=${() => this.act('stop')}><wa-icon slot="start" name="stop"></wa-icon>Stop</wa-button>
            <wa-button size="s" @click=${() => this.act('restart')}><wa-icon slot="start" name="rotate-right"></wa-icon>Restart</wa-button>
            <wa-button size="s" @click=${() => this.act('recreate')}><wa-icon slot="start" name="rotate"></wa-icon>Recreate</wa-button>
            ${d.can.admin
              ? html`<wa-button size="s" variant="danger" appearance="outlined" @click=${() => this.act('delete')}>
                  <wa-icon slot="start" name="trash"></wa-icon>Remove…</wa-button>`
              : nothing}
          </div>`
        : nothing}
      <wa-card>
        <h2>Source</h2>
        <dl style="margin-top: var(--wa-space-s)">
          <dt>Instance</dt><dd><a href="t/${this.tenant}/i/${d.instance.id}">${d.instance.name}</a> (context ${p.context})</dd>
          <dt>Repository</dt><dd>${p.repository ?? html`<span class="muted">not deployed by doco-cd</span>`}</dd>
          ${p.reference ? html`<dt>Reference</dt><dd>${p.reference}</dd>` : nothing}
          ${p.revision ? html`<dt>Deployed revision</dt><dd class="mono">${p.revision}</dd>` : nothing}
          ${p.annotations?.length
            ? html`<dt>Links</dt><dd><dcd-annotations .annotations=${p.annotations}></dcd-annotations></dd>`
            : nothing}
          ${p.deployedAt ? html`<dt>Deployed</dt><dd>${dateTime(p.deployedAt)}</dd>` : nothing}
          ${p.configFiles ? html`<dt>Compose files</dt><dd class="mono">${p.configFiles}</dd>` : nothing}
        </dl>
      </wa-card>
      ${d.alerts.alerts.length || d.alerts.error
        ? html`<wa-card>
            <h2>Alerts</h2>
            ${d.alerts.error ? html`<wa-callout variant="warning" size="s">${d.alerts.error}</wa-callout>` : nothing}
            <dcd-alerts .alerts=${d.alerts.alerts}
              .onReport=${d.issues && d.can.operate
                ? (a: { name: string; service?: string }) =>
                    openIssueDialog(
                      { tenant: this.tenant, instance: this.instance, project: p.name, context: p.context },
                      { type: 'alert', alert: a.name, service: a.service },
                    )
                : undefined}></dcd-alerts>
          </wa-card>`
        : nothing}
      ${d.metrics.containers || d.metrics.custom.length
        ? html`<wa-card>
            <h2>Metrics</h2>
            <dcd-resources-panel kind="project" tenant=${this.tenant} instance=${this.instance} project=${p.name}
              context=${p.context}></dcd-resources-panel>
          </wa-card>`
        : nothing}
      <wa-card>
        <h2>Containers</h2>
        ${p.containers.length === 0
          ? html`<div class="empty">No containers.</div>`
          : html`<div class="scroll"><table>
              <thead><tr><th>Service</th><th>State</th><th>Image</th><th>Status</th><th>Networks</th></tr></thead>
              <tbody>
                ${p.containers.map(
                  (c) => html`<tr class=${c.annotations?.length ? 'has-annotations' : ''}>
                    <td><strong>${c.service ?? c.name}</strong>${c.job ? html` <span class="muted small">scheduled job</span>` : nothing}<div class="muted small">${c.name}</div></td>
                    <td><dcd-status variant=${containerBadge(c).variant} label=${containerBadge(c).label}></dcd-status>
                      ${c.state === 'exited' && c.exitCode != null ? html`<div class="muted small">exit code ${c.exitCode}</div>` : nothing}</td>
                    <td class="mono wrap">${c.image ?? '–'}</td>
                    <td class="small">${c.status ?? ''}</td>
                    <td class="small">${(c.networks ?? []).join(', ') || '–'}</td>
                  </tr>
                  ${c.annotations?.length
                    ? html`<tr class="annotations"><td colspan="5">
                        <dcd-annotations .annotations=${c.annotations}></dcd-annotations></td></tr>`
                    : nothing}
                  ${c.labels && Object.keys(c.labels).length
                    ? html`<tr><td colspan="5">
                        <wa-details summary="Labels (${Object.keys(c.labels).length})" appearance="plain">
                          <table class="labels"><tbody>
                            ${Object.entries(c.labels).map(
                              ([k, v]) => html`<tr><td class="mono">${k}</td><td class="mono wrap">${v}</td>
                                <td>${this.fromLabel(c, k).length
                                  ? html`<dcd-annotations compact .annotations=${this.fromLabel(c, k)}></dcd-annotations>`
                                  : nothing}</td></tr>`,
                            )}
                          </tbody></table>
                        </wa-details>
                      </td></tr>`
                    : nothing}`,
                )}
              </tbody>
            </table></div>`}
      </wa-card>
      ${d.logs
        ? html`<wa-card>
            <h2>Logs</h2>
            <dcd-logs-panel tenant=${this.tenant} instance=${this.instance} project=${p.name} context=${p.context}
              ?can-report=${d.issues && d.can.operate}
              .services=${[...new Set(p.containers.map((c) => c.service).filter((s): s is string => !!s))]}></dcd-logs-panel>
          </wa-card>`
        : nothing}
      ${d.issues
        ? html`<wa-card>
            <h2>Issues</h2>
            <dcd-issues tenant=${this.tenant} instance=${this.instance} project=${p.name} context=${p.context}
              ?can-create=${d.can.operate && d.logs}></dcd-issues>
          </wa-card>`
        : nothing}
      <wa-card>
        <h2>Runs of ${p.repository ?? 'this project'}</h2>
        <dcd-run-table .rows=${d.runs} tenant=${this.tenant} .showInstance=${false}></dcd-run-table>
      </wa-card>
      ${p.revision ? html`<div class="muted small">Deployed revision ${sha(p.revision)}.</div>` : nothing}
    </div>`;
  }
}

customElements.define('dcd-project-page', ProjectPage);
