// Styles and status mappings shared by the components.
import { css } from 'lit';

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
    grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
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

/** wa-badge variant of a project status as docker compose ls reports it, e.g. "running(2)" or "exited(1)". */
export function projectVariant(status: string | undefined): string {
  if (!status) return 'neutral';
  const parts = status.split(',').map((s) => s.trim());
  if (parts.every((p) => p.startsWith('running'))) return 'success';
  if (parts.some((p) => p.startsWith('running'))) return 'warning';
  return 'danger';
}
