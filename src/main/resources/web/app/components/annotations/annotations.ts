// A list of annotations, each shown by the element registered for its kind (see registry.ts).
import { LitElement, css, html, nothing } from 'lit';
import type { Annotation } from '../../api';
import { annotationText, renderAnnotation } from './registry';
import './ann-link';
import './ann-badge';
import './ann-text';
import './ann-schedule';

export class Annotations extends LitElement {
  static properties = {
    annotations: { attribute: false },
    compact: { type: Boolean },
    max: { type: Number },
  };

  declare annotations: Annotation[] | undefined;
  /** One line per annotation kind, for tables. */
  declare compact: boolean;
  /** Show at most this many; the rest as "+n" with a tooltip. 0: all. */
  declare max: number;

  constructor() {
    super();
    this.annotations = [];
    this.compact = false;
    this.max = 0;
  }

  static styles = css`
    :host {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--wa-space-2xs) var(--wa-space-m);
      font-size: var(--wa-font-size-s);
      min-width: 0;
    }
    :host([compact]) {
      gap: var(--wa-space-2xs) var(--wa-space-s);
    }
    .more {
      color: var(--wa-color-text-quiet);
      cursor: default;
    }
  `;

  render() {
    const all = this.annotations ?? [];
    const shown = this.max > 0 ? all.slice(0, this.max) : all;
    const rest = all.slice(shown.length);
    return html`${shown.map((a) => renderAnnotation(a, this.compact))}
      ${rest.length
        ? html`<span class="more" title=${rest.map(annotationText).join('\n')}>+${rest.length}</span>`
        : nothing}`;
  }
}

customElements.define('dcd-annotations', Annotations);
