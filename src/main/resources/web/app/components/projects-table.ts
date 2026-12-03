// Compose projects of an instance with their state, source and actions.
import { LitElement, css, html, nothing } from 'lit';
import { projectBadge, shared } from './shared';
import type { Alert, Annotation, Can, LinkAnnotation, Project } from '../api';
import { alertsBadge } from './alerts-list';
import { sha } from '../format';
import { deleteProject, projectAction } from './actions';

export class ProjectsTable extends LitElement {
  static properties = {
    projects: { attribute: false },
    alerts: { attribute: false },
    can: { attribute: false },
    tenant: {},
    instance: {},
    filter: { state: true },
  };

  declare projects: Project[];
  /** Alerts per project name. */
  declare alerts: Record<string, Alert[]>;
  declare can: Can;
  declare tenant: string;
  declare instance: string;
  declare filter: string;

  constructor() {
    super();
    this.projects = [];
    this.alerts = {};
    this.filter = '';
  }

  static styles = [
    shared,
    css`
      .name a {
        font-weight: var(--wa-font-weight-semibold);
      }
    `,
  ];

  /** The link a project-wide annotation derived from the given label, e.g. the repository's web page. */
  private link(p: Project, label: string, icon: string): LinkAnnotation | undefined {
    return p.annotations?.find(
      (a): a is LinkAnnotation => a.kind === 'link' && a.icon === icon && a.labels.includes(label),
    );
  }

  /** What the list shows of a project's annotations: those meant for a summary, without the source links. */
  private summary(p: Project): Annotation[] {
    const seen = new Set<string>();
    return p.containers
      .flatMap((c) => c.annotations ?? [])
      .filter((a) => a.summary)
      .filter((a) => {
        const key = a.kind === 'link' ? a.url : `${a.kind}|${(a as { text?: string }).text ?? ''}`;
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      });
  }

  private act(p: Project, action: string) {
    if (action === 'delete') deleteProject(this.tenant, this.instance, p.name, p.context);
    else projectAction(this.tenant, this.instance, p.name, p.context, action);
  }

  private repository(p: Project) {
    if (!p.repository) return html`<span class="muted">not deployed by doco-cd</span>`;
    const link = this.link(p, 'cd.doco.source.url', 'code-branch');
    return link
      ? html`<a href=${link.url} target="_blank" rel="noopener noreferrer" title=${link.url}>${p.repository}</a>`
      : p.repository;
  }

  private revision(p: Project) {
    const link = this.link(p, 'cd.doco.deployment.target.sha', 'code-commit');
    return link
      ? html`<a href=${link.url} target="_blank" rel="noopener noreferrer" title=${link.url}>${sha(p.revision)}</a>`
      : sha(p.revision);
  }

  render() {
    const multiContext = new Set(this.projects.map((p) => p.context)).size > 1;
    const f = this.filter.toLowerCase();
    const rows = this.projects.filter(
      (p) => !f || p.name.toLowerCase().includes(f) || (p.repository ?? '').toLowerCase().includes(f),
    );
    return html`
      <div class="toolbar">
        <wa-input size="s" placeholder="Filter by name or repository" with-clear
          @input=${(e: Event) => (this.filter = (e.target as any).value ?? '')}>
          <wa-icon slot="start" name="magnifying-glass"></wa-icon>
        </wa-input>
        <span class="muted small">${rows.length} projects</span>
      </div>
      ${rows.length === 0
        ? html`<div class="empty">No Compose projects.</div>`
        : html`<div class="scroll"><table>
            <thead><tr>
              <th>Project</th>
              <th>Status</th>
              ${multiContext ? html`<th>Context</th>` : nothing}
              <th>Repository</th>
              <th>Revision</th>
              <th>Links</th>
              <th class="right">Containers</th>
              ${this.can.operate ? html`<th class="right">Actions</th>` : nothing}
            </tr></thead>
            <tbody>
              ${rows.map((p) => {
                const href = `t/${this.tenant}/i/${this.instance}/projects/${encodeURIComponent(p.name)}?context=${encodeURIComponent(p.context)}`;
                return html`<tr>
                  <td class="name"><a href=${href}>${p.name}</a>
                    ${p.deployment && p.deployment !== p.name ? html`<div class="muted small">${p.deployment}</div>` : nothing}</td>
                  <td title=${p.status ? `docker compose: ${p.status}` : ''}><dcd-status variant=${projectBadge(p).variant} label=${projectBadge(p).label}></dcd-status>
                    ${alertsBadge(this.alerts[p.name])}</td>
                  ${multiContext ? html`<td>${p.context}</td>` : nothing}
                  <td class="wrap">${this.repository(p)}
                    ${p.reference ? html`<div class="muted small">${p.reference}</div>` : nothing}</td>
                  <td class="mono" title=${p.revision ?? ''}>${this.revision(p)}</td>
                  <td><dcd-annotations compact max="3" .annotations=${this.summary(p)}></dcd-annotations></td>
                  <td class="right num">${p.containers.length}</td>
                  ${this.can.operate
                    ? html`<td class="right">
                        <wa-dropdown placement="bottom-end" @wa-select=${(e: CustomEvent) => this.act(p, e.detail.item.value)}>
                          <wa-button slot="trigger" size="s" appearance="plain" title="Actions">
                            <wa-icon name="ellipsis-vertical" label="Actions"></wa-icon>
                          </wa-button>
                          <wa-dropdown-item value="start"><wa-icon slot="icon" name="play"></wa-icon>Start</wa-dropdown-item>
                          <wa-dropdown-item value="stop"><wa-icon slot="icon" name="stop"></wa-icon>Stop</wa-dropdown-item>
                          <wa-dropdown-item value="restart"><wa-icon slot="icon" name="rotate-right"></wa-icon>Restart</wa-dropdown-item>
                          <wa-dropdown-item value="recreate"><wa-icon slot="icon" name="rotate"></wa-icon>Recreate</wa-dropdown-item>
                          ${this.can.admin
                            ? html`<wa-divider></wa-divider>
                                <wa-dropdown-item value="delete" variant="danger"><wa-icon slot="icon" name="trash"></wa-icon>Remove…</wa-dropdown-item>`
                            : nothing}
                        </wa-dropdown>
                      </td>`
                    : nothing}
                </tr>`;
              })}
            </tbody>
          </table></div>`}
    `;
  }
}

customElements.define('dcd-projects-table', ProjectsTable);
