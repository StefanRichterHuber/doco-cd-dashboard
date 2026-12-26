// One Compose project: source, containers with state, labels and networks, actions and recent runs.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { containerBadge, containerHealthy, projectBadge, shared } from './shared';
import {
  applyShow, compareBy, labelChoices, labelSelect, labelTest, nextSort, offeredLabels, showSelect, sortHeader, sortSelect, store,
  stored, type ShowOption, type Sort,
} from './list-controls';
import { enc, query, type Annotation, type Container, type ProjectView, type Signal } from '../api';
import type { LiveEvent } from '../live';
import { dateTime, sha } from '../format';
import { deleteProject, projectAction } from './actions';
import { alertsBadge } from './alerts-list';
import { SEVERITY_VARIANT, worst } from './attention-list';
import { openIssueDialog } from './issue-dialog';

export class ProjectPage extends LiveElement<ProjectView> {
  static properties = { instance: {}, project: {}, context: {}, sort: { state: true }, show: { state: true },
    labels: { state: true } };

  declare instance: string;
  declare project: string;
  declare context: string;
  declare sort: Sort;
  /** Values of the chosen CONTAINER_SHOW options. */
  declare show: string[];
  /** The chosen Labels options (list-controls labelSelect). */
  declare labels: string[];

  constructor() {
    super();
    this.sort = stored<Sort>('containers.sort', { key: 'service', desc: false });
    this.show = stored<string[]>('containers.show', []);
    this.labels = stored<string[]>('containers.labels', []);
  }

  private setSort(key: string) {
    this.sortBy(nextSort(this.sort, key));
  }

  private sortBy(sort: Sort) {
    this.sort = sort;
    store('containers.sort', sort);
  }

  private setShow(values: string[]) {
    this.show = values;
    store('containers.show', values);
  }

  private setLabels(values: string[]) {
    this.labels = values;
    store('containers.labels', values);
  }

  /** The containers that pass the Show and Labels options, in the chosen order. */
  private containers(all: Container[]): Container[] {
    const labelled = labelTest(offeredLabels(labelChoices(all.map((c) => [c.labels])), this.labels));
    const name = (c: Container) => c.service ?? c.name;
    const tie = (a: Container, b: Container) => name(a).localeCompare(name(b)) || a.name.localeCompare(b.name);
    const value: Record<string, (c: Container) => string | number | null | undefined> = {
      service: name,
      // failing first, then what runs as intended; within each by the state text
      state: (c) => `${containerHealthy(c) ? 1 : 0}${containerBadge(c).label}`,
      image: (c) => c.image,
    };
    return applyShow(all, CONTAINER_SHOW, this.show).filter((c) => labelled(c.labels))
      .sort(compareBy(value[this.sort.key] ?? value.service, this.sort.desc, tie));
  }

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
      /* long label names (com.docker.compose...) must not widen the table */
      .labels td.mono {
        overflow-wrap: anywhere;
      }
      tr.has-annotations > td {
        border-bottom: none;
      }
      tr.annotations > td {
        padding-top: 0;
      }
      /* phones: the source facts in one column */
      @media (max-width: 600px) {
        dl {
          grid-template-columns: minmax(0, 1fr);
          gap: 0;
        }
        dd {
          margin-bottom: var(--wa-space-xs);
        }
      }
      /* narrow screens: each container a block instead of a wide table row (table.cards, shared.ts) */
      @media (max-width: 800px) {
        /* a container spans several rows (annotations, labels): one line between containers, not between rows */
        table.cards.containers > tbody > tr {
          padding: 0;
          border-bottom: none;
        }
        table.cards.containers > tbody > tr.container:not(:first-child) {
          border-top: var(--wa-border-width-s) solid var(--wa-color-surface-border);
          margin-top: var(--wa-space-xs);
          padding-top: var(--wa-space-xs);
        }
        .labels td {
          padding-inline: 0 var(--wa-space-xs);
        }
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

  /** What needs attention in the project; alerts have their own card below. */
  private attention(signals: Signal[] | undefined) {
    const shown = (signals ?? []).filter((x) => x.provider !== 'alerts');
    if (!shown.length) return nothing;
    const s = worst(shown);
    return html`<wa-callout variant=${SEVERITY_VARIANT[s]}>
      <wa-icon slot="icon" name=${s === 'info' ? 'circle-info' : 'triangle-exclamation'}></wa-icon>
      <strong>Needs attention</strong>
      <dcd-attention flat .signals=${shown}></dcd-attention>
    </wa-callout>`;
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
      ${this.attention(d.signals)}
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
          : this.renderContainers(p.containers)}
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

  private renderContainers(all: Container[]) {
    const rows = this.containers(all);
    const th = (label: string, key: string) => sortHeader(label, key, this.sort, (k) => this.setSort(k));
    return html`<div class="toolbar">
        ${showSelect(CONTAINER_SHOW, this.show, (v) => this.setShow(v))}
        ${labelSelect(labelChoices(all.map((c) => [c.labels])), this.labels, (v) => this.setLabels(v))}
        ${sortSelect([['service', 'Service'], ['state', 'State'], ['image', 'Image']], this.sort, (s) => this.sortBy(s))}
        <span class="muted small">${rows.length === all.length ? all.length : `${rows.length} of ${all.length}`}
          ${all.length === 1 ? 'container' : 'containers'}</span>
      </div>
      ${rows.length === 0
        ? html`<div class="empty">No container matches the filter.</div>`
        : html`<div class="scroll"><table class="cards containers">
              <thead><tr>${th('Service', 'service')}${th('State', 'state')}${th('Image', 'image')}<th>Status</th><th>Networks</th></tr></thead>
              <tbody>
                ${rows.map(
                  (c) => html`<tr class="container ${c.annotations?.length ? 'has-annotations' : ''}">
                    <td class="grow"><strong>${c.service ?? c.name}</strong>${c.job ? html` <span class="muted small">scheduled job</span>` : nothing}<div class="muted small">${c.name}</div></td>
                    <td><dcd-status variant=${containerBadge(c).variant} label=${containerBadge(c).label}></dcd-status>
                      ${c.state === 'exited' && c.exitCode != null ? html`<div class="muted small">exit code ${c.exitCode}</div>` : nothing}
                      ${c.retired ? html`<div class="muted small">${c.retired}</div>` : nothing}</td>
                    <td class="mono wrap" data-label="Image">${c.image ?? '–'}</td>
                    <td class="small" data-label="Status">${c.status ?? ''}</td>
                    <td class="small" data-label="Networks">${(c.networks ?? []).join(', ') || '–'}</td>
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
            </table></div>`}`;
  }
}

const CONTAINER_SHOW: ShowOption<Container>[] = [
  { value: 'healthy', label: 'Healthy', group: 'health', test: containerHealthy },
  { value: 'unhealthy', label: 'Unhealthy', group: 'health', test: (c) => !containerHealthy(c) },
  { value: 'services', label: 'Services', group: 'kind', test: (c) => !c.job },
  { value: 'jobs', label: 'Scheduled jobs', group: 'kind', test: (c) => c.job },
];

customElements.define('dcd-project-page', ProjectPage);
