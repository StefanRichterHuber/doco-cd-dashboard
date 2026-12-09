// What needs attention: the signals of the signal providers (unhealthy services, errors in the logs, alerts, failed
// deploys and jobs, checks projects declare), grouped by project, worst first. Also a badge that counts them.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { store, stored } from './list-controls';
import type { ProviderRow, Severity, Signal } from '../api';
import { dateTime } from '../format';

export const SEVERITY_VARIANT: Record<Severity, string> = { critical: 'danger', warning: 'warning', info: 'neutral' };
const SEVERITY_ICON: Record<Severity, string> = {
  critical: 'circle-exclamation',
  warning: 'triangle-exclamation',
  info: 'circle-info',
};
const SEVERITY_LABEL: Record<Severity, string> = { critical: 'Critical', warning: 'Warning', info: 'Info' };
const ORDER: Severity[] = ['critical', 'warning', 'info'];

/** What each provider looks at, for the source filter and tooltips. */
export const PROVIDER_LABEL: Record<string, string> = {
  connection: 'doco-cd connection',
  container: 'Containers',
  jobs: 'Scheduled jobs',
  alerts: 'Alerts',
  deploy: 'Deploys',
  logs: 'Logs',
  checks: 'Declared checks',
};

function providerLabel(id: string): string {
  return PROVIDER_LABEL[id] ?? id;
}

/** The worst severity of the signals. */
export function worst(signals: Signal[]): Severity {
  return ORDER.find((s) => signals.some((x) => x.severity === s)) ?? 'info';
}

/** "2 signals" with the signals in its tooltip; nothing without signals. */
export function signalsBadge(signals: Signal[] | undefined) {
  if (!signals?.length) return nothing;
  const title = signals
    .map((x) => `${SEVERITY_LABEL[x.severity]}: ${x.title}${x.service ? ` (${x.service})` : ''}${x.detail ? ` – ${x.detail}` : ''}`)
    .join('\n');
  const s = worst(signals);
  return html`<wa-badge class="signals" variant=${SEVERITY_VARIANT[s]} appearance=${s === 'info' ? 'outlined' : 'filled'}
    title=${title}><wa-icon name=${SEVERITY_ICON[s]}></wa-icon> ${signals.length}
    ${signals.length === 1 ? 'signal' : 'signals'}</wa-badge>`;
}

interface Group {
  key: string;
  instance: string;
  project?: string;
  context?: string;
  stack: boolean;
  signals: Signal[];
}

export class AttentionList extends LitElement {
  static properties = {
    signals: { attribute: false },
    providers: { attribute: false },
    instanceNames: { attribute: false },
    tenant: {},
    flat: { type: Boolean },
    shown: { state: true },
    source: { state: true },
  };

  declare signals: Signal[];
  /** Whether each provider could check each instance; those that could not are named. */
  declare providers: ProviderRow[];
  /** Instance id to its name. */
  declare instanceNames: Record<string, string>;
  declare tenant: string;
  /** One project's signals (project page): no grouping, no filters. */
  declare flat: boolean;
  declare shown: Severity[];
  declare source: string;

  constructor() {
    super();
    this.signals = [];
    this.providers = [];
    this.instanceNames = {};
    this.tenant = '';
    this.flat = false;
    this.shown = stored<Severity[]>('attention.shown', [...ORDER]);
    this.source = '';
  }

  static styles = [
    shared,
    css`
      .filters {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-s);
        align-items: end;
        margin-bottom: var(--wa-space-m);
      }
      .filters wa-select {
        min-width: 12rem;
      }
      .groups {
        display: grid;
        gap: var(--wa-space-m);
      }
      .group-head {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-xs) var(--wa-space-s);
        align-items: center;
        font-weight: var(--wa-font-weight-semibold);
        margin-bottom: var(--wa-space-2xs);
      }
      .group-head .muted {
        font-weight: normal;
      }
      ul {
        list-style: none;
        margin: 0;
        padding: 0;
        display: grid;
        gap: var(--wa-space-xs);
      }
      li {
        display: grid;
        grid-template-columns: auto minmax(0, 1fr);
        gap: 0 var(--wa-space-s);
        align-items: baseline;
        font-size: var(--wa-font-size-s);
      }
      .line {
        display: flex;
        flex-wrap: wrap;
        gap: 0 var(--wa-space-s);
        align-items: baseline;
        min-width: 0;
      }
      .title {
        font-weight: var(--wa-font-weight-semibold);
      }
      .detail {
        grid-column: 2;
        overflow-wrap: anywhere;
      }
      .critical {
        color: var(--wa-color-danger-fill-loud);
      }
      .warning {
        color: var(--wa-color-warning-fill-loud);
      }
      .info {
        color: var(--wa-color-text-quiet);
      }
      .unchecked {
        margin-top: var(--wa-space-m);
      }
    `,
  ];

  private setShown(values: Severity[]) {
    this.shown = values;
    store('attention.shown', values);
  }

  private groups(signals: Signal[]): Group[] {
    const map = new Map<string, Group>();
    for (const x of signals) {
      const key = `${x.instance}|${x.stack ? 'stack' : x.context ?? ''}|${x.project ?? ''}`;
      let g = map.get(key);
      if (!g) {
        g = { key, instance: x.instance, project: x.project, context: x.context, stack: x.stack, signals: [] };
        map.set(key, g);
      }
      g.signals.push(x);
    }
    // the signals come worst first, so the groups are in the order of their worst signal
    return [...map.values()];
  }

  private href(g: Group): string {
    const base = `t/${this.tenant}/i/${encodeURIComponent(g.instance)}`;
    if (!g.project) return base;
    if (g.stack) return `${base}/stacks/${encodeURIComponent(g.project)}`;
    return `${base}/projects/${encodeURIComponent(g.project)}?context=${encodeURIComponent(g.context ?? '')}`;
  }

  private item(x: Signal, withService: boolean) {
    return html`<li>
      <wa-icon class=${x.severity} name=${SEVERITY_ICON[x.severity]} label=${SEVERITY_LABEL[x.severity]}></wa-icon>
      <div class="line">
        <span class="title">${x.title}</span>
        ${withService && x.service ? html`<span class="mono">${x.service}</span>` : nothing}
        <span class="muted">${providerLabel(x.provider)}</span>
        ${x.since
          ? html`<span class="muted" title=${dateTime(x.since)}>since
              <wa-relative-time date=${x.since} sync></wa-relative-time></span>`
          : nothing}
      </div>
      ${x.detail ? html`<div class="detail muted">${x.detail}</div>` : nothing}
    </li>`;
  }

  private filters(sources: string[]) {
    return html`<div class="filters">
      <wa-select size="s" label="Severity" multiple with-clear placeholder="All" .value=${this.shown}
        @change=${(e: Event) => {
          const v = (e.target as any).value;
          this.setShown(Array.isArray(v) ? v : v ? [v] : []);
        }}>
        ${ORDER.map((s) => html`<wa-option value=${s}>${SEVERITY_LABEL[s]}</wa-option>`)}
      </wa-select>
      ${sources.length > 1
        ? html`<wa-select size="s" label="Source" with-clear placeholder="All sources" .value=${this.source}
            @change=${(e: Event) => (this.source = (e.target as any).value ?? '')}>
            ${sources.map((s) => html`<wa-option value=${s}>${providerLabel(s)}</wa-option>`)}
          </wa-select>`
        : nothing}
    </div>`;
  }

  /**
   * Providers that could not check an instance, under "Nothing needs attention", which may then not be the whole
   * truth. (Otherwise they are in the list, as "Could not check" signals of the instance.)
   */
  private unchecked() {
    const failed = this.providers.filter((p) => !p.ok);
    if (!failed.length) return nothing;
    return html`<div class="unchecked small muted">
      Not checked:
      ${failed.map((p, i) => html`${i ? '; ' : ''}${providerLabel(p.provider)} on
        ${this.instanceNames[p.instance] ?? p.instance}`)}
    </div>`;
  }

  render() {
    if (this.flat) {
      return html`<ul>${this.signals.map((x) => this.item(x, true))}</ul>`;
    }
    const sources = [...new Set(this.signals.map((x) => x.provider))].sort();
    const visible = this.signals.filter((x) => (this.shown.length === 0 || this.shown.includes(x.severity))
      && (!this.source || x.provider === this.source));
    const groups = this.groups(visible);
    return html`
      ${this.signals.length ? this.filters(sources) : nothing}
      ${this.signals.length === 0
        ? html`<wa-callout variant="success" size="s">
              <wa-icon slot="icon" name="circle-check"></wa-icon>
              Nothing needs attention.</wa-callout>
            ${this.unchecked()}`
        : groups.length === 0
          ? html`<div class="empty">Nothing with the chosen filters (${this.signals.length} hidden).</div>`
          : html`<div class="groups">
              ${groups.map((g) => {
                const services = new Set(g.signals.map((x) => x.service).filter((s) => s));
                const s = worst(g.signals);
                return html`<section>
                  <div class="group-head">
                    <dcd-status variant=${SEVERITY_VARIANT[s]} label=${SEVERITY_LABEL[s]}></dcd-status>
                    <a href=${this.href(g)}>${g.project ?? (this.instanceNames[g.instance] ?? g.instance)}</a>
                    ${g.project
                      ? html`<span class="muted small">${g.stack ? 'stack on' : 'on'}
                          ${this.instanceNames[g.instance] ?? g.instance}</span>`
                      : html`<span class="muted small">instance</span>`}
                  </div>
                  <ul>${g.signals.map((x) => this.item(x, services.size > 0))}</ul>
                </section>`;
              })}
            </div>`}`;
  }
}

customElements.define('dcd-attention', AttentionList);
