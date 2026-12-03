// The "Create issue" dialog: the issue as the template renders it (editable), and the existing issue with the same
// key, to which it adds by default. openIssueDialog() shows it.
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, send, type IssuePreview, type IssueRequest, type IssueResult } from '../api';
import { toast } from './ui';

export interface IssueTarget {
  tenant: string;
  instance: string;
  project: string;
  context: string;
}

/** Event on document after an issue was opened or added to: Issues cards reload. */
export const ISSUES_CHANGED = 'dcd-issues-changed';

export function openIssueDialog(target: IssueTarget, request: IssueRequest) {
  const dialog = document.createElement('dcd-issue-dialog') as any;
  dialog.target = target;
  dialog.request = request;
  dialog.addEventListener('dcd-close', () => dialog.remove());
  document.body.append(dialog);
}

export class IssueDialog extends LitElement {
  static properties = {
    target: { attribute: false },
    request: { attribute: false },
    preview: { state: true },
    error: { state: true },
    busy: { state: true },
    mode: { state: true },
    template: { state: true },
    title: { state: true },
    body: { state: true },
    comment: { state: true },
    labels: { state: true },
    assignees: { state: true },
    result: { state: true },
  };

  declare target: IssueTarget;
  declare request: IssueRequest;
  declare preview: IssuePreview | null;
  declare error: string | null;
  declare busy: boolean;
  /** append: add to the existing issue; new: open another one. */
  declare mode: 'append' | 'new';
  declare template: string;
  declare title: string;
  declare body: string;
  declare comment: string;
  declare labels: string;
  declare assignees: string;
  declare result: IssueResult | null;

  constructor() {
    super();
    this.preview = null;
    this.error = null;
    this.busy = false;
    this.mode = 'append';
    this.template = '';
    this.title = '';
    this.body = '';
    this.comment = '';
    this.labels = '';
    this.assignees = '';
    this.result = null;
  }

  static styles = [
    shared,
    css`
      wa-dialog {
        --width: min(60rem, 95vw);
      }
      .form {
        display: flex;
        flex-direction: column;
        gap: var(--wa-space-m);
      }
      .row {
        display: grid;
        grid-template-columns: 1fr 1fr;
        gap: var(--wa-space-m);
      }
      wa-textarea::part(textarea) {
        font-family: var(--wa-font-family-code);
        font-size: var(--wa-font-size-s);
      }
      ul {
        margin: 0;
        padding-left: var(--wa-space-l);
        font-size: var(--wa-font-size-s);
      }
      .new {
        color: var(--wa-color-brand-on-quiet);
        font-weight: var(--wa-font-weight-semibold);
      }
    `,
  ];

  private path(suffix = '') {
    const t = this.target;
    return `api/t/${enc(t.tenant)}/i/${enc(t.instance)}/projects/${enc(t.project)}/issues${suffix}`;
  }

  connectedCallback() {
    super.connectedCallback();
    this.load();
  }

  private async load(template?: string) {
    this.busy = true;
    this.error = null;
    try {
      const p = await send<IssuePreview>(this.path('/preview'), {
        ...this.request,
        context: this.target.context,
        template,
      });
      this.preview = p;
      this.template = p.template;
      this.title = p.title;
      this.body = p.body;
      this.comment = p.comment;
      this.labels = p.labels.join(', ');
      this.assignees = p.assignees.join(', ');
      this.mode = p.existing ? 'append' : 'new';
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    } finally {
      this.busy = false;
    }
  }

  private async submit() {
    const p = this.preview!;
    this.busy = true;
    this.error = null;
    const split = (s: string) =>
      s
        .split(/[,\n]/)
        .map((x) => x.trim())
        .filter((x) => x);
    const request: IssueRequest =
      this.mode === 'append' && p.existing
        ? { ...this.request, context: this.target.context, template: this.template, comment: this.comment, appendTo: p.existing.number }
        : {
            ...this.request,
            context: this.target.context,
            template: this.template,
            title: this.title,
            body: this.body,
            labels: split(this.labels),
            assignees: split(this.assignees),
          };
    try {
      this.result = await send<IssueResult>(this.path(), request);
      document.dispatchEvent(new CustomEvent(ISSUES_CHANGED));
      toast(`Issue #${this.result.number} ${this.result.action}`, 'success');
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    } finally {
      this.busy = false;
    }
  }

  private close() {
    const dialog = this.renderRoot.querySelector('wa-dialog') as any;
    if (dialog) dialog.open = false;
  }

  private value(e: Event): string {
    return (e.target as any).value ?? '';
  }

  render() {
    const p = this.preview;
    const append = this.mode === 'append' && !!p?.existing;
    return html`<wa-dialog open label="Issue in ${p?.repository ?? 'the repository'}"
      @wa-after-hide=${(e: Event) => e.target === e.currentTarget && this.dispatchEvent(new CustomEvent('dcd-close'))}>
      <div class="form">
        ${this.error ? html`<wa-callout variant="danger">${this.error}</wa-callout>` : nothing}
        ${!p && this.busy ? html`<wa-spinner></wa-spinner>` : nothing}
        ${this.result
          ? html`<wa-callout variant="success">
              Issue <a href=${this.result.url} target="_blank" rel="noopener noreferrer">#${this.result.number}</a>
              ${this.result.action}.</wa-callout>`
          : p
            ? this.renderForm(p, append)
            : nothing}
      </div>
      <wa-button slot="footer" appearance="plain" @click=${() => this.close()}>${this.result ? 'Close' : 'Cancel'}</wa-button>
      ${p && !this.result
        ? html`<wa-button slot="footer" variant="brand" ?loading=${this.busy} ?disabled=${this.busy || (!append && !this.title.trim())}
            @click=${() => this.submit()}>
            <wa-icon slot="start" name=${append ? 'comment' : 'plus'}></wa-icon>
            ${append ? `Add to #${p.existing!.number}` : 'Create issue'}</wa-button>`
        : nothing}
    </wa-dialog>`;
  }

  private renderForm(p: IssuePreview, append: boolean) {
    return html`
      ${p.logsError ? html`<wa-callout variant="warning">The log store could not be asked: ${p.logsError}</wa-callout>` : nothing}
      ${p.existing
        ? html`<wa-radio-group label="#${p.existing.number} (${p.existing.open ? 'open' : 'closed'}) is already about this:
              ${p.fresh === 0 ? 'it reports all findings.' : `${p.fresh} of ${p.findings.length} findings are new.`}"
            value=${this.mode} @change=${(e: Event) => (this.mode = this.value(e) as 'append' | 'new')}>
            <wa-radio value="append">Add to <a href=${p.existing.url} target="_blank" rel="noopener noreferrer">#${p.existing.number}</a>
              ${p.existing.title}${p.existing.open ? '' : ' (reopens it)'}</wa-radio>
            <wa-radio value="new">Create a new issue (it becomes the issue for this)</wa-radio>
          </wa-radio-group>`
        : nothing}
      <div>
        <div class="small muted">Findings (${p.findings.length})</div>
        ${p.findings.length
          ? html`<ul>${p.findings.map(
              (f) => html`<li>${f.kind === 'error' ? `${f.count}× ` : ''}${f.service ? html`<span class="mono">${f.service}</span>: ` : nothing}${f.text}</li>`,
            )}</ul>`
          : html`<div class="small muted">None: no error lines in this window.</div>`}
      </div>
      <wa-select size="s" label="Template" value=${this.template}
        @change=${(e: Event) => this.load(this.value(e))}>
        ${p.templates.map((t) => html`<wa-option value=${t}>${t}</wa-option>`)}
      </wa-select>
      ${append
        ? html`<wa-textarea label="Comment" rows="12" resize="vertical" .value=${this.comment}
            @input=${(e: Event) => (this.comment = this.value(e))}></wa-textarea>`
        : html`
            <wa-input label="Title" maxlength="200" .value=${this.title} @input=${(e: Event) => (this.title = this.value(e))}></wa-input>
            <wa-textarea label="Body (Markdown)" rows="16" resize="vertical" .value=${this.body}
              @input=${(e: Event) => (this.body = this.value(e))}></wa-textarea>
            <div class="row">
              <wa-input label="Labels" hint="Comma separated; only labels that exist in the repository" .value=${this.labels}
                @input=${(e: Event) => (this.labels = this.value(e))}></wa-input>
              <wa-input label="Assignees" hint="Comma separated user names" .value=${this.assignees}
                @input=${(e: Event) => (this.assignees = this.value(e))}></wa-input>
            </div>`}
      <div class="small muted">The dashboard adds a hidden marker to the issue, so it finds the issue again. Keep it.</div>`;
  }
}

customElements.define('dcd-issue-dialog', IssueDialog);
