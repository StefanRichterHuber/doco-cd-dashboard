// Line chart in SVG for time series (Prometheus): one line per series, a gap where a value is missing, a crosshair
// with every series' value on hover, a legend for two or more series, labels at the line ends for up to four, and a
// table of last, average and maximum per series (with anything slotted, e.g. the query, below it). Colors follow the
// series' position: the eight --dcd-cat-* slots, then --dcd-neutral (never a generated hue).
// stacked: the series are parts of a whole, drawn as areas on top of each other (the first at the bottom), so the top
// edge is the total; a missing value counts as 0 unless all series miss it. Tooltip and table then add the total.
import { LitElement, css, html, nothing, svg } from 'lit';
import { shared } from './shared';

export interface LineSeries {
  label: string;
  values: (number | null)[];
}

const SLOTS = 8;
const PAD = { top: 10, right: 12, bottom: 22, left: 56 };
const LABEL_SPACE = 84;
const dayTime = new Intl.DateTimeFormat(undefined, { weekday: 'short', hour: '2-digit', minute: '2-digit' });
const hourMinute = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });
const full = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });

export function seriesColor(index: number): string {
  return index < SLOTS ? `var(--dcd-cat-${index + 1})` : 'var(--dcd-neutral)';
}

export class LineChart extends LitElement {
  static properties = {
    columns: { attribute: false },
    series: { attribute: false },
    format: { attribute: false },
    binary: { type: Boolean },
    stacked: { type: Boolean },
    height: { type: Number },
    width: { state: true },
    hover: { state: true },
    focus: { state: true },
  };

  declare columns: string[];
  declare series: LineSeries[];
  declare format: (value: number | null | undefined) => string;
  /** Round the axis on powers of 1024 (bytes), so the ticks read 4 GB rather than 3.7 GB. */
  declare binary: boolean;
  declare stacked: boolean;
  declare height: number;
  declare width: number;
  declare hover: number | null;
  declare focus: number | null;

  private resizeObserver = new ResizeObserver((entries) => {
    this.width = Math.max(240, Math.floor(entries[0].contentRect.width));
  });

  constructor() {
    super();
    this.columns = [];
    this.series = [];
    this.format = (v) => (v == null ? '–' : String(v));
    this.binary = false;
    this.stacked = false;
    this.height = 180;
    this.width = 600;
    this.hover = null;
    this.focus = null;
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
        display: block;
        position: relative;
      }
      .legend {
        display: flex;
        flex-wrap: wrap;
        gap: var(--wa-space-2xs) var(--wa-space-m);
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
        margin-bottom: var(--wa-space-xs);
      }
      .legend span[data-i] {
        cursor: default;
      }
      .swatch {
        display: inline-block;
        width: 12px;
        height: 2px;
        border-radius: 1px;
        margin-right: 4px;
        vertical-align: 3px;
      }
      :host([stacked]) .swatch {
        height: 8px;
        border-radius: 2px;
        vertical-align: 0;
      }
      .tooltip .total,
      tr.total td {
        border-top: var(--wa-border-width-s) solid var(--wa-color-surface-border);
        font-weight: var(--wa-font-weight-semibold);
      }
      svg {
        display: block;
        overflow: visible;
      }
      .tick,
      .end {
        font-size: 11px;
        fill: var(--wa-color-text-quiet);
        font-variant-numeric: tabular-nums;
      }
      .end {
        fill: var(--wa-color-text-normal);
      }
      .tooltip {
        position: absolute;
        top: 0;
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
      .tooltip .row {
        display: flex;
        justify-content: space-between;
        gap: var(--wa-space-m);
      }
      table.values {
        font-size: var(--wa-font-size-s);
      }
      wa-details::part(header) {
        padding: var(--wa-space-2xs) 0;
        font-size: var(--wa-font-size-s);
        color: var(--wa-color-text-quiet);
      }
      wa-details::part(content) {
        padding: 0 0 var(--wa-space-s);
      }
    `,
  ];

  /** Lowest and highest of the values (0 is always in range when all values are positive). */
  private extent(lists: (number | null)[][]): [number, number] {
    let lo = Infinity;
    let hi = -Infinity;
    for (const values of lists) {
      for (const v of values) {
        if (v == null) continue;
        lo = Math.min(lo, v);
        hi = Math.max(hi, v);
      }
    }
    if (lo === Infinity) return [0, 1];
    const nice = (v: number) => (this.binary ? niceBinary(v) : niceMax(v));
    const max = nice(Math.max(0, hi));
    const min = lo >= 0 ? 0 : -nice(-lo);
    return [min, max === min ? min + 1 : max];
  }

  render() {
    const { columns, series, width } = this;
    const height = this.height;
    const labelled = series.length >= 2 && series.length <= 4;
    const right = PAD.right + (labelled ? LABEL_SPACE : 0);
    const plotW = width - PAD.left - right;
    const plotH = height - PAD.top - PAD.bottom;
    const stack = this.stacked ? stackUp(series) : null;
    const [min, max] = this.extent(stack ? [...stack.tops, ...stack.bases] : series.map((s) => s.values));
    const n = columns.length;
    const x = (i: number) => PAD.left + (n <= 1 ? plotW / 2 : (i / (n - 1)) * plotW);
    const y = (v: number) => PAD.top + plotH - ((v - min) / (max - min)) * plotH;
    const ticks = min < 0 ? [min, 0, max] : [0, max / 2, max];
    const span = n > 1 ? new Date(columns[n - 1]).getTime() - new Date(columns[0]).getTime() : 0;
    const tickFormat = span > 36 * 3600_000 ? dayTime : hourMinute;
    const every = Math.max(1, Math.ceil(n / Math.max(1, Math.floor(plotW / 72))));

    return html`
      ${series.length >= 2
        ? html`<div class="legend" @mouseleave=${() => (this.focus = null)}>
            ${series.slice(0, SLOTS).map(
              (s, i) => html`<span data-i=${i} @mouseenter=${() => (this.focus = i)}>
                <span class="swatch" style="background:${seriesColor(i)}"></span>${s.label}</span>`,
            )}
            ${series.length > SLOTS
              ? html`<span><span class="swatch" style="background:var(--dcd-neutral)"></span>${series.length - SLOTS} more</span>`
              : nothing}
          </div>`
        : nothing}
      <svg width=${width} height=${height} role="img" aria-label="Line chart"
        @mousemove=${(e: MouseEvent) => this.track(e, plotW)} @mouseleave=${() => (this.hover = null)}>
        ${ticks.map(
          (t) => svg`
            <line x1=${PAD.left} x2=${width - right} y1=${y(t)} y2=${y(t)}
              stroke=${t === 0 ? 'var(--dcd-axis)' : 'var(--dcd-grid)'} stroke-width="1"></line>
            <text class="tick" x=${PAD.left - 6} y=${y(t) + 4} text-anchor="end">${this.format(t)}</text>`,
        )}
        ${columns.map((c, i) =>
          i % every === 0
            ? svg`<text class="tick" x=${x(i)} y=${height - 6} text-anchor="middle">${tickFormat.format(new Date(c))}</text>`
            : nothing,
        )}
        ${stack
          ? series.map((_, i) => {
              const dimmed = this.focus != null && this.focus !== i;
              // the band, then its top edge in the surface color: a thin gap to the band above
              return svg`<g opacity=${dimmed ? 0.25 : 1}>
                <path d=${area(stack.tops[i], stack.bases[i], x, y)} fill=${seriesColor(i)} fill-opacity="0.85"></path>
                <path d=${path(stack.tops[i], x, y)} fill="none" stroke="var(--wa-color-surface-default)"
                  stroke-width="1" stroke-linejoin="round"></path>
              </g>`;
            })
          : nothing}
        ${[...series.keys()].reverse().filter(() => !stack).map((i) => {
          const s = series[i];
          const dimmed = this.focus != null && this.focus !== i;
          return svg`<g opacity=${dimmed ? 0.2 : 1}>
            <path d=${path(s.values, x, y)} fill="none" stroke=${seriesColor(i)} stroke-width="2"
              stroke-linejoin="round" stroke-linecap="round"></path>
            ${s.values.map((v, j) =>
              v != null && s.values[j - 1] == null && s.values[j + 1] == null
                ? svg`<circle cx=${x(j)} cy=${y(v)} r="2.5" fill=${seriesColor(i)}></circle>`
                : nothing,
            )}
          </g>`;
        })}
        ${labelled
          ? this.endLabels(
              // a line's label at its end; a band's in the middle of its end
              (i, j) => (stack ? (y(stack.tops[i][j]!) + y(stack.bases[i][j]!)) / 2 : y(series[i].values[j]!)),
              width - right, PAD.top, PAD.top + plotH)
          : nothing}
        ${this.hover != null
          ? svg`<line x1=${x(this.hover)} x2=${x(this.hover)} y1=${PAD.top} y2=${PAD.top + plotH}
              stroke="var(--dcd-axis)" stroke-width="1"></line>
            ${series.map((s, i) => {
              const v = stack ? (s.values[this.hover!] == null ? null : stack.tops[i][this.hover!]) : s.values[this.hover!];
              return v == null
                ? nothing
                : svg`<circle cx=${x(this.hover!)} cy=${y(v)} r="4" fill=${seriesColor(i)}
                    stroke="var(--wa-color-surface-default)" stroke-width="2"></circle>`;
            })}`
          : nothing}
      </svg>
      ${this.hover != null ? this.tooltip(this.hover, x(this.hover), plotW, stack?.totals ?? null) : nothing}
      ${series.length
        ? html`<wa-details summary="Values and query" appearance="plain">${this.table(stack?.totals ?? null)}<slot></slot></wa-details>`
        : nothing}
    `;
  }

  /** The column under the mouse. */
  private track(e: MouseEvent, plotW: number) {
    const n = this.columns.length;
    if (n === 0) return;
    const rect = (e.currentTarget as SVGElement).getBoundingClientRect();
    const ratio = (e.clientX - rect.left - PAD.left) / plotW;
    this.hover = ratio < -0.02 || ratio > 1.02 ? null : Math.min(n - 1, Math.max(0, Math.round(ratio * (n - 1))));
  }

  /** Series names at the end of their lines (or bands), pushed apart so they never overlap. */
  private endLabels(yAt: (i: number, j: number) => number, plotRight: number, top: number, bottom: number) {
    const ends = this.series
      .map((s, i) => {
        const j = lastIndex(s.values);
        return j < 0 ? null : { i, label: s.label, y: yAt(i, j) };
      })
      .filter((e): e is { i: number; label: string; y: number } => e != null)
      .sort((a, b) => a.y - b.y);
    // push apart downwards, then back up where the last ones ran past the bottom of the plot
    for (let k = 1; k < ends.length; k++) ends[k].y = Math.max(ends[k].y, ends[k - 1].y + 13);
    if (ends.length) ends[ends.length - 1].y = Math.min(ends[ends.length - 1].y, bottom - 4);
    for (let k = ends.length - 2; k >= 0; k--) ends[k].y = Math.max(top + 4, Math.min(ends[k].y, ends[k + 1].y - 13));
    return ends.map(
      (e) => svg`<text class="end" x=${plotRight + 6} y=${e.y + 4}>${truncate(e.label, 13)}<title>${e.label}</title></text>`,
    );
  }

  private tooltip(i: number, left: number, plotW: number, totals: (number | null)[] | null) {
    const rows = this.series
      .map((s, k) => ({ k, label: s.label, v: s.values[i] }))
      .filter((r) => r.v != null)
      // stacked: in the order of the bands, top first; else the largest first
      .sort((a, b) => (totals ? b.k - a.k : b.v! - a.v!));
    const shown = rows.slice(0, 10);
    const flip = left > PAD.left + plotW * 0.6;
    return html`<div class="tooltip" style="${flip ? `right:${this.width - left + 12}px` : `left:${left + 12}px`}">
      <strong>${full.format(new Date(this.columns[i]))}</strong>
      ${shown.map(
        (r) => html`<div class="row">
          <span><span class="swatch" style="background:${seriesColor(r.k)}"></span>${r.label}</span>
          <span class="num">${this.format(r.v)}</span>
        </div>`,
      )}
      ${rows.length > shown.length ? html`<div class="muted">${rows.length - shown.length} more</div>` : nothing}
      ${totals && totals[i] != null
        ? html`<div class="row total"><span>Total</span><span class="num">${this.format(totals[i])}</span></div>`
        : nothing}
      ${rows.length === 0 ? html`<div class="muted">No value</div>` : nothing}
    </div>`;
  }

  private table(totals: (number | null)[] | null) {
    const cells = (values: (number | null)[]) => {
      const present = values.filter((v): v is number => v != null);
      const j = lastIndex(values);
      return html`<td class="right num">${this.format(j < 0 ? null : values[j])}</td>
        <td class="right num">${this.format(present.length ? present.reduce((a, b) => a + b, 0) / present.length : null)}</td>
        <td class="right num">${this.format(present.length ? Math.max(...present) : null)}</td>`;
    };
    return html`<table class="values">
      <thead><tr><th>Series</th><th class="right">Last</th><th class="right">Average</th><th class="right">Maximum</th></tr></thead>
      <tbody>
        ${this.series.map(
          (s, i) => html`<tr><td><span class="swatch" style="background:${seriesColor(i)}"></span>${s.label}</td>${cells(s.values)}</tr>`,
        )}
        ${totals ? html`<tr class="total"><td>Total</td>${cells(totals)}</tr>` : nothing}
      </tbody>
    </table>`;
  }
}

/** SVG path of a series; a missing value ends the current segment. */
function path(values: (number | null)[], x: (i: number) => number, y: (v: number) => number): string {
  let d = '';
  let open = false;
  values.forEach((v, i) => {
    if (v == null) {
      open = false;
      return;
    }
    d += `${open ? 'L' : 'M'}${x(i).toFixed(1)},${y(v).toFixed(1)}`;
    open = true;
  });
  return d;
}

/**
 * The series stacked in their order: per series the lower (bases) and upper (tops) edge of its band, and the total.
 * A column where every series misses its value stays a gap; otherwise a missing value counts as 0.
 */
function stackUp(series: LineSeries[]) {
  const n = Math.max(0, ...series.map((s) => s.values.length));
  const tops: (number | null)[][] = series.map(() => new Array(n).fill(null));
  const bases: (number | null)[][] = series.map(() => new Array(n).fill(null));
  const totals: (number | null)[] = new Array(n).fill(null);
  for (let j = 0; j < n; j++) {
    if (series.every((s) => s.values[j] == null)) continue;
    let sum = 0;
    series.forEach((s, i) => {
      bases[i][j] = sum;
      sum += s.values[j] ?? 0;
      tops[i][j] = sum;
    });
    totals[j] = sum;
  }
  return { tops, bases, totals };
}

/** SVG path of a band between two edges: along the top, back along the base; a gap ends a piece. */
function area(tops: (number | null)[], bases: (number | null)[], x: (i: number) => number, y: (v: number) => number) {
  let d = '';
  let start = -1;
  const close = (end: number) => {
    if (start < 0) return;
    // a single column has no width: draw it 4 px wide so the value is still visible (as a line draws a dot)
    const w = end === start ? 2 : 0;
    let piece = '';
    for (let k = start; k <= end; k++) piece += `${k === start ? 'M' : 'L'}${(x(k) - (k === start ? w : 0)).toFixed(1)},${y(tops[k]!).toFixed(1)}`;
    if (w) piece += `L${(x(end) + w).toFixed(1)},${y(tops[end]!).toFixed(1)}L${(x(end) + w).toFixed(1)},${y(bases[end]!).toFixed(1)}`;
    for (let k = end; k >= start; k--) piece += `L${(x(k) - (k === start ? w : 0)).toFixed(1)},${y(bases[k]!).toFixed(1)}`;
    d += piece + 'Z';
    start = -1;
  };
  tops.forEach((t, j) => {
    if (t == null) close(j - 1);
    else if (start < 0) start = j;
  });
  close(tops.length - 1);
  return d;
}

function lastIndex(values: (number | null)[]): number {
  for (let i = values.length - 1; i >= 0; i--) if (values[i] != null) return i;
  return -1;
}

function truncate(text: string, max: number): string {
  return text.length > max ? text.slice(0, max - 1) + '…' : text;
}

/** Rounds a byte value up to a nice number in its unit (KB, MB, GB, ... of 1024). */
/** Rounds the axis maximum up on powers of 1024 (bytes), to 1, 2 or 5 times a power of ten of that unit. */
export function niceBinary(value: number): number {
  if (value <= 0) return 1;
  const unit = 1024 ** Math.max(0, Math.floor(Math.log(value) / Math.log(1024)));
  return niceMax(value / unit) * unit;
}

/** Rounds the axis maximum up to 1, 2 or 5 times a power of ten. */
function niceMax(value: number): number {
  if (value <= 0) return 1;
  const power = 10 ** Math.floor(Math.log10(value));
  for (const m of [1, 2, 5, 10]) if (m * power >= value) return m * power;
  return 10 * power;
}

customElements.define('dcd-line-chart', LineChart);
