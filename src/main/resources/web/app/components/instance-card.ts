// An instance at a glance: connection, version, counts, last run and, with Prometheus, its containers' usage now.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { enc, get, type InstanceSummary, type Resources } from '../api';
import { TRIGGER_LABEL, bytes, percent } from '../format';

const UNKNOWN = html`<span class="muted">unknown</span>`;

export class InstanceCard extends LitElement {
  static properties = { instance: { attribute: false }, tenant: {}, total: { state: true } };

  declare instance: InstanceSummary;
  declare tenant: string;
  declare total: Resources['total'] | null;
  private loadedFor?: string;
  private timer?: number;

  constructor() {
    super();
    this.total = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this.timer = window.setInterval(() => this.loadUsage(), 60_000);
  }

  disconnectedCallback() {
    window.clearInterval(this.timer);
    super.disconnectedCallback();
  }

  updated() {
    // The element may be reused for another instance: load again when the instance changes
    const key = `${this.tenant}/${this.instance?.id}/${this.instance?.containerMetrics}`;
    if (key !== this.loadedFor) {
      this.loadedFor = key;
      this.total = null;
      this.loadUsage();
    }
  }

  /** The current CPU and memory of all the instance's containers the tenant sees; nothing without Prometheus. */
  private async loadUsage() {
    const i = this.instance;
    if (!i?.containerMetrics) return;
    try {
      const r = await get<Resources>(`api/t/${enc(this.tenant)}/i/${enc(i.id)}/resources`);
      if (i.id === this.instance.id) this.total = r.total ?? null;
    } catch {
      this.total = null; // the card simply shows no usage row
    }
  }

  static styles = [
    shared,
    css`
      .title {
        display: flex;
        justify-content: space-between;
        align-items: center;
        gap: var(--wa-space-s);
      }
      .title a {
        font-weight: var(--wa-font-weight-semibold);
        font-size: var(--wa-font-size-m);
      }
      dl {
        display: grid;
        grid-template-columns: auto 1fr;
        gap: var(--wa-space-2xs) var(--wa-space-m);
        margin: var(--wa-space-s) 0 0;
        font-size: var(--wa-font-size-s);
      }
      dt {
        color: var(--wa-color-text-quiet);
      }
      dd {
        margin: 0;
      }
      .problem {
        margin-top: var(--wa-space-s);
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-danger-on-quiet);
        overflow-wrap: anywhere;
      }
    `,
  ];

  render() {
    const i = this.instance;
    const c = i.connection;
    return html`<wa-card>
      <div class="title">
        <a href="t/${this.tenant}/i/${i.id}">${i.name}</a>
        <dcd-status kind="state" value=${c.state}></dcd-status>
      </div>
      <div class="muted small wrap">${i.url}</div>
      <dl>
        <dt>Version</dt>
        <dd>${c.version ?? UNKNOWN}</dd>
        <dt>Projects</dt>
        <dd class="num">${i.projects == null ? UNKNOWN : html`${i.projectsHealthy} healthy of ${i.projects}`}</dd>
        ${i.swarm ? html`<dt>Swarm services</dt><dd class="num">${i.services ?? UNKNOWN}</dd>` : nothing}
        ${this.total && (this.total.cpu != null || this.total.memory != null)
          ? html`<dt>Containers</dt>
              <dd class="num" title="All containers of the projects now; CPU 100 % = one core">
                ${[this.total.cpu != null ? `CPU ${percent(this.total.cpu)}` : '',
                  this.total.memory != null ? `Memory ${bytes(this.total.memory)}` : '']
                  .filter((x) => x)
                  .join(' · ')}
              </dd>`
          : nothing}
        <dt>Jobs</dt>
        <dd class="num">${i.jobs == null
          ? UNKNOWN
          : html`${i.jobs}${i.jobsFailing ? html` · <span class="problem-inline">${i.jobsFailing} failing</span>` : nothing}`}</dd>
        <dt>Last run</dt>
        <dd>
          ${i.lastRun
            ? html`<dcd-status kind="run" value=${i.lastRun.status}></dcd-status>
                <wa-relative-time date=${i.lastRun.created_at} sync></wa-relative-time>
                <span class="muted">(${TRIGGER_LABEL[i.lastRun.trigger] ?? i.lastRun.trigger})</span>`
            : html`<span class="muted">none</span>`}
        </dd>
        <dt>Checked</dt>
        <dd>${c.checkedAt ? html`<wa-relative-time date=${c.checkedAt} sync></wa-relative-time>` : '–'}
          ${c.latencyMs != null ? html`<span class="muted">(${c.latencyMs} ms)</span>` : nothing}</dd>
      </dl>
      ${c.state !== 'UP' && c.message ? html`<div class="problem">${c.message}</div>` : nothing}
    </wa-card>`;
  }
}

customElements.define('dcd-instance-card', InstanceCard);
