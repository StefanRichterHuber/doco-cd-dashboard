// A link annotation: opens in a new tab, never sends the dashboard as referrer.
import { LitElement, css, html } from 'lit';
import type { LinkAnnotation } from '../../api';
import { registerAnnotation } from './registry';

export class AnnLink extends LitElement {
  static properties = { annotation: { attribute: false }, compact: { type: Boolean } };

  declare annotation: LinkAnnotation;
  declare compact: boolean;

  static styles = css`
    :host {
      display: inline-flex;
      max-width: 100%;
    }
    a {
      display: inline-flex;
      align-items: center;
      gap: var(--wa-space-2xs);
      color: var(--wa-color-text-link);
      text-decoration: none;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    a:hover span {
      text-decoration: underline;
    }
    .ext {
      font-size: 0.7em;
      opacity: 0.7;
    }
  `;

  render() {
    const a = this.annotation;
    // the server only sends absolute http(s) URLs; checked again so no other scheme can ever become a link
    if (!/^https?:\/\//i.test(a.url)) return html`<span>${a.text}</span>`;
    return html`<a href=${a.url} target="_blank" rel="noopener noreferrer" title=${a.title ?? a.url}>
      <wa-icon name=${a.icon ?? 'link'}></wa-icon><span>${a.text}</span>
      <wa-icon class="ext" name="arrow-up-right-from-square"></wa-icon></a>`;
  }
}

customElements.define('dcd-ann-link', AnnLink);
registerAnnotation('link', (a, compact) =>
  html`<dcd-ann-link .annotation=${a} ?compact=${compact}></dcd-ann-link>`);
