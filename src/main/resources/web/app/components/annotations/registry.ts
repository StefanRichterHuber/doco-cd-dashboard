// Which element shows which annotation kind. A kind the server sends but the browser does not know yet is shown as
// plain text, so a new provider never breaks an older page.
import { html, type TemplateResult } from 'lit';
import type { Annotation } from '../../api';

/** Renders one annotation; compact: a single line for tables and lists. */
export type AnnotationRenderer = (annotation: Annotation, compact: boolean) => TemplateResult;

const renderers = new Map<string, AnnotationRenderer>();

/** Registers the element for a kind (called by each dcd-ann-* module). */
export function registerAnnotation(kind: string, renderer: AnnotationRenderer) {
  renderers.set(kind, renderer);
}

export function renderAnnotation(a: Annotation, compact = false): TemplateResult {
  const renderer = renderers.get(a.kind);
  if (renderer) return renderer(a, compact);
  const any = a as unknown as { text?: unknown; kind: unknown };
  return html`<dcd-ann-text .annotation=${{ ...a, kind: 'text', text: String(any.text ?? any.kind) }}
    ?compact=${compact}></dcd-ann-text>`;
}

/** A short plain-text form, for tooltips such as "+2 more". */
export function annotationText(a: Annotation): string {
  switch (a.kind) {
    case 'schedule':
      return a.description ?? a.cron;
    default:
      return (a as { text?: string }).text ?? a.kind;
  }
}
