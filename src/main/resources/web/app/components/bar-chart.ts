// Stacked bar chart in SVG: one column per label, a hover tooltip per column, legend above the plot. Optional
// markers (vertical lines between or in columns, e.g. deploys); a click on a column fires column-click; total adds
// the column's sum to the tooltip.
import { LitElement, css, html, nothing, svg } from 'lit';
import { shared } from './shared';
import { niceBinary } from './line-chart';

export interface BarSeries {
  key: string;
  label: string;
  color: string;
}

export interface BarColumn {
  label: string;
  /** Long label for the tooltip. */
  title: string;
  values: Record<string, number>;
}

/** A vertical line at a position in columns (0 = left edge of the first column, columns.length = right edge). */
export interface BarMarker {
  position: number;
  label: string;
  color: string;
}

const HEIGHT = 180;
const PAD = { top: 8, right: 8, bottom: 22, left: 44 };
const GAP = 2;

export class BarChart extends LitElement {
  static properties = {
    columns: { attribute: false },
    series: { attribute: false },
    format: { attribute: false },
    markers: { attribute: false },
    height: { type: Number },
    clickable: { type: Boolean },
    total: { type: Boolean },
    binary: { type: Boolean },
    width: { state: true },
    hover: { state: true },
  };

  declare columns: BarColumn[];
  declare series: BarSeries[];
  declare format: (value: number) => string;
  declare markers: BarMarker[];
  declare height: number;
  declare clickable: boolean;
  /** Show the sum of the column in the tooltip (with two or more series). */
  declare total: boolean;
  /** Round the axis on powers of 1024 (bytes). */
  declare binary: boolean;
  declare width: number;
  declare hover: number | null;

  private resizeObserver = new ResizeObserver((entries) => {
    this.width = Math.max(200, Math.floor(entries[0].contentRect.width));
  });

  constructor() {
    super();
    this.columns = [];
    this.series = [];
    this.format = (v) => String(v);
    this.markers = [];
    this.height = HEIGHT;
    this.clickable = false;
    this.total = false;
    this.binary = false;
    this.width = 600;
    this.hover = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this.resizeObserver.observe(this);
  }

  disconnectedCallback() {
    this.resizeObserver.disconnect();
    super.disconnectedCallback();
  }

  static styles = [
    shared,
    css`
      :host {
        position: relative;
      }
      .legend {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-m);
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
        margin-bottom: var(--wa-space-xs);
      }
      .swatch {
        display: inline-block;
        width: 10px;
        height: 10px;
        border-radius: 2px;
        margin-right: 4px;
        vertical-align: -1px;
      }
      svg {
        display: block;
        overflow: visible;
      }
      .tick {
        font-size: 11px;
        fill: var(--wa-color-text-quiet);
        font-variant-numeric: tabular-nums;
      }
      .tooltip {
        position: absolute;
        pointer-events: none;
        background: var(--wa-color-surface-raised);
        border: var(--wa-border-width-s) solid var(--wa-color-surface-border);
        border-radius: var(--wa-border-radius-m);
        box-shadow: var(--wa-shadow-m);
        padding: var(--wa-space-xs) var(--wa-space-s);
        font-size: var(--wa-font-size-s);
        white-space: nowrap;
        z-index: 1;
      }
      .clickable rect.hit {
        cursor: pointer;
      }
      .marker {
        cursor: help;
      }
      .tooltip .row {
        display: flex;
        justify-content: space-between;
        gap: var(--wa-space-m);
      }
      .tooltip .row.total {
        border-top: var(--wa-border-width-s) solid var(--wa-color-surface-border);
        margin-top: 2px;
        padding-top: 2px;
      }
    `,
  ];

  render() {
    const { columns, series, width } = this;
    const HEIGHT = this.height;
    const plotW = width - PAD.left - PAD.right;
    const plotH = HEIGHT - PAD.top - PAD.bottom;
    const totals = columns.map((c) => series.reduce((sum, s) => sum + (c.values[s.key] ?? 0), 0));
    const top = Math.max(0, ...totals);
    const max = this.binary ? niceBinary(top) : niceMax(top);
    const step = columns.length ? plotW / columns.length : plotW;
    const barW = Math.max(2, Math.min(28, step * 0.7));
    const y = (v: number) => PAD.top + plotH - (v / max) * plotH;
    const ticks = [0, max / 2, max];
    // label every n-th column so the labels never collide
    const every = Math.max(1, Math.ceil(columns.length / Math.max(1, Math.floor(plotW / 56))));

    return html`
      ${series.length > 1
        ? html`<div class="legend">
            ${series.map((s) => html`<span><span class="swatch" style="background:${s.color}"></span>${s.label}</span>`)}
          </div>`
        : nothing}
      <svg width=${width} height=${HEIGHT} role="img" aria-label="Bar chart" class=${this.clickable ? 'clickable' : ''}
        @mouseleave=${() => (this.hover = null)}>
        ${ticks.map(
          (t) => svg`
            <line x1=${PAD.left} x2=${width - PAD.right} y1=${y(t)} y2=${y(t)}
              stroke=${t === 0 ? 'var(--dcd-axis)' : 'var(--dcd-grid)'} stroke-width="1"></line>
            <text class="tick" x=${PAD.left - 6} y=${y(t) + 4} text-anchor="end">${this.format(t)}</text>`,
        )}
        ${columns.map((c, i) => {
          const x = PAD.left + i * step + (step - barW) / 2;
          let acc = 0;
          const visible = series.filter((s) => (c.values[s.key] ?? 0) > 0);
          return svg`
            <g opacity=${this.hover == null || this.hover === i ? 1 : 0.55}>
              ${visible.map((s, j) => {
                const v = c.values[s.key];
                const top = y(acc + v);
                const h = Math.max(0, y(acc) - top - (j > 0 ? GAP : 0));
                acc += v;
                const isTop = j === visible.length - 1;
                return isTop
                  ? svg`<path d=${roundedTop(x, top, barW, h, Math.min(4, barW / 2, h))} fill=${s.color}></path>`
                  : svg`<rect x=${x} y=${top} width=${barW} height=${h} fill=${s.color}></rect>`;
              })}
            </g>
            ${i % every === 0
              ? svg`<text class="tick" x=${x + barW / 2} y=${HEIGHT - 6} text-anchor="middle">${c.label}</text>`
              : nothing}
            <rect class="hit" x=${PAD.left + i * step} y=${PAD.top} width=${step} height=${plotH} fill="transparent"
              @pointerenter=${() => (this.hover = i)} @click=${() => this.columnClick(i)}></rect>`;
        })}
        ${this.markers.map((m) => {
          const x = PAD.left + m.position * step;
          return svg`<g class="marker">
            <title>${m.label}</title>
            <line x1=${x} x2=${x} y1=${PAD.top} y2=${PAD.top + plotH} stroke=${m.color} stroke-width="2"
              stroke-dasharray="4 3"></line>
            <path d="M${x - 5},${PAD.top - 2} h10 l-5,7 z" fill=${m.color}></path>
            <rect x=${x - 5} y=${PAD.top - 2} width="10" height=${plotH + 2} fill="transparent"></rect>
          </g>`;
        })}
      </svg>
      ${this.hover != null ? this.renderTooltip(this.hover, step, y(totals[this.hover]), totals[this.hover]) : nothing}
    `;
  }

  private columnClick(index: number) {
    if (!this.clickable) return;
    this.dispatchEvent(new CustomEvent('column-click', { detail: { index }, bubbles: true, composed: true }));
  }

  private renderTooltip(i: number, step: number, top: number, total: number) {
    const c = this.columns[i];
    const left = PAD.left + i * step + step / 2;
    const offset = this.series.length > 1 ? 28 : 0;
    // centered over the column, but kept inside the chart near its edges (narrow screens)
    const shift = left < this.width / 4 ? '0' : left > (this.width * 3) / 4 ? '-100%' : '-50%';
    return html`<div class="tooltip"
      style="left:${left}px; top:${top + offset - 6}px; transform: translate(${shift}, -100%)">
      <strong>${c.title}</strong>
      ${this.series.map(
        (s) => html`<div class="row">
          <span><span class="swatch" style="background:${s.color}"></span>${s.label}</span>
          <span class="num">${this.format(c.values[s.key] ?? 0)}</span>
        </div>`,
      )}
      ${this.total && this.series.length > 1
        ? html`<div class="row total"><strong>Total</strong><strong class="num">${this.format(total)}</strong></div>`
        : nothing}
    </div>`;
  }
}

/** Rounds the axis maximum up to 1, 2 or 5 times a power of ten. */
function niceMax(value: number): number {
  if (value <= 0) return 1;
  const power = 10 ** Math.floor(Math.log10(value));
  for (const m of [1, 2, 5, 10]) if (m * power >= value) return m * power;
  return 10 * power;
}

/** Bar with rounded top corners, anchored flat on its base. */
function roundedTop(x: number, y: number, w: number, h: number, r: number): string {
  if (h <= 0) return '';
  r = Math.max(0, r);
  return `M${x},${y + h} V${y + r} Q${x},${y} ${x + r},${y} H${x + w - r} Q${x + w},${y} ${x + w},${y + r} V${y + h} Z`;
}

customElements.define('dcd-bar-chart', BarChart);
