// Compose projects of an instance with their state, source and actions.
import { LitElement, css, html, nothing } from 'lit';
import { projectBadge, projectHealthy, shared } from './shared';
import type { Alert, Annotation, Can, LinkAnnotation, Project, Resources, Signal } from '../api';
import {
  applyShow, compareBy, labelChoices, labelSelect, labelTest, nextSort, offeredLabels, showSelect, sortHeader, sortSelect, store,
  stored, type ShowOption, type Sort,
} from './list-controls';
import { alertsBadge } from './alerts-list';
import { signalsBadge } from './attention-list';
import { bytes, percent, sha } from '../format';
import { deleteProject, projectAction } from './actions';

export class ProjectsTable extends LitElement {
  static properties = {
    projects: { attribute: false },
    alerts: { attribute: false },
    signals: { attribute: false },
    resources: { attribute: false },
    can: { attribute: false },
    tenant: {},
    instance: {},
    filter: { state: true },
    sort: { state: true },
    show: { state: true },
    labels: { state: true },
  };

  declare projects: Project[];
  /** Alerts per project name. */
  declare alerts: Record<string, Alert[]>;
  /** The instance's signals (what needs attention); those of alerts are left out, alerts have their own badge. */
  declare signals: Signal[];
  /** Current CPU and memory per project of one context (from Prometheus); no columns when null or empty. */
  declare resources: Resources | null;
  declare can: Can;
  declare tenant: string;
  declare instance: string;
  declare filter: string;
  declare sort: Sort;
  /** Values of the chosen SHOW options. */
  declare show: string[];
  /** The chosen Labels options (list-controls labelSelect). */
  declare labels: string[];

  constructor() {
    super();
    this.projects = [];
    this.alerts = {};
    this.signals = [];
    this.resources = null;
    this.filter = '';
    this.sort = stored<Sort>('projects.sort', { key: 'name', desc: false });
    this.show = stored<string[]>('projects.show', []);
    this.labels = stored<string[]>('projects.labels', []);
  }

  private setSort(key: string) {
    this.sortBy(nextSort(this.sort, key));
  }

  private sortBy(sort: Sort) {
    this.sort = sort;
    store('projects.sort', sort);
  }

  private setShow(values: string[]) {
    this.show = values;
    store('projects.show', values);
  }

  private setLabels(values: string[]) {
    this.labels = values;
    store('projects.labels', values);
  }

  /** CPU and memory of a project now; undefined for projects of another context or without series. */
  private usageOf(p: Project) {
    return this.resources?.context === p.context ? this.resources.projects[p.name] : undefined;
  }

  private sorted(rows: Project[]): Project[] {
    const tie = (a: Project, b: Project) => a.name.localeCompare(b.name) || a.context.localeCompare(b.context);
    const value: Record<string, (p: Project) => string | number | null | undefined> = {
      name: (p) => p.name,
      status: (p) => STATE_ORDER[p.state] ?? STATE_ORDER.UNKNOWN,
      repository: (p) => p.repository,
      revision: (p) => p.revision,
      containers: (p) => p.containers.length,
      cpu: (p) => this.usageOf(p)?.cpu,
      memory: (p) => this.usageOf(p)?.memory,
    };
    return [...rows].sort(compareBy(value[this.sort.key] ?? value.name, this.sort.desc, tie));
  }

  static styles = [
    shared,
    css`
      .name a {
        font-weight: var(--wa-font-weight-semibold);
      }
    `,
  ];

  /** CPU and memory cells of a project; empty for projects of another context or without series. */
  private usage(p: Project) {
    const u = this.usageOf(p);
    return html`<td class="right num inline" data-label="CPU">${u?.cpu != null ? percent(u.cpu) : ''}</td>
      <td class="right num inline" data-label="Memory">${u?.memory != null ? bytes(u.memory) : ''}</td>`;
  }

  /** " · CPU 34 % · Memory 270 MB": the sum over the rows shown, when Prometheus has their containers. */
  private totals(rows: Project[]) {
    const r = this.resources;
    const usages = rows.filter((p) => p.context === r?.context).map((p) => r!.projects[p.name]).filter((u) => u);
    const sum = (k: 'cpu' | 'memory') =>
      usages.some((u) => u[k] != null) ? usages.reduce((a, u) => a + (u[k] ?? 0), 0) : null;
    const cpu = sum('cpu');
    const memory = sum('memory');
    if (cpu == null && memory == null) return nothing;
    return html` · <span title="All containers of these projects now; CPU 100 % = one core"
      >${[cpu != null ? `CPU ${percent(cpu)}` : '', memory != null ? `Memory ${bytes(memory)}` : '']
        .filter((x) => x)
        .join(' · ')}</span>`;
  }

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

  private signalsOf(p: Project): Signal[] {
    return this.signals.filter((x) => !x.stack && x.provider !== 'alerts' && x.project === p.name
      && x.context === p.context);
  }

  render() {
    const multiContext = new Set(this.projects.map((p) => p.context)).size > 1;
    const usage = this.resources != null && Object.keys(this.resources.projects).length > 0;
    const f = this.filter.toLowerCase();
    const matching = this.projects.filter(
      (p) => !f || p.name.toLowerCase().includes(f) || (p.repository ?? '').toLowerCase().includes(f),
    );
    const choices = labelChoices(this.projects.map((p) => p.containers.map((c) => c.labels)));
    const labelled = labelTest(offeredLabels(choices, this.labels));
    // a project matches when one of its containers carries all chosen labels
    const rows = this.sorted(applyShow(matching, SHOW, this.show)
      .filter((p) => p.containers.some((c) => labelled(c.labels))));
    const narrowed = rows.length !== this.projects.length;
    const th = (label: string, key: string, cls = '', title = '') =>
      sortHeader(label, key, this.sort, (k) => this.setSort(k), cls, title);
    return html`
      <div class="toolbar">
        <wa-input size="s" placeholder="Filter by name or repository" with-clear
          @input=${(e: Event) => (this.filter = (e.target as any).value ?? '')}>
          <wa-icon slot="start" name="magnifying-glass"></wa-icon>
        </wa-input>
        ${showSelect(SHOW, this.show, (v) => this.setShow(v))}
        ${labelSelect(choices, this.labels, (v) => this.setLabels(v))}
        ${sortSelect([
          ['name', 'Project'], ['status', 'Status'], ['repository', 'Repository'], ['revision', 'Revision'],
          ['containers', 'Containers'], ...(usage ? [['cpu', 'CPU'], ['memory', 'Memory']] as [string, string][] : []),
        ], this.sort, (s) => this.sortBy(s))}
        <span class="muted small">${narrowed ? `${rows.length} of ${this.projects.length}` : rows.length}
          ${this.projects.length === 1 ? 'project' : 'projects'}${this.totals(rows)}</span>
      </div>
      ${rows.length === 0
        ? html`<div class="empty">${narrowed ? 'No project matches the filter.' : 'No Compose projects.'}</div>`
        : html`<div class="scroll"><table class="cards">
            <thead><tr>
              ${th('Project', 'name')}
              ${th('Status', 'status', '', 'Sorted worst first: stopped, degraded, unknown, running, idle, retired')}
              ${multiContext ? html`<th>Context</th>` : nothing}
              ${th('Repository', 'repository')}
              ${th('Revision', 'revision')}
              <th>Links</th>
              ${th('Containers', 'containers', 'right')}
              ${usage ? html`${th('CPU', 'cpu', 'right', 'CPU now, 100 % = one core')}${th('Memory', 'memory', 'right')}` : nothing}
              ${this.can.operate ? html`<th class="right">Actions</th>` : nothing}
            </tr></thead>
            <tbody>
              ${rows.map((p) => {
                const href = `t/${this.tenant}/i/${this.instance}/projects/${encodeURIComponent(p.name)}?context=${encodeURIComponent(p.context)}`;
                return html`<tr>
                  <td class="name grow lead"><a href=${href}>${p.name}</a>
                    ${p.deployment && p.deployment !== p.name ? html`<div class="muted small">${p.deployment}</div>` : nothing}</td>
                  <td class="lead" title=${p.status ? `docker compose: ${p.status}` : ''}><dcd-status variant=${projectBadge(p).variant} label=${projectBadge(p).label}></dcd-status>
                    ${alertsBadge(this.alerts[p.name])} ${signalsBadge(this.signalsOf(p))}</td>
                  ${multiContext ? html`<td data-label="Context">${p.context}</td>` : nothing}
                  <td class="wrap full">${this.repository(p)}
                    ${p.reference ? html`<div class="muted small">${p.reference}</div>` : nothing}</td>
                  <td class="mono inline" data-label="Revision" title=${p.revision ?? ''}>${this.revision(p)}</td>
                  <td class="full"><dcd-annotations compact max="3" .annotations=${this.summary(p)}></dcd-annotations></td>
                  <td class="right num inline" data-label="Containers">${p.containers.length}</td>
                  ${usage ? this.usage(p) : nothing}
                  ${this.can.operate
                    ? html`<td class="right lead">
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

/** Status order for sorting: ascending puts the projects that need attention first. */
const STATE_ORDER: Record<Project['state'], number> = {
  STOPPED: 0, DEGRADED: 1, UNKNOWN: 2, RUNNING: 3, IDLE: 4, RETIRED: 5,
};

const SHOW: ShowOption<Project>[] = [
  { value: 'managed', label: 'Deployed by doco-cd', group: 'source', test: (p) => !!p.repository },
  { value: 'unmanaged', label: 'Not deployed by doco-cd', group: 'source', test: (p) => !p.repository },
  { value: 'healthy', label: 'Healthy', group: 'health', test: projectHealthy },
  { value: 'unhealthy', label: 'Unhealthy', group: 'health', test: (p) => !projectHealthy(p) },
  { value: 'services', label: 'With services', group: 'kind', test: (p) => p.services + p.retired > 0 },
  { value: 'jobs', label: 'With scheduled jobs', group: 'kind', test: (p) => p.jobs > 0 },
];

customElements.define('dcd-projects-table', ProjectsTable);
