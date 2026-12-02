// An instance at a glance: connection, version, counts, last run.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import type { InstanceSummary } from '../api';
import { TRIGGER_LABEL } from '../format';

const UNKNOWN = html`<span class="muted">unknown</span>`;

export class InstanceCard extends LitElement {
  static properties = { instance: { attribute: false }, tenant: {} };

  declare instance: InstanceSummary;
  declare tenant: string;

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
        <dd class="num">${i.projects == null ? UNKNOWN : html`${i.projectsRunning} running of ${i.projects}`}</dd>
        ${i.swarm ? html`<dt>Swarm services</dt><dd class="num">${i.services ?? UNKNOWN}</dd>` : nothing}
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
