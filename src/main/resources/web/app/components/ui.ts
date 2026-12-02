// Toasts, confirmation dialogs and running actions with feedback.
import { ApiError, type ActionResult } from '../api';

type Variant = 'brand' | 'success' | 'warning' | 'danger' | 'neutral';

function toaster(): HTMLElement & { create(message: string, options?: object): Promise<HTMLElement> } {
  let el = document.querySelector('wa-toast') as any;
  if (!el) {
    el = document.createElement('wa-toast');
    el.setAttribute('placement', 'bottom-end');
    document.body.append(el);
  }
  return el;
}

export function toast(message: string, variant: Variant = 'neutral', duration = 6000) {
  toaster().create(message, { variant, duration, withIcon: true });
}

/**
 * Asks for confirmation in a dialog. With typeToConfirm, the user must type that text first (for destructive
 * actions). Resolves to the dialog's form values when confirmed, null when cancelled.
 */
export function confirmAction(options: {
  title: string;
  message: string;
  confirmLabel: string;
  danger?: boolean;
  typeToConfirm?: string;
  checkboxes?: { name: string; label: string; checked?: boolean }[];
  number?: { name: string; label: string; value: number; min?: number };
}): Promise<Record<string, string | boolean | number> | null> {
  return new Promise((resolve) => {
    const dialog = document.createElement('dcd-confirm-dialog') as any;
    dialog.options = options;
    dialog.addEventListener('dcd-close', (e: CustomEvent) => {
      resolve(e.detail);
      dialog.remove();
    });
    document.body.append(dialog);
  });
}

/** Runs an action, shows doco-cd's answer or the error as toast; returns the result or null on failure. */
export async function runAction(label: string, action: () => Promise<ActionResult>): Promise<ActionResult | null> {
  try {
    const result = await action();
    const follow = result.jobId ? ` (run ${result.jobId.slice(0, 8)})` : '';
    toast(`${label}: ${result.message}${follow}`, 'success');
    return result;
  } catch (e) {
    const message = e instanceof ApiError ? e.message : String(e);
    toast(`${label} failed: ${message}`, 'danger', 12000);
    return null;
  }
}
