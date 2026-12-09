// The dashboard's issues of a project in its repository (found by their hidden markers), with "Create issue".
import { LitElement, css, html, nothing } from 'lit';
import { shared } from './shared';
import { ApiError, enc, get, query, type IssueList } from '../api';
import { ISSUES_CHANGED, openIssueDialog } from './issue-dialog';

export class IssuesCard extends LitElement {
  static properties = {
    tenant: {},
    instance: {},
    project: {},
    context: {},
    canCreate: { type: Boolean, attribute: 'can-create' },
    data: { state: true },
    error: { state: true },
  };

  declare tenant: string;
  declare instance: string;
  declare project: string;
  declare context: string;
  /** Operators of projects with a log store: "Create issue" about the last hour's errors. */
  declare canCreate: boolean;
  declare data: IssueList | null;
  declare error: string | null;
  private readonly reload = () => this.load();

  constructor() {
    super();
    this.canCreate = false;
    this.data = null;
    this.error = null;
  }

  static styles = [
    shared,
    css`
      .open {
        color: var(--wa-color-success-fill-loud);
      }
      .closed {
        color: var(--wa-color-neutral-fill-loud);
      }
    `,
  ];

  connectedCallback() {
    super.connectedCallback();
    document.addEventListener(ISSUES_CHANGED, this.reload);
    this.load();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    document.removeEventListener(ISSUES_CHANGED, this.reload);
  }

  private async load() {
    try {
      this.data = await get<IssueList>(
        `api/t/${enc(this.tenant)}/i/${enc(this.instance)}/projects/${enc(this.project)}/issues${query({ context: this.context })}`,
      );
      this.error = this.data.error ?? null;
    } catch (e) {
      this.error = e instanceof ApiError ? e.message : String(e);
    }
  }

  private create() {
    openIssueDialog(
      { tenant: this.tenant, instance: this.instance, project: this.project, context: this.context },
      { type: 'logs', range: '1h' },
    );
  }

  render() {
    const d = this.data;
    return html`
      <div class="toolbar">
        ${d?.issuesPage
          ? html`<a class="small" href=${d.issuesPage} target="_blank" rel="noopener noreferrer">All issues of ${d.repository}
              <wa-icon name="arrow-up-right-from-square"></wa-icon></a>`
          : nothing}
        <span class="spacer"></span>
        ${this.canCreate
          ? html`<wa-button size="s" @click=${() => this.create()} title="An issue about the error lines of the last hour">
              <wa-icon slot="start" name="plus"></wa-icon>Create issue…</wa-button>`
          : nothing}
      </div>
      ${this.error ? html`<wa-callout variant="warning">${this.error}</wa-callout>` : nothing}
      ${!d
        ? this.error ? nothing : html`<wa-spinner></wa-spinner>`
        : d.issues.length === 0
          ? html`<div class="empty">No issues opened by the dashboard for this project.</div>`
          : html`<div class="scroll"><table class="cards">
              <thead><tr><th></th><th>Issue</th><th>About</th><th>Updated</th></tr></thead>
              <tbody>
                ${d.issues.map(
                  (i) => html`<tr>
                    <td><wa-icon class=${i.open ? 'open' : 'closed'} name=${i.open ? 'circle-dot' : 'circle-check'}
                      label=${i.open ? 'open' : 'closed'}></wa-icon></td>
                    <td class="wrap grow"><a href=${i.url} target="_blank" rel="noopener noreferrer">#${i.number}</a> ${i.title}</td>
                    <td class="small inline" data-label="About">${i.type === 'logs' ? 'error lines' : i.type.replace(/^alert:/, 'alert ')}</td>
                    <td class="small nowrap inline" data-label="Updated">${i.updatedAt ? html`<wa-relative-time date=${i.updatedAt} sync></wa-relative-time>` : '–'}</td>
                  </tr>`,
                )}
              </tbody>
            </table></div>`}
    `;
  }
}

customElements.define('dcd-issues', IssuesCard);
