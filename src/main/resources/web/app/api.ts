// Typed access to the dashboard's JSON API (/api); the interfaces mirror the records in Views.java.

export type RunStatus = 'accepted' | 'running' | 'succeeded' | 'failed' | 'skipped';

export interface Run {
  job_id: string;
  trigger: string;
  status: RunStatus;
  repository?: string;
  target?: string;
  revision?: string;
  deployments?: { stack?: string; context: string }[];
  message?: string;
  created_at: string;
  started_at?: string;
  finished_at?: string;
  updated_at: string;
}

export interface ScheduledJob {
  name: string;
  context: string;
  stack?: string;
  mode?: string;
  schedule?: string;
  timeout?: string;
  execution_mode?: string;
  status?: string;
  repository?: string;
  schedule_error?: string;
  enabled?: boolean;
  valid?: boolean;
  last_run_at?: string;
  next_run_at?: string;
  last_run?: Run | null;
}

export interface SyncWindow {
  name: string;
  kind?: string;
  schedule?: string;
  duration?: string;
  timezone?: string;
  repositories?: string[];
  deployments?: string[];
  contexts?: string[];
  manual_sync?: boolean;
  active?: boolean;
  active_since?: string;
  active_until?: string;
  next_start?: string;
}

export interface SyncWindowReport {
  time?: string;
  windows?: SyncWindow[];
}

export interface Container {
  id?: string;
  name: string;
  service?: string;
  image?: string;
  state?: string;
  status?: string;
  health?: string;
  exitCode?: number;
  networks?: string[];
  labels?: Record<string, string>;
  /** A doco-cd scheduled job container: meant to exit between runs. */
  job: boolean;
}

export interface Project {
  context: string;
  name: string;
  status?: string;
  configFiles?: string;
  reason?: string;
  repository?: string;
  revision?: string;
  reference?: string;
  deployment?: string;
  deployedAt?: string;
  containers: Container[];
  /** From the containers; scheduled job containers only count when their last run failed. */
  state: 'RUNNING' | 'IDLE' | 'DEGRADED' | 'STOPPED' | 'UNKNOWN';
  services: number;
  servicesRunning: number;
  jobs: number;
  jobsFailed: number;
}

export interface StackService {
  id?: string;
  name: string;
  stack: string;
  image?: string;
  mode?: string;
  replicas?: number;
  runningTasks?: number;
  desiredTasks?: number;
  updateState?: string;
  updateMessage?: string;
  labels: Record<string, string>;
}

export type ConnectionState = 'UP' | 'DEGRADED' | 'DOWN' | 'UNKNOWN';

export interface Connection {
  state: ConnectionState;
  message?: string;
  latencyMs?: number;
  checkedAt?: string;
  lastSuccess?: string;
  version?: string;
  metricsUp?: boolean;
  metricsError?: string;
}

/** Part of a snapshot: data of the last successful fetch, or why the fetch failed. */
export interface Section<T> {
  data?: T | null;
  error?: string;
  status?: number;
  permission?: string;
}

export interface TenantRef {
  id: string;
  name: string;
  role: 'viewer' | 'operator' | 'admin';
}

export interface Can {
  operate: boolean;
  admin: boolean;
}

export interface InstanceRef {
  id: string;
  name: string;
}

export interface InstanceSummary {
  id: string;
  name: string;
  url: string;
  connection: Connection;
  swarm: boolean;
  fetchedAt?: string;
  /** Counts are missing when that part could not be fetched. */
  projects?: number;
  projectsHealthy?: number;
  services?: number;
  jobs?: number;
  jobsFailing?: number;
  runsFailed24h: number;
  lastRun?: Run;
  metrics: boolean;
}

export interface RunRow {
  instance: string;
  instanceName: string;
  run: Run;
}

export interface JobRow {
  instance: string;
  instanceName: string;
  job: ScheduledJob;
}

export interface WindowRow {
  instance: string;
  instanceName: string;
  window: SyncWindow;
}

export interface Kpis {
  instancesUp: number;
  instances: number;
  projectsHealthy: number;
  projects: number;
  runs24h: number;
  succeeded24h: number;
  failed24h: number;
  successRate?: number;
  runningNow: number;
  jobsFailing: number;
}

export interface Overview {
  tenant: TenantRef;
  can: Can;
  instances: InstanceSummary[];
  kpis: Kpis;
  runs: RunRow[];
  failingJobs: JobRow[];
  activeWindows: WindowRow[];
}

export interface Runs {
  tenant: TenantRef;
  runs: RunRow[];
  repositories: string[];
  instances: InstanceRef[];
}

export interface InstanceView {
  tenant: TenantRef;
  can: Can;
  instance: InstanceSummary;
  projects: Section<Project[]>;
  stacks: Section<StackService[]>;
  jobs: Section<ScheduledJob[]>;
  syncWindows: Section<SyncWindowReport>;
  runs: Section<Run[]>;
}

export interface ProjectView {
  tenant: TenantRef;
  can: Can;
  instance: InstanceRef;
  project: Project;
  live: boolean;
  error?: string;
  runs: RunRow[];
  /** Whether the instance has a log store for this project (the Logs card). */
  logs: boolean;
}

export interface LogLine {
  time?: string;
  service?: string;
  container?: string;
  stream?: string;
  /** error, warn, info, debug or unknown */
  level?: string;
  message: string;
}

/** Log lines of a time window, oldest first; truncated: there were more, the newest are shown. */
export interface LogPage {
  query: string;
  from: string;
  to: string;
  lines: LogLine[];
  truncated: boolean;
  error?: string;
}

/** An element of the live log stream; an error ends it. */
export interface LogEvent {
  type: 'line' | 'ping' | 'error';
  line?: LogLine;
  error?: string;
}

export interface StackView {
  tenant: TenantRef;
  can: Can;
  instance: InstanceRef;
  stack: string;
  services: StackService[];
  live: boolean;
  error?: string;
}

export interface RepoStatus {
  repository: string;
  state: 'UP' | 'DOWN' | 'UNKNOWN';
  checked: boolean;
  message?: string;
  latencyMs?: number;
  ref?: string;
  sha?: string;
  checkedAt?: string;
  lastSuccess?: string;
}

export interface DeployTarget {
  instance: string;
  instanceName: string;
  lastRun?: Run;
  deployedRevisions: string[];
  drift?: boolean;
  blockingWindows?: string[];
}

export interface RepoView {
  id: string;
  name: string;
  url: string;
  repository: string;
  reference?: string;
  status: RepoStatus;
  targets: DeployTarget[];
}

export interface Repos {
  tenant: TenantRef;
  can: Can;
  repositories: RepoView[];
}

export interface ConnectionRow {
  id: string;
  name: string;
  url: string;
  connection: Connection;
}

export interface Connections {
  tenant: TenantRef;
  can: Can;
  instances: ConnectionRow[];
  repositories: RepoView[];
}

export interface Point {
  t: string;
  v: number | null;
}

export interface SeriesView {
  key: string;
  label: string;
  kind: 'COUNTER' | 'GAUGE';
  unit: string;
  points: Point[];
}

export interface RepositoryTotals {
  repository: string;
  deployments: number;
  errors: number;
  polls: number;
  pollErrors: number;
  avgDeploymentSeconds?: number;
}

export interface Metrics {
  tenant: TenantRef;
  instance: InstanceRef;
  range: string;
  metrics: {
    version?: string;
    startTime?: string;
    lastScrape?: string;
    series: SeriesView[];
    repositories: RepositoryTotals[];
  };
}

export interface ActionResult {
  ok: boolean;
  message: string;
  jobId?: string;
  instance?: string;
}

/** An error answer of the API; permission names a missing API key permission of the doco-cd instance. */
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly permission?: string,
  ) {
    super(message);
  }
}

function csrfToken(): string {
  return document.querySelector<HTMLMetaElement>('meta[name="csrf-token"]')?.content ?? '';
}

async function request<T>(method: string, path: string): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: { Accept: 'application/json', ...(method === 'GET' ? {} : { 'X-CSRF-TOKEN': csrfToken() }) },
    credentials: 'same-origin',
  });
  if (response.status === 499 || response.status === 401) {
    // the login session ended: reload, which goes through the login of the identity provider
    window.location.reload();
    throw new ApiError('Session expired', response.status);
  }
  if (!response.ok) {
    let message = `${response.status} ${response.statusText}`;
    let permission: string | undefined;
    try {
      const body = await response.json();
      message = body.error ?? message;
      permission = body.permission;
    } catch {
      // not JSON
    }
    throw new ApiError(message, response.status, permission);
  }
  return response.json() as Promise<T>;
}

export const get = <T>(path: string) => request<T>('GET', path);
export const post = <T = ActionResult>(path: string) => request<T>('POST', path);
export const del = <T = ActionResult>(path: string) => request<T>('DELETE', path);

/** Query string from the defined values. */
export function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v != null && v !== '') q.set(k, String(v));
  const s = q.toString();
  return s ? `?${s}` : '';
}

export const enc = encodeURIComponent;

/** The data a page was rendered with (script#dcd-initial), read once. */
export function initialData<T>(): T | null {
  const el = document.getElementById('dcd-initial');
  if (!el || el.dataset.used) return null;
  el.dataset.used = 'true';
  try {
    return JSON.parse(el.textContent ?? 'null') as T;
  } catch {
    return null;
  }
}
