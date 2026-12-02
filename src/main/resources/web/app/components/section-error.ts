// Why part of an instance could not be fetched, with a hint for a missing API key permission.
import { LitElement, html, nothing } from 'lit';
import type { Section } from '../api';

export class SectionError extends LitElement {
  static properties = { section: { attribute: false } };

  declare section: Section<unknown> | undefined;

  render() {
    const s = this.section;
    if (!s?.error || s.status == null) return nothing;
    return html`<wa-callout variant=${s.status === 403 ? 'warning' : 'danger'} size="s">
      <wa-icon slot="icon" name=${s.status === 403 ? 'lock' : 'triangle-exclamation'}></wa-icon>
      ${s.status === 403
        ? html`The dashboard's API key for this instance lacks <code>${s.permission}</code>. Give it that permission
            (or a role that includes it) in the instance's API_KEYS.`
        : html`${s.error}${s.data ? ' Showing the last data received.' : ''}`}
    </wa-callout>`;
  }
}

customElements.define('dcd-section-error', SectionError);
