# Architecture

How the dashboard works inside, and where to extend it. For building and running it, see
[development.md](development.md); it also lists the source layout.

## Overview

```text
 browser ──HTTPS──▶ dashboard ──REST API (API key)──▶ doco-cd instances
    ▲                 │   │ ──Prometheus──────────────▶ doco-cd metrics endpoint
    └──server-sent────┘   │ ──Git smart HTTP──────────▶ Git repositories
       events             └──LogsQL───────────────────▶ VictoriaLogs (optional)
```

The dashboard is a [Quarkus](https://quarkus.io) application with a Lit frontend. It has no database: its
configuration is one YAML file, and everything else is either asked from doco-cd or kept in memory.

## Reading state

- **Polling.** `InstanceMonitor` asks every doco-cd instance for its projects, stacks, runs, jobs and sync windows
  every `refresh-interval`, and stores the answers as an immutable `InstanceSnapshot`. Each section of a snapshot
  carries either data or the reason it is missing (unreachable, or a permission the API key lacks), so one failing
  section does not hide the others.
- **Metrics** are scraped from doco-cd's Prometheus endpoint into an in-memory store for the charts
  (`metrics-retention`).
- **Git repositories** are probed with Git's smart HTTP protocol (reading the refs, no clone) for the health checks
  and the drift display.
- **Live updates.** When a snapshot differs from the previous one, `LiveEvents` sends a small event ("instance
  *alpha* changed") to the browsers of the tenants that can see it. The page then reloads its data from the JSON API.
  The events carry no data themselves.

## Serving pages

Each page is rendered by Qute with its first state embedded as JSON, so it shows content without a second request.
A Lit element then takes over and reloads from the JSON API (`/api/t/<tenant>/...`) on live events.

Every API answer is built from the snapshot for one tenant (`TenantViews`): instances outside the tenant do not
exist, and with `tenants.<id>.repositories` only projects deployed from those repositories are included.

## Actions

1. The browser posts to the JSON API with a CSRF token.
2. The dashboard checks the user's role in the tenant and that the target belongs to the tenant.
3. It calls doco-cd with the instance's API key, so doco-cd's own permissions apply as a second limit.
4. It writes an audit line (logger `audit`) and asks the instance for fresh state.

## Security boundaries

- API keys and Git tokens never leave the server; URLs are shown without credentials.
- Label values whose names match `masked-labels` are replaced before anything is sent to the browser, and annotation
  providers never see them.
- The Logs card builds its LogsQL query from typed filters on the server; user text only ever ends up inside a
  quoted string.
- Login is OpenID Connect (authorization code flow); groups map to roles per tenant. With `auth.mode: none`,
  `NoLoginAuthenticationMechanism` gives every request the identity `anonymous`, and `TenantAccess` gives it the
  configured role; `AuthModeInterceptor` derives the rest from the same setting (OIDC off, defaults for plain HTTP).

## Extension points

### Annotation providers

[Annotations](annotations.md) are links and facts derived from a container's labels and published ports. Each kind of
label is handled by one provider: a CDI bean implementing `AnnotationProvider`. Providers are found automatically and
run in the order of their `@Priority` (highest first). Adding one needs no frontend code as long as it returns one of
the existing kinds:

| Kind | Record | Shown as |
| --- | --- | --- |
| `link` | `Annotation.Link(scope, labels, summary, icon, text, url, title)` | Link with an icon, opens in a new tab |
| `badge` | `Annotation.Badge(scope, labels, summary, variant, text, title)` | Badge; variant `neutral`, `brand`, `success`, `warning` or `danger` |
| `text` | `Annotation.Text(scope, labels, summary, icon, text, title)` | Plain text with an optional icon |
| `schedule` | `Annotation.Schedule(...)` | Cron schedule in words, with a countdown to the next run |

Common fields:

- `scope`: `CONTAINER` (shown with the container), or `PROJECT` (shown once for the whole project, such as its
  repository).
- `labels`: the label names it came from, so the label table can show it next to them.
- `summary`: also shown in the projects list.

An example: a link from the [Homepage](https://gethomepage.dev) label `homepage.href`:

```java
package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

@Singleton
@Priority(40)
public class HomepageLink implements AnnotationProvider {

    @Override
    public String id() {
        return "homepage"; // for dashboard.annotations.disabled
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        String href = s.label("homepage.href");
        if (href == null) {
            return List.of();
        }
        String name = s.label("homepage.name");
        return List.of(new Annotation.Link(Scope.CONTAINER, List.of("homepage.href"), true, "link",
                name != null ? name : href, href, "From homepage.href"));
    }
}
```

What a provider gets (`AnnotationSource`): the instance, Docker context, project, container and service name, the
container's labels (without masked ones), its published ports, and its scheduled job as doco-cd reports it (or
null).

What the framework (`Annotations`) takes care of:

- Links that are not absolute `http`/`https` URLs, or that contain credentials, are dropped. A provider cannot
  produce a `javascript:` link by mistake.
- Duplicates are removed; `PROJECT` annotations are collected once per project.
- A provider that throws is skipped for that container, the others still run.
- Providers return data, never HTML: the browser renders every value as text.

Write a unit test next to the existing ones in `src/test/java/.../annotations/providers/`.

### New annotation kinds

When none of the kinds fits, for example something interactive, add a kind:

1. **Server**: a record in the sealed interface `Annotation`, registered in its `@JsonSubTypes` with the kind's name.
2. **Types**: the same fields in `api.ts`, added to the `Annotation` union.
3. **Element**: a Lit element in `src/main/resources/web/app/components/annotations/` that registers itself for the
   kind, and an import of it in `annotations.ts`:

```ts
export class AnnGauge extends LitElement {
  static properties = { annotation: { attribute: false }, compact: { type: Boolean } };
  declare annotation: GaugeAnnotation;
  declare compact: boolean;

  render() {
    return html`<wa-progress-bar value=${this.annotation.percent}>${this.annotation.text}</wa-progress-bar>`;
  }
}

customElements.define('dcd-ann-gauge', AnnGauge);
registerAnnotation('gauge', (a, compact) => html`<dcd-ann-gauge .annotation=${a} ?compact=${compact}></dcd-ann-gauge>`);
```

`compact` is set in tables such as the projects list: keep the element to one line there. A browser that does not
know a kind yet (an old page still open during an upgrade) shows it as plain text.
