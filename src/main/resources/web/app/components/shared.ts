// Styles and status mappings shared by the components.
import { css } from 'lit';
import type { Container, Project } from '../api';

export const shared = css`
  :host {
    display: block;
  }
  h2 {
    font-size: var(--wa-font-size-m);
    font-weight: var(--wa-font-weight-semibold);
    margin: 0;
  }
  h1 {
    font-size: var(--wa-font-size-xl);
    margin: 0 0 var(--wa-space-m);
    display: flex;
    align-items: center;
    gap: var(--wa-space-s);
    flex-wrap: wrap;
  }
  .muted {
    color: var(--wa-color-text-quiet);
  }
  .small {
    font-size: var(--wa-font-size-s);
  }
  .num {
    font-variant-numeric: tabular-nums;
  }
  .mono {
    font-family: var(--wa-font-family-code);
    font-size: 0.92em;
  }
  a {
    color: var(--wa-color-text-link);
    text-decoration: none;
  }
  a:hover {
    text-decoration: underline;
  }
  wa-card {
    width: 100%;
  }
  .empty {
    color: var(--wa-color-text-quiet);
    padding: var(--wa-space-m) 0;
    text-align: center;
  }
  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--wa-space-s);
    flex-wrap: wrap;
    margin-bottom: var(--wa-space-s);
  }
  .stack {
    display: flex;
    flex-direction: column;
    gap: var(--wa-space-l);
  }
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(min(280px, 100%), 1fr));
    gap: var(--wa-space-m);
  }
  .scroll {
    overflow-x: auto;
  }
  table {
    width: 100%;
    border-collapse: collapse;
    font-size: var(--wa-font-size-s);
  }
  th {
    text-align: left;
    font-weight: var(--wa-font-weight-semibold);
    color: var(--wa-color-text-quiet);
    border-bottom: var(--wa-border-width-s) solid var(--wa-color-surface-border);
    padding: var(--wa-space-xs) var(--wa-space-s);
    white-space: nowrap;
  }
  td {
    border-bottom: var(--wa-border-width-s) solid var(--wa-color-surface-border);
    padding: var(--wa-space-xs) var(--wa-space-s);
    vertical-align: top;
  }
  td.right,
  th.right {
    text-align: right;
    white-space: nowrap;
  }
  /* sortable column header (list-controls.ts) */
  th button.sort {
    all: unset;
    cursor: pointer;
    border-radius: var(--wa-border-radius-s);
  }
  th button.sort:hover,
  th button.sort.active {
    color: var(--wa-color-text-normal);
  }
  th button.sort:focus-visible {
    outline: var(--wa-focus-ring);
  }
  th button.sort .arrow {
    font-size: 0.7em;
    margin-left: 4px;
  }
  td.nowrap {
    white-space: nowrap;
  }
  /* break-word (not anywhere): long paths may still break, but do not shrink table columns to a few letters */
  .wrap {
    overflow-wrap: break-word;
  }
  .actions {
    display: flex;
    gap: var(--wa-space-2xs);
    justify-content: flex-end;
    flex-wrap: wrap;
  }
  .toolbar {
    display: flex;
    gap: var(--wa-space-s);
    align-items: end;
    flex-wrap: wrap;
    margin-bottom: var(--wa-space-m);
  }
  /* Labels select (list-controls.ts): label names are long */
  /* "Sort by" (list-controls.ts sortSelect): only where table.cards hides the sortable column headers */
  .sort-control {
    display: none;
    align-items: end;
    gap: var(--wa-space-2xs);
  }
  wa-select.labels-select {
    width: 24rem;
    max-width: 100%;
    --tag-max-size: 26ch;
  }
  wa-select.labels-select wa-option::part(label) {
    overflow-wrap: anywhere;
  }
  wa-select.labels-select .label-value {
    opacity: 0.7; /* quieter than the name, readable on the highlighted option too */
  }
  wa-select.labels-select wa-option.label-value-option {
    padding-inline-start: var(--wa-space-l);
  }
  /* phones: tighter spacing, smaller cards' padding */
  @media (max-width: 600px) {
    h1 {
      font-size: var(--wa-font-size-l);
    }
    .stack {
      gap: var(--wa-space-m);
    }
    wa-card {
      --spacing: var(--wa-space-m);
    }
  }
  /* narrow screens (the width at which the side navigation becomes a drawer, styles.css) */
  @media (max-width: 800px) {
    .sort-control {
      display: inline-flex;
    }
    /* A table with class "cards" shows each row as a block instead of a wide row: its cells flow side by side; a
       cell with data-label gets a line of its own headed by that label, one with class "full" without a label. */
    table.cards > thead {
      display: none;
    }
    table.cards,
    table.cards > tbody {
      display: block;
    }
    table.cards > tbody > tr {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--wa-space-3xs) var(--wa-space-s);
      padding: var(--wa-space-xs) 0;
      border-bottom: var(--wa-border-width-s) solid var(--wa-color-surface-border);
    }
    table.cards > tbody > tr > td {
      border-bottom: none;
      padding: 0;
      text-align: left;
    }
    table.cards > tbody > tr > td[data-label],
    table.cards > tbody > tr > td.full,
    table.cards > tbody > tr > td[colspan] {
      flex: 1 1 100%;
    }
    /* e.g. the name: takes the room left on its line, so what follows (a state badge) sits at the right */
    table.cards > tbody > tr > td.grow {
      flex: 1 1 auto;
    }
    /* cells on the first line, before the others (e.g. an actions menu that comes last in the row) */
    table.cards > tbody > tr > td.lead {
      order: -1;
    }
    /* a labelled cell that stays on the line with its neighbours */
    table.cards > tbody > tr > td[data-label].inline {
      flex: 0 1 auto;
    }
    table.cards > tbody > tr > td[data-label]::before {
      content: attr(data-label) ': ';
      color: var(--wa-color-text-quiet);
      font-family: var(--wa-font-family-body);
    }
    table.cards .actions {
      justify-content: flex-start;
    }
  }
`;

/** wa-badge variant of a run status. */
export const RUN_VARIANT: Record<string, string> = {
  accepted: 'neutral',
  running: 'brand',
  succeeded: 'success',
  failed: 'danger',
  skipped: 'warning',
};

/** wa-badge variant of a connection or repository state. */
export const STATE_VARIANT: Record<string, string> = {
  UP: 'success',
  DEGRADED: 'warning',
  DOWN: 'danger',
  UNKNOWN: 'neutral',
};

export const STATE_LABEL: Record<string, string> = {
  UP: 'Up',
  DEGRADED: 'Degraded',
  DOWN: 'Down',
  UNKNOWN: 'Unknown',
};

/** wa-badge variant of a container state (docker ps). */
export function containerVariant(state: string | undefined, health: string | undefined): string {
  if (health === 'unhealthy') return 'danger';
  switch (state) {
    case 'running':
      return health === 'starting' ? 'warning' : 'success';
    case 'restarting':
    case 'paused':
    case 'created':
      return 'warning';
    case 'exited':
    case 'dead':
      return 'danger';
    default:
      return 'neutral';
  }
}

/** Badge of a project: from its services, with scheduled job containers counted apart (they exit between runs). */
export function projectBadge(p: Project): { variant: string; label: string } {
  const jobs = p.jobs === 1 ? '1 job' : `${p.jobs} jobs`;
  const failed = p.jobsFailed === 1 ? 'job failed' : `${p.jobsFailed} jobs failed`;
  const services =
    p.servicesRunning === p.services ? `running(${p.services})`
    : p.servicesRunning === 0 ? `stopped(${p.services})`
    : `running(${p.servicesRunning} of ${p.services})`;
  const withJobs = (label: string) =>
    p.jobsFailed > 0 ? `${label} · ${failed}` : p.jobs > 0 ? `${label} + ${jobs}` : label;
  switch (p.state) {
    case 'RUNNING':
      return { variant: 'success', label: withJobs(services) };
    case 'IDLE':
      return { variant: 'success', label: p.jobs === 1 ? 'scheduled job' : `${p.jobs} scheduled jobs` };
    case 'DEGRADED':
      return { variant: 'warning', label: p.services === 0 ? failed : withJobs(services) };
    case 'RETIRED':
      return { variant: 'neutral', label: withJobs(`retired(${p.retired})`) };
    case 'STOPPED':
      return { variant: 'danger', label: withJobs(services) };
    default:
      return { variant: 'neutral', label: p.status ?? 'unknown' };
  }
}

/** Badge of a container; a scheduled job container that exited with code 0 completed its run. */
export function containerBadge(c: Container): { variant: string; label: string } {
  if (c.job) {
    switch (c.state) {
      case 'running':
        return { variant: 'brand', label: 'job running' };
      case 'created':
        return { variant: 'neutral', label: 'job, not run yet' };
      case 'exited':
        return c.exitCode === 0 || c.exitCode == null
          ? { variant: 'success', label: 'job completed' }
          : { variant: 'danger', label: 'job failed' };
      default:
        return { variant: 'danger', label: `job ${c.state ?? 'unknown'}` };
    }
  }
  if (c.retired) return { variant: 'neutral', label: 'retired' };
  return {
    variant: containerVariant(c.state, c.health),
    label: [c.state, c.health].filter(Boolean).join(', ') || 'unknown',
  };
}

/**
 * Whether a container runs as intended: a scheduled job unless its last run failed (as ProjectRow.jobFailed on the
 * server), a service when it runs and is not unhealthy, or was stopped for good.
 */
export function containerHealthy(c: Container): boolean {
  if (c.job) {
    const failed = (c.state === 'exited' && c.exitCode != null && c.exitCode !== 0)
      || c.state === 'dead' || c.state === 'restarting';
    return !failed;
  }
  return !!c.retired || (c.state === 'running' && c.health !== 'unhealthy');
}

/** A project is as intended: all services up, only jobs that did not fail, or retired (ProjectRow.healthy). */
export function projectHealthy(p: Project): boolean {
  return p.state === 'RUNNING' || p.state === 'IDLE' || p.state === 'RETIRED';
}
