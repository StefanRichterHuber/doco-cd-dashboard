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

/** A published port of a container or Swarm service. */
export interface PortBinding {
  /** The bound host address; empty for all addresses. */
  hostIp: string;
  published: number;
  target: number;
  protocol: string;
}

interface AnnotationBase {
  /** PROJECT: shown once for the whole project (e.g. its repository). */
  scope: 'CONTAINER' | 'PROJECT';
  /** The label names it was derived from: the label table shows it next to them. */
  labels: string[];
  /** Also shown in the projects list. */
  summary: boolean;
}

/** An absolute http(s) URL (checked by the server). */
export interface LinkAnnotation extends AnnotationBase {
  kind: 'link';
  icon?: string;
  text: string;
  url: string;
  title?: string;
}

export interface BadgeAnnotation extends AnnotationBase {
  kind: 'badge';
  variant: 'brand' | 'success' | 'warning' | 'danger' | 'neutral';
  text: string;
  title?: string;
}

export interface TextAnnotation extends AnnotationBase {
  kind: 'text';
  icon?: string;
  text: string;
  title?: string;
}

/** The schedule of a doco-cd scheduled job container. */
export interface ScheduleAnnotation extends AnnotationBase {
  kind: 'schedule';
  cron: string;
  description?: string;
  nextRunAt?: string;
  lastRunAt?: string;
  lastStatus?: string;
  timeout?: string;
  notifyOn?: string;
  error?: string;
}

/**
 * What the server's annotation providers derived from labels and ports. Each kind has its own element
 * (components/annotations); a kind the browser does not know is shown as plain text.
 */
export type Annotation = LinkAnnotation | BadgeAnnotation | TextAnnotation | ScheduleAnnotation;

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
  /** Published ports (not the ones only exposed). */
  ports?: PortBinding[];
  annotations?: Annotation[];
  /** Stopped for good (not down): why the server says so. */
  retired?: string;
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
  /** Project-wide annotations, such as links to the repository and the deployed commit. */
  annotations?: Annotation[];
  /** From the containers; scheduled job containers only count when their last run failed. */
  state: 'RUNNING' | 'IDLE' | 'DEGRADED' | 'STOPPED' | 'RETIRED' | 'UNKNOWN';
  /** Without the retired ones. */
  services: number;
  servicesRunning: number;
  jobs: number;
  jobsFailed: number;
  /** Services stopped for good. */
  retired: number;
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
  ports?: PortBinding[];
  annotations?: Annotation[];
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
  /** Whether the Host tab is offered: a Prometheus connection, and a tenant that sees the whole instance. */
  hostMetrics: boolean;
  /** Prometheus is configured: the instance's containers can be charted by project. */
  containerMetrics: boolean;
}

export interface RunRow {
  instance: string;
  instanceName: string;
  run: Run;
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
  signalsCritical: number;
  signalsWarning: number;
}

export type Severity = 'critical' | 'warning' | 'info';

/**
 * Something that needs attention, found by a signal provider. project is missing for signals about the instance or
 * its host; stack: project is a Swarm stack. key identifies it across refreshes.
 */
export interface Signal {
  provider: string;
  severity: Severity;
  instance: string;
  context?: string;
  project?: string;
  stack: boolean;
  service?: string;
  title: string;
  detail?: string;
  since?: string;
  key: string;
}

/** Whether a signal provider could check an instance. */
export interface ProviderRow {
  instance: string;
  provider: string;
  ok: boolean;
  error?: string;
  checkedAt?: string;
}

export interface Overview {
  tenant: TenantRef;
  can: Can;
  instances: InstanceSummary[];
  kpis: Kpis;
  /** Worst first. */
  signals: Signal[];
  providers: ProviderRow[];
  /** When the tenant's runs started, for the activity chart. */
  runTimes: string[];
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
  alerts: InstanceAlerts;
  signals: Signal[];
}

/** A firing or pending alert of the instance's Prometheus; project and service come from its labels. */
export interface Alert {
  name: string;
  state: 'firing' | 'pending';
  severity?: string;
  summary?: string;
  description?: string;
  activeAt?: string;
  project?: string;
  service?: string;
  labels: Record<string, string>;
}

/** configured: whether the instance has a Prometheus connection; host: alerts not about a project of the tenant. */
export interface InstanceAlerts {
  configured: boolean;
  error?: string;
  host: Alert[];
  projects: Record<string, Alert[]>;
}

export interface ProjectAlerts {
  configured: boolean;
  error?: string;
  alerts: Alert[];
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
  alerts: ProjectAlerts;
  /** Whether the project's repository has issues configured. */
  issues: boolean;
  metrics: ProjectMetricsInfo;
  /** What needs attention in the project. */
  signals: Signal[];
}

/** containers: CPU, memory and network from cAdvisor; custom: ids of the metrics the project declares. */
export interface ProjectMetricsInfo {
  containers: boolean;
  custom: string[];
}

/** A chart from Prometheus; queries are the PromQL that ran, error says why it has no data. */
export interface MetricChart {
  id: string;
  title: string;
  unit?: string;
  series: { label: string; values: (number | null)[] }[];
  queries: string[];
  error?: string;
  note?: string;
  /** The series add up to a meaningful total, so the chart offers them as stacked areas. */
  stackable: boolean;
  /** The series are parts of a whole: the chart starts as stacked areas. */
  stacked: boolean;
}

/** Charts of one range; columns are the times of the points. */
export interface MetricCharts {
  range: string;
  step: string;
  columns: string[];
  charts: MetricChart[];
}

export interface Filesystem {
  mountpoint: string;
  device?: string;
  fstype?: string;
  size?: number;
  avail?: number;
}

export interface HostMetrics {
  metrics: MetricCharts;
  now: { uptime?: number; filesystems: Filesystem[]; error?: string };
}

/** Current CPU (cores) and memory (bytes) per project of the instance's first context. */
export interface Resources {
  context: string;
  projects: Record<string, { cpu?: number; memory?: number }>;
  /** The sum over these projects; missing without data. */
  total?: { cpu?: number; memory?: number };
  error?: string;
}

/** One finding of an issue: an error (by its signature) or an alert's start. */
export interface Finding {
  hash: string;
  kind: 'error' | 'alert';
  service?: string;
  text: string;
  example?: string;
  count: number;
  lastSeen?: string;
}

export interface IssueRow {
  number: number;
  title: string;
  open: boolean;
  url: string;
  /** logs or alert:<name> */
  type: string;
  updatedAt?: string;
}

export interface IssueList {
  configured: boolean;
  repository?: string;
  issuesPage?: string;
  issues: IssueRow[];
  error?: string;
}

/** What an issue is about: the Logs card's window, or an alert. */
export interface IssueRequest {
  type: 'logs' | 'alert';
  context?: string;
  alert?: string;
  service?: string;
  range?: string;
  end?: string;
  q?: string;
  template?: string;
  title?: string;
  body?: string;
  comment?: string;
  labels?: string[];
  assignees?: string[];
  appendTo?: number;
}

export interface IssuePreview {
  type: string;
  key: string;
  template: string;
  templates: string[];
  title: string;
  body: string;
  comment: string;
  labels: string[];
  assignees: string[];
  findings: Finding[];
  /** How many findings the existing issue does not report yet (all without one). */
  fresh: number;
  existing?: IssueRow;
  repository: string;
  logsError?: string;
}

export interface IssueResult {
  number: number;
  url: string;
  action: 'created' | 'commented' | 'reopened';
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

/** A deployment of a project: from a doco-cd run, or the deployment label of its containers. */
export interface Deploy {
  at: string;
  status?: string;
  revision?: string;
  trigger?: string;
  source: 'run' | 'label';
}

/** Lines per level over time: columns are the bucket starts, levels one count per column. */
export interface LogHistogram {
  from: string;
  to: string;
  step: string;
  columns: string[];
  levels: Record<string, number[]>;
  deploys: Deploy[];
  query: string;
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
  /** The Prometheus connection for alerts; up is missing before the first check. */
  prometheus?: { url: string; up?: boolean; error?: string; checkedAt?: string };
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

/**
 * Marks a request as made by JavaScript. Without it, Quarkus answers a request after the login session ended with a
 * redirect to the identity provider, which fetch() cannot follow (another origin); with it, the answer is 499.
 */
const JAVASCRIPT = { 'X-Requested-With': 'JavaScript' };

function sessionEnded(status: number): boolean {
  if (status !== 499 && status !== 401) return false;
  // reload: a page request goes through the identity provider's login and comes back here
  window.location.reload();
  return true;
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const response = await fetch(path, {
    method,
    headers: {
      Accept: 'application/json',
      ...JAVASCRIPT,
      ...(method === 'GET' ? {} : { 'X-CSRF-TOKEN': csrfToken() }),
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    credentials: 'same-origin',
  });
  if (sessionEnded(response.status)) throw new ApiError('Session expired', response.status);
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

/**
 * After an EventSource failed: reloads the page when the login session has ended (an EventSource cannot send the
 * header that turns the login redirect into a 499). True when the session is still valid.
 */
export async function sessionValid(): Promise<boolean> {
  try {
    const response = await fetch('api/me', { headers: { Accept: 'application/json', ...JAVASCRIPT }, credentials: 'same-origin' });
    return !sessionEnded(response.status);
  } catch {
    return true; // the server is unreachable: not a question of the session
  }
}
export const post = <T = ActionResult>(path: string) => request<T>('POST', path);
/** POST with a JSON body. */
export const send = <T>(path: string, body: unknown) => request<T>('POST', path, body);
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
