# Architecture

How the dashboard works inside, and where to extend it. For building and running it, see
[development.md](development.md); it also lists the source layout.

## Overview

```text
 browser ──HTTPS──▶ dashboard ──REST API (API key)──▶ doco-cd instances
    ▲                 │   │ ──Prometheus──────────────▶ doco-cd metrics endpoint
    └──server-sent────┘   │ ──Git smart HTTP──────────▶ Git repositories
       events             │ ──LogsQL───────────────────▶ VictoriaLogs (optional)
                          │ ──/api/v1/alerts, query───▶ Prometheus API (optional)
                          │ ──issues API (issue token)─▶ Gitea, GitHub, GitLab (optional)
 Alertmanager ──webhook──▶┘ /hooks/alertmanager (optional)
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
- **Alerts.** With a Prometheus connection, `AlertsMonitor` asks for the host's alerts on every refresh and tells
  browsers only when they changed. `TenantViews` assigns them to projects by their `project` label.
- **Container and host metrics** are not polled: `PrometheusMetrics` queries Prometheus when a page shows the charts.
  The server builds the PromQL (label values quoted with `PromQL.quote`, always narrowed to `prometheus.labels`) or
  takes it from a project's `doco-cd-dashboard.metric.*` labels (`CustomMetrics`); the browser only names a range.
- **Signals.** After every refresh of an instance, `Signals` runs the signal providers over the new snapshot, its
  alerts and the repositories' state, and keeps what needs attention ([Needs attention](signals.md)). Providers that
  ask VictoriaLogs or Prometheus run at `signals.interval` and keep their result in between. Browsers are told only
  when the signals changed; `TenantViews` narrows them to the tenant's projects.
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

## Issues and reactions

- `IssueService` builds what an issue says (`IssueModel`: copies of the project's data, the alert, the error lines
  from VictoriaLogs and their `Finding`s), renders it with a user template (`IssueTemplates`) and writes it through
  one `IssueTracker` per Git host.
- The dashboard keeps no state about issues. `IssueState` is a hidden marker in the issue body with the issue's key
  and the findings it reports; `IssueReconciler` decides from it what to do, by the rules in
  [Issues and reactions](reactions.md#rules-for-reactions).
- `/hooks/alertmanager` is a Vert.x route outside the JSON API: it has its own bearer token instead of login and
  CSRF. `Reactions` maps each alert to a project, reads the reactions from its service labels, applies the guardrails
  and runs them through `ActionService` and `IssueService` as user `alertmanager`.

## Security boundaries

- API keys and Git tokens never leave the server; URLs are shown without credentials.
- Label values whose names match `masked-labels` are replaced before anything is sent to the browser, and annotation
  providers never see them.
- The Logs card builds its LogsQL query from typed filters on the server; user text only ever ends up inside a
  quoted string.
- Issue templates see only `IssueModel`, never configuration or tokens. Text from logs and alerts goes through
  `md` or `codeBlock`, so it cannot mention, link or format; the marker escapes `<` and `>`.
- Reactions are limited to issue, restart, recreate and the project's own jobs; they are off unless enabled and
  allowed per tenant.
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

### Signal providers

What the overview lists as [needing attention](signals.md) comes from signal providers: CDI beans implementing
`SignalProvider`, found automatically and run in the order of their `@Priority` (highest first) after every refresh
of an instance. Adding one needs no frontend code: the overview, the projects table, the project page and the MCP
tool `attention` show every signal the same way.

A provider gets a `SignalSource`:

- the instance;
- its last snapshot, with all projects, stacks, jobs and runs, not narrowed to a tenant;
- its alerts;
- the state of the configured Git repositories;
- the time of the check.

`visible(labels)` gives a container's labels without the masked ones.

The provider returns `Found`: the signals, or an error when it could not check. Each `Signal` names its project (or
none, for the instance or its host) and service, a severity (`CRITICAL`, `WARNING`, `INFO`), a title and a detail.
Build it with `Signal.about(...)`.

An example: a warning for containers that run an image with the `latest` tag.

```java
package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

@Singleton
@Priority(30)
public class LatestTag implements SignalProvider {

    @Override
    public String id() {
        return "latest-tag"; // for dashboard.signals.disabled and the doco-cd-dashboard.signals.disabled label
    }

    @Override
    public Found signals(SignalSource s) {
        List<Signal> result = new ArrayList<>();
        for (ProjectRow p : s.projects()) {
            for (ContainerRow c : p.containers()) {
                if (c.image() != null && (c.image().endsWith(":latest") || !c.image().contains(":"))) {
                    result.add(Signal.about(id(), Severity.WARNING, "Image without a version")
                            .project(p.context(), p.name()).service(c.service())
                            .detail(c.image()).subject(c.name()).build());
                }
            }
        }
        return Found.of(result);
    }
}
```

The provider can also say when it runs:

- `periodic()`: it asks another system, so it runs at `signals.interval` rather than on every refresh.
- `appliesTo(instance)`: it only concerns instances with, for example, a log store.

What the framework (`Signals`) takes care of:

- A provider that throws is skipped and keeps its last result. Its error, like a `Found` error, is shown as an info
  signal of the instance.
- Signals of services that switched the provider off (label `doco-cd-dashboard.signals.disabled`) are dropped.
- The signals are sorted worst first. Browsers are told when they change.
- Tenants see only the signals of their projects and stacks; those without a project only tenants without a limit.

Providers return data, never HTML: the browser renders every value as text. Write a unit test next to the existing
ones in `src/test/java/.../signals/providers/`. `SignalFixtures` builds snapshots and sources for the tests.
