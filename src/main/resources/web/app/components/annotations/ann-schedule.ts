// The schedule of a scheduled job container: the cron expression in words and when it runs next, counted down in the
// browser (the server only sends the time, so its data does not change every minute).
import { LitElement, css, html, nothing } from 'lit';
import type { ScheduleAnnotation } from '../../api';
import { dateTime, duration } from '../../format';
import { registerAnnotation } from './registry';

export class AnnSchedule extends LitElement {
  static properties = { annotation: { attribute: false }, compact: { type: Boolean }, now: { state: true } };

  declare annotation: ScheduleAnnotation;
  declare compact: boolean;
  declare now: number;

  private timer?: number;

  constructor() {
    super();
    this.compact = false;
    this.now = Date.now();
  }

  static styles = css`
    :host {
      display: inline-flex;
      align-items: center;
      gap: var(--wa-space-xs);
      flex-wrap: wrap;
      white-space: nowrap;
    }
    .next {
      color: var(--wa-color-text-quiet);
    }
    .error {
      color: var(--wa-color-danger-on-quiet);
    }
  `;

  connectedCallback() {
    super.connectedCallback();
    this.timer = window.setInterval(() => (this.now = Date.now()), 60_000);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    window.clearInterval(this.timer);
  }

  private next(): string | null {
    const at = this.annotation.nextRunAt;
    if (!at) return null;
    const ms = new Date(at).getTime() - this.now;
    // rounded to minutes: seconds would only be stale between the updates
    return ms <= 60_000 ? 'due now' : `next in ${duration(Math.round(ms / 60_000) * 60_000)}`;
  }

  private tooltip(): string {
    const a = this.annotation;
    return [
      `Schedule: ${a.cron}`,
      a.nextRunAt ? `Next run: ${dateTime(a.nextRunAt)}` : null,
      a.lastRunAt ? `Last run: ${dateTime(a.lastRunAt)}${a.lastStatus ? ` (${a.lastStatus})` : ''}` : null,
      a.timeout ? `Timeout: ${a.timeout}` : null,
      a.notifyOn ? `Notifies on: ${a.notifyOn}` : null,
    ]
      .filter((l) => l)
      .join('\n');
  }

  render() {
    const a = this.annotation;
    const next = this.next();
    return html`<wa-icon name="calendar-days"></wa-icon>
      <span title=${this.tooltip()}>${a.description ?? html`<span class="mono">${a.cron}</span>`}</span>
      ${next ? html`<span class="next" title=${dateTime(a.nextRunAt)}>${next}</span>` : nothing}
      ${a.error ? html`<span class="error" title=${a.error}><wa-icon name="triangle-exclamation"></wa-icon> invalid schedule</span>` : nothing}
      ${!this.compact && a.lastStatus
        ? html`<span title=${a.lastRunAt ? `Last run: ${dateTime(a.lastRunAt)}` : ''}>
            <dcd-status kind="run" value=${a.lastStatus} label="last run ${a.lastStatus}"></dcd-status></span>`
        : nothing}`;
  }
}

customElements.define('dcd-ann-schedule', AnnSchedule);
registerAnnotation('schedule', (a, compact) =>
  html`<dcd-ann-schedule .annotation=${a} ?compact=${compact}></dcd-ann-schedule>`);
