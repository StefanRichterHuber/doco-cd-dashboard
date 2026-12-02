// Dialog behind confirmAction(): title, message, optional checkboxes or number, and type-to-confirm.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';

export class ConfirmDialog extends LitElement {
  static properties = { options: { attribute: false }, typed: { state: true }, values: { state: true } };

  declare options: {
    title: string;
    message: string;
    confirmLabel: string;
    danger?: boolean;
    typeToConfirm?: string;
    checkboxes?: { name: string; label: string; checked?: boolean }[];
    number?: { name: string; label: string; value: number; min?: number };
  };
  declare typed: string;
  declare values: Record<string, string | boolean | number>;
  private done = false;

  constructor() {
    super();
    this.typed = '';
    this.values = {};
  }

  static styles = [
    shared,
    css`
      .body {
        display: flex;
        flex-direction: column;
        gap: var(--wa-space-m);
      }
      p {
        margin: 0;
      }
    `,
  ];

  connectedCallback() {
    super.connectedCallback();
    const values: Record<string, string | boolean | number> = {};
    this.options.checkboxes?.forEach((c) => (values[c.name] = !!c.checked));
    if (this.options.number) values[this.options.number.name] = this.options.number.value;
    this.values = values;
  }

  private close(result: Record<string, string | boolean | number> | null) {
    if (this.done) return;
    this.done = true;
    this.dispatchEvent(new CustomEvent('dcd-close', { detail: result }));
  }

  render() {
    const o = this.options;
    const ready = !o.typeToConfirm || this.typed === o.typeToConfirm;
    return html`<wa-dialog open label=${o.title} @wa-after-hide=${(e: Event) => e.target === e.currentTarget && this.close(null)}>
      <div class="body">
        <p>${o.message}</p>
        ${o.checkboxes?.map(
          (c) => html`<wa-checkbox ?checked=${c.checked}
            @change=${(e: Event) => (this.values = { ...this.values, [c.name]: (e.target as any).checked })}
            >${c.label}</wa-checkbox>`,
        )}
        ${o.number
          ? html`<wa-number-input label=${o.number.label} value=${String(o.number.value)} min=${o.number.min ?? 0}
              @input=${(e: Event) =>
                (this.values = { ...this.values, [o.number!.name]: Number((e.target as any).value) })}></wa-number-input>`
          : nothing}
        ${o.typeToConfirm
          ? html`<wa-input label="Type ${o.typeToConfirm} to confirm" autocomplete="off"
              @input=${(e: Event) => (this.typed = (e.target as any).value)}></wa-input>`
          : nothing}
      </div>
      <wa-button slot="footer" appearance="plain" @click=${() => this.hide(null)}>Cancel</wa-button>
      <wa-button slot="footer" variant=${o.danger ? 'danger' : 'brand'} ?disabled=${!ready}
        @click=${() => this.hide(this.values)}>${o.confirmLabel}</wa-button>
    </wa-dialog>`;
  }

  private hide(result: Record<string, string | boolean | number> | null) {
    this.close(result);
    const dialog = this.renderRoot.querySelector('wa-dialog') as any;
    if (dialog) dialog.open = false;
  }
}

customElements.define('dcd-confirm-dialog', ConfirmDialog);
