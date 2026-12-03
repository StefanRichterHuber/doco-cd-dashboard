// Formatting helpers shared by the components.

const numberFormat = new Intl.NumberFormat(undefined, { maximumFractionDigits: 1 });
const compactFormat = new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 });
const percentFormat = new Intl.NumberFormat(undefined, { style: 'percent', maximumFractionDigits: 0 });
const dateTimeFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const timeFormat = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });

export const DASH = '–';

export function num(value: number | null | undefined): string {
  return value == null ? DASH : numberFormat.format(value);
}

export function compact(value: number | null | undefined): string {
  return value == null ? DASH : compactFormat.format(value);
}

export function percent(value: number | null | undefined): string {
  return value == null ? DASH : percentFormat.format(value);
}

export function dateTime(value: string | null | undefined): string {
  return value == null ? DASH : dateTimeFormat.format(new Date(value));
}

export function time(value: string | null | undefined): string {
  return value == null ? DASH : timeFormat.format(new Date(value));
}

/** Duration like "4m 12s" or "2h 05m", with a non-breaking space so it never wraps. */
export function duration(ms: number | null | undefined): string {
  if (ms == null || Number.isNaN(ms)) return DASH;
  if (ms < 1000) return `${Math.round(ms)}ms`;
  const s = Math.round(ms / 1000);
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  if (m < 60) return `${m}m ${String(s % 60).padStart(2, '0')}s`;
  const h = Math.floor(m / 60);
  if (h < 48) return `${h}h ${String(m % 60).padStart(2, '0')}m`;
  return `${Math.floor(h / 24)}d ${h % 24}h`;
}

/** Duration between two timestamps, or until now when the end is missing. */
export function between(from: string | null | undefined, to: string | null | undefined): string {
  if (!from) return DASH;
  const end = to ? new Date(to).getTime() : Date.now();
  return duration(end - new Date(from).getTime());
}

/** First 8 characters of a commit SHA. */
export function sha(value: string | null | undefined): string {
  return value ? value.slice(0, 8) : DASH;
}

export function bytes(value: number | null | undefined): string {
  if (value == null) return DASH;
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let v = value;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${numberFormat.format(v)} ${units[i]}`;
}

/**
 * Formatter for a metric unit (docs/metrics.md): bytes, bytes/s, seconds, percent (0-100), ratio (0-1), cores
 * (1 = one core, shown as %), count or none.
 */
export function byUnit(unit: string | null | undefined): (value: number | null | undefined) => string {
  switch (unit) {
    case 'bytes':
      return bytes;
    case 'bytes/s':
      return (v) => (v == null ? DASH : `${bytes(v)}/s`);
    case 'seconds':
      return (v) => (v == null ? DASH : duration(v * 1000));
    case 'percent':
      return (v) => (v == null ? DASH : `${numberFormat.format(v)} %`);
    case 'ratio':
    case 'cores':
      return percent;
    default:
      return compact;
  }
}

export const STATUS_LABEL: Record<string, string> = {
  accepted: 'Accepted',
  running: 'Running',
  succeeded: 'Succeeded',
  failed: 'Failed',
  skipped: 'Skipped',
};

export const TRIGGER_LABEL: Record<string, string> = {
  webhook: 'Webhook',
  poll: 'Poll',
  scheduled_job: 'Scheduled job',
  mirror_compaction: 'Mirror compaction',
};
