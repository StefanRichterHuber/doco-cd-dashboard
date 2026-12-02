// One Swarm stack: its services with replicas, scaling and restarts.
import { css, html, nothing } from 'lit';
import { LiveElement } from './live-element';
import { shared } from './shared';
import { enc, query, type StackView } from '../api';
import type { LiveEvent } from '../live';

export class StackPage extends LiveElement<StackView> {
  static properties = { instance: {}, stack: {}, context: {} };

  declare instance: string;
  declare stack: string;
  declare context: string;

  static styles = [
    shared,
    css`
      .labels {
        font-size: var(--wa-font-size-xs);
      }
    `,
  ];

  protected path() {
    return `api/t/${enc(this.tenant)}/i/${enc(this.instance)}/stacks/${enc(this.stack)}${query({ context: this.context })}`;
  }

  protected relevant(e: LiveEvent) {
    return e.type === 'instance' && e.id === this.instance;
  }

  render() {
    const d = this.data;
    if (!d) return this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : html`<wa-spinner></wa-spinner>`;
    return html`<div class="stack">
      <h1><wa-icon name="layer-group"></wa-icon> ${d.stack} ${this.loading ? html`<wa-spinner></wa-spinner>` : nothing}</h1>
      ${d.error ? html`<wa-callout variant="warning">${d.error}</wa-callout>` : nothing}
      <wa-card>
        <dcd-stacks-table detail .services=${d.services} .can=${d.can} tenant=${this.tenant} instance=${d.instance.id}></dcd-stacks-table>
      </wa-card>
      <wa-card>
        <h2>Labels</h2>
        ${d.services.map(
          (s) => html`<wa-details summary="${s.name} (${Object.keys(s.labels).length})" appearance="plain">
            <table class="labels"><tbody>
              ${Object.entries(s.labels).map(([k, v]) => html`<tr><td class="mono">${k}</td><td class="mono wrap">${v}</td></tr>`)}
            </tbody></table>
          </wa-details>`,
        )}
      </wa-card>
    </div>`;
  }
}

customElements.define('dcd-stack-page', StackPage);
