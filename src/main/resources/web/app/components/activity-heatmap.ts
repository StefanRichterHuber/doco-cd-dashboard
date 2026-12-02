// Heatmap of deployment runs by weekday and hour, single-hue ramp, with a tooltip per cell.
import { LitElement, css, html, svg } from 'lit';
import { shared } from './shared';

const DAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
const STEPS = ['var(--dcd-seq-0)', 'var(--dcd-seq-1)', 'var(--dcd-seq-2)', 'var(--dcd-seq-3)', 'var(--dcd-seq-4)'];

export class ActivityHeatmap extends LitElement {
  static properties = {
    data: { attribute: false },
    zone: {},
    hover: { state: true },
  };

  declare data: number[][];
  declare zone: string;
  declare hover: [number, number] | null;

  constructor() {
    super();
    this.data = [];
    this.zone = '';
    this.hover = null;
  }

  static styles = [
    shared,
    css`
      svg {
        width: 100%;
        /* about 1.5x the natural size: the labels scale with it */
        max-width: 640px;
        height: auto;
        display: block;
      }
      .tick {
        font-size: 10px;
        fill: var(--wa-color-text-quiet);
      }
      .caption {
        min-height: 1.4em;
      }
      .scale {
        display: inline-flex;
        gap: 2px;
        vertical-align: middle;
        margin: 0 4px;
      }
      .scale span {
        width: 12px;
        height: 10px;
        border-radius: 2px;
      }
    `,
  ];

  render() {
    const max = Math.max(1, ...this.data.flat());
    const cell = 14;
    const gap = 2;
    const left = 30;
    const top = 14;
    const width = left + 24 * (cell + gap);
    const height = top + 7 * (cell + gap);
    const color = (v: number) => (v === 0 ? STEPS[0] : STEPS[Math.min(4, 1 + Math.floor((v / max) * 3.999))]);
    const hovered = this.hover ? this.data[this.hover[0]]?.[this.hover[1]] ?? 0 : null;

    return html`
      <svg viewBox="0 0 ${width} ${height}" role="img" aria-label="Activity by weekday and hour"
        @mouseleave=${() => (this.hover = null)}>
        ${[0, 6, 12, 18].map(
          (h) => svg`<text class="tick" x=${left + h * (cell + gap)} y="10">${String(h).padStart(2, '0')}:00</text>`,
        )}
        ${DAYS.map(
          (d, i) => svg`
            <text class="tick" x="0" y=${top + i * (cell + gap) + 10}>${d}</text>
            ${Array.from({ length: 24 }, (_, h) => {
              const v = this.data[i]?.[h] ?? 0;
              const active = this.hover && this.hover[0] === i && this.hover[1] === h;
              return svg`<rect x=${left + h * (cell + gap)} y=${top + i * (cell + gap)} width=${cell} height=${cell}
                rx="2" fill=${color(v)} stroke=${active ? 'var(--wa-color-text-normal)' : 'none'}
                @mouseenter=${() => (this.hover = [i, h])}></rect>`;
            })}`,
        )}
      </svg>
      <div class="caption small muted">
        ${this.hover
          ? html`${DAYS[this.hover[0]]} ${String(this.hover[1]).padStart(2, '0')}:00–${String(this.hover[1] + 1).padStart(2, '0')}:00:
              <strong>${hovered}</strong> run${hovered === 1 ? '' : 's'}`
          : html`Fewer<span class="scale">${STEPS.map((s) => html`<span style="background:${s}"></span>`)}</span>more
              · times in ${this.zone}`}
      </div>
    `;
  }
}

customElements.define('dcd-activity-heatmap', ActivityHeatmap);
