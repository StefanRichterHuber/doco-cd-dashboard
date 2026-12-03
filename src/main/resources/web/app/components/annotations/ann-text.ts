// A text annotation: a fact without a link, such as a port bound to localhost only.
import { LitElement, css, html, nothing } from 'lit';
import type { TextAnnotation } from '../../api';
import { registerAnnotation } from './registry';

export class AnnText extends LitElement {
  static properties = { annotation: { attribute: false }, compact: { type: Boolean } };

  declare annotation: TextAnnotation;
  declare compact: boolean;

  static styles = css`
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--wa-space-2xs);
      color: var(--wa-color-text-quiet);
      white-space: nowrap;
    }
  `;

  render() {
    const a = this.annotation;
    return html`<span title=${a.title ?? ''}>${a.icon ? html`<wa-icon name=${a.icon}></wa-icon> ` : nothing}${a.text}</span>`;
  }
}

customElements.define('dcd-ann-text', AnnText);
registerAnnotation('text', (a, compact) =>
  html`<dcd-ann-text .annotation=${a} ?compact=${compact}></dcd-ann-text>`);
