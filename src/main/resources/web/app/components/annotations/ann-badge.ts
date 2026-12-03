// A badge annotation: a short fact such as "private IPs only", with the details in the tooltip.
import { LitElement, css, html } from 'lit';
import type { BadgeAnnotation } from '../../api';
import { registerAnnotation } from './registry';

export class AnnBadge extends LitElement {
  static properties = { annotation: { attribute: false }, compact: { type: Boolean } };

  declare annotation: BadgeAnnotation;
  declare compact: boolean;

  static styles = css`
    :host {
      display: inline-block;
    }
  `;

  render() {
    const a = this.annotation;
    return html`<span title=${a.title ?? ''}><dcd-status variant=${a.variant} label=${a.text}></dcd-status></span>`;
  }
}

customElements.define('dcd-ann-badge', AnnBadge);
registerAnnotation('badge', (a, compact) =>
  html`<dcd-ann-badge .annotation=${a} ?compact=${compact}></dcd-ann-badge>`);
