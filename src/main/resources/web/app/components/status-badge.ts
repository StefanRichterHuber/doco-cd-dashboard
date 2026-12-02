// A state as badge: icon and label always together with the color.
import { LitElement, css, html } from 'lit';
import { RUN_VARIANT, STATE_LABEL, STATE_VARIANT } from './shared';
import { STATUS_LABEL } from '../format';

const ICON: Record<string, string> = {
  success: 'circle-check',
  danger: 'circle-xmark',
  warning: 'triangle-exclamation',
  brand: 'spinner',
  neutral: 'circle-minus',
};

export class StatusBadge extends LitElement {
  static properties = { kind: {}, value: {}, label: {}, variant: {} };

  /** run (doco-cd run status), state (UP/DEGRADED/DOWN/UNKNOWN) or custom (variant and label given). */
  declare kind: 'run' | 'state' | 'custom';
  declare value: string;
  declare label: string;
  declare variant: string;

  constructor() {
    super();
    this.kind = 'custom';
    this.value = '';
    this.label = '';
    this.variant = 'neutral';
  }

  static styles = css`
    :host {
      display: inline-block;
    }
    wa-badge {
      white-space: nowrap;
    }
  `;

  render() {
    let variant = this.variant;
    let label = this.label;
    if (this.kind === 'run') {
      variant = RUN_VARIANT[this.value] ?? 'neutral';
      label = label || STATUS_LABEL[this.value] || this.value;
    } else if (this.kind === 'state') {
      variant = STATE_VARIANT[this.value] ?? 'neutral';
      label = label || STATE_LABEL[this.value] || this.value;
    }
    return html`<wa-badge variant=${variant} appearance="filled-outlined">
      <wa-icon name=${ICON[variant] ?? 'circle-question'}></wa-icon> ${label}
    </wa-badge>`;
  }
}

customElements.define('dcd-status', StatusBadge);
