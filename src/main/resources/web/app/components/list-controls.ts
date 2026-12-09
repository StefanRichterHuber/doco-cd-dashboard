// Sorting and filtering of tables: sortable column headers, a "Show" select whose options come in pairs (managed /
// not managed ...), a "Labels" select of the containers' labels, and the choices kept in localStorage so they survive
// a reload.
import { html, nothing } from 'lit';

export interface Sort {
  key: string;
  desc: boolean;
}

/** A filter option; options of the same group exclude each other (e.g. healthy and unhealthy). */
export interface ShowOption<T> {
  value: string;
  label: string;
  group: string;
  test: (row: T) => boolean;
}

/** A value kept under dcd.<key>; fallback when there is none or it cannot be read. */
export function stored<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(`dcd.${key}`);
    return raw == null ? fallback : (JSON.parse(raw) as T);
  } catch {
    return fallback;
  }
}

export function store(key: string, value: unknown) {
  try {
    window.localStorage.setItem(`dcd.${key}`, JSON.stringify(value));
  } catch {
    // private mode or full: the choice just does not survive a reload
  }
}

/** The next sort after a click on the column key: ascending first, then descending. */
export function nextSort(current: Sort, key: string): Sort {
  return current.key === key ? { key, desc: !current.desc } : { key, desc: false };
}

/** A column header that sorts by key on click, with an arrow on the current sort column. */
export function sortHeader(label: string, key: string, sort: Sort, onSort: (key: string) => void, cls = '',
  title = '') {
  const active = sort.key === key;
  return html`<th class=${cls} title=${title}
    aria-sort=${active ? (sort.desc ? 'descending' : 'ascending') : 'none'}>
    <button class="sort ${active ? 'active' : ''}" @click=${() => onSort(key)}>${label}${active
      ? html`<span class="arrow" aria-hidden="true">${sort.desc ? '▼' : '▲'}</span>`
      : nothing}</button>
  </th>`;
}

/**
 * The sort as a "Sort by" select of the sortable columns (key, label) and a button for the direction: for narrow
 * screens, where table.cards hides the column headers (shared.ts shows .sort-control only there).
 */
export function sortSelect(columns: [string, string][], sort: Sort, onSort: (sort: Sort) => void) {
  return html`<span class="sort-control">
    <wa-select size="s" label="Sort by" value=${sort.key}
      @change=${(e: Event) => {
        const key = (e.target as any).value;
        if (key && key !== sort.key) onSort({ key, desc: false });
      }}>
      ${columns.map(([key, label]) => html`<wa-option value=${key}>${label}</wa-option>`)}
    </wa-select>
    <wa-button size="s" appearance="outlined" @click=${() => onSort({ key: sort.key, desc: !sort.desc })}
      title=${sort.desc ? 'Descending, click for ascending' : 'Ascending, click for descending'}
      aria-label=${sort.desc ? 'Descending' : 'Ascending'}>${sort.desc ? '▼' : '▲'}</wa-button>
  </span>`;
}

/**
 * The rows that pass the chosen options: within a group any chosen option may match, every group with a choice must
 * match. A group with all its options chosen does not narrow anything.
 */
export function applyShow<T>(rows: T[], options: ShowOption<T>[], chosen: string[]): T[] {
  const groups = new Map<string, ShowOption<T>[]>();
  options
    .filter((o) => chosen.includes(o.value))
    .forEach((o) => groups.set(o.group, [...(groups.get(o.group) ?? []), o]));
  const active = [...groups.entries()]
    .filter(([g, picked]) => picked.length < options.filter((o) => o.group === g).length)
    .map(([, picked]) => picked);
  return rows.filter((r) => active.every((picked) => picked.some((o) => o.test(r))));
}

/** A "Show" select with the options; chosen are their values. */
export function showSelect<T>(options: ShowOption<T>[], chosen: string[], onChange: (values: string[]) => void) {
  return html`<wa-select size="s" label="Show" multiple with-clear placeholder="All" max-options-visible="2"
    .value=${chosen}
    @change=${(e: Event) => {
      const v = (e.target as any).value;
      onChange(Array.isArray(v) ? v : v ? [v] : []);
    }}>
    ${options.map((o) => html`<wa-option value=${o.value}>${o.label}</wa-option>`)}
  </wa-select>`;
}

/**
 * Compares by the value of key, empty values (null, undefined, '') always last whatever the direction; ties by
 * tie.
 */
export function compareBy<T>(value: (row: T) => string | number | null | undefined, desc: boolean,
  tie: (a: T, b: T) => number) {
  return (a: T, b: T) => {
    const x = value(a);
    const y = value(b);
    const xe = x == null || x === '';
    const ye = y == null || y === '';
    if (xe || ye) return xe && ye ? tie(a, b) : xe ? 1 : -1;
    const c = typeof x === 'number' && typeof y === 'number' ? x - y
      : String(x).localeCompare(String(y), undefined, { numeric: true, sensitivity: 'base' });
    return c !== 0 ? (desc ? -c : c) : tie(a, b);
  };
}

/** A label of the listed containers: its name and the values to offer (none when there are too many to list). */
export interface LabelChoice {
  name: string;
  values: string[];
}

/** Compose puts these on every container, and the project and service are shown anyway. */
const UNFILTERED_LABELS = /^com\.docker\.compose\./;
/** A label with more distinct values (or a longer one) is offered by name only. */
const MAX_LABEL_VALUES = 12;
const MAX_LABEL_VALUE_LENGTH = 60;
/** What the server sends instead of a secret-looking value (InstanceMonitor.mask): such labels go by name only. */
const MASKED_VALUE = '••••••';

/**
 * The labels of the rows (each row one or more label sets, e.g. a project's containers), by name. Their values are
 * listed when there is just one, or when they are few and short and one of them is shared by rows: values that differ
 * on every row (timestamps, commits, the project's own name) would only make the list long. Masked labels are
 * offered by name only.
 */
export function labelChoices(rows: (Record<string, string> | undefined)[][]): LabelChoice[] {
  // label name -> value -> rows carrying it
  const seen = new Map<string, Map<string, Set<number>>>();
  rows.forEach((sets, row) => sets.forEach((labels) => Object.entries(labels ?? {})
    .filter(([name]) => !UNFILTERED_LABELS.test(name))
    .forEach(([name, value]) => {
      const values = seen.get(name) ?? new Map<string, Set<number>>();
      seen.set(name, values.set(value, (values.get(value) ?? new Set()).add(row)));
    })));
  return [...seen.entries()]
    .sort(([a], [b]) => a.localeCompare(b))
    .map(([name, values]) => {
      const list = [...values.keys()].sort((a, b) => a.localeCompare(b, undefined, { numeric: true }));
      const listed = !values.has(MASKED_VALUE) && (list.length === 1 || (list.length <= MAX_LABEL_VALUES
        && list.every((x) => x.length <= MAX_LABEL_VALUE_LENGTH)
        && [...values.values()].some((r) => r.size > 1)));
      return { name, values: listed ? list : [] };
    });
}

/** Option values: the label name for "any value", name=value (value URI-encoded) for one value. */
function labelOption(name: string, value?: string) {
  return value == null ? name : `${name}=${encodeURIComponent(value)}`;
}

/** The option values the choices offer: by name unless there is just one value, then each value. */
function labelOptions(choices: LabelChoice[]): string[] {
  return choices.flatMap((c) => [
    ...(c.values.length === 1 ? [] : [labelOption(c.name)]),
    ...c.values.map((v) => labelOption(c.name, v)),
  ]);
}

/** The chosen option values that the choices still offer (a stored choice may name a label that is gone). */
export function offeredLabels(choices: LabelChoice[], chosen: string[]): string[] {
  const offered = new Set(labelOptions(choices));
  return chosen.filter((c) => offered.has(c));
}

/**
 * A test of one label set against the chosen option values: options of the same label name may match any of them,
 * every chosen label name must match.
 */
export function labelTest(chosen: string[]): (labels: Record<string, string> | undefined) => boolean {
  const byName = new Map<string, Set<string> | null>();
  chosen.forEach((c) => {
    const eq = c.indexOf('=');
    const name = eq < 0 ? c : c.substring(0, eq);
    if (eq < 0 || byName.get(name) === null) {
      byName.set(name, null); // any value
    } else {
      byName.set(name, (byName.get(name) ?? new Set()).add(decodeURIComponent(c.substring(eq + 1))));
    }
  });
  return (labels) => [...byName.entries()].every(([name, values]) =>
    labels != null && Object.hasOwn(labels, name) && (values == null || values.has(labels[name])));
}

/**
 * A "Labels" select offering the choices: a label name for any value, below it its listed values (indented); a label
 * with one value only as name = value. Chosen are option values. Nothing when there are no labels.
 */
export function labelSelect(choices: LabelChoice[], chosen: string[], onChange: (values: string[]) => void) {
  if (choices.length === 0) return nothing;
  return html`<wa-select size="s" label="Labels" multiple with-clear placeholder="Any" max-options-visible="2"
    class="labels-select" .value=${offeredLabels(choices, chosen)}
    @change=${(e: Event) => {
      const v = (e.target as any).value;
      onChange(Array.isArray(v) ? v : v ? [v] : []);
    }}>
    ${choices.map((c) => c.values.length === 1
      ? html`<wa-option value=${labelOption(c.name, c.values[0])} .label=${`${c.name}=${c.values[0]}`}
          >${c.name} <span class="label-value">= ${c.values[0] || '""'}</span></wa-option>`
      : html`<wa-option value=${labelOption(c.name)} .label=${c.name}
          >${c.name}${c.values.length ? html` <span class="label-value">any value</span>` : nothing}</wa-option>
        ${c.values.map((v) => html`<wa-option class="label-value-option" value=${labelOption(c.name, v)}
          .label=${`${c.name}=${v}`}><span class="label-value">= ${v || '""'}</span></wa-option>`)}`)}
  </wa-select>`;
}
