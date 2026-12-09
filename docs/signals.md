# Needs attention

The overview starts with what needs attention: services that do not run or whose health check fails, failed jobs
and deploys, firing alerts, errors in the logs, and checks that projects declare themselves. Each of these is a
**signal**, found by a **signal provider**. The list is grouped by project, worst first, and filters by severity and
source.

Signals also show up in other places:

- The projects table of an instance shows a badge with the number of signals and, in its tooltip, what they are.
- The project page shows a "Needs attention" box under its title.
- The MCP tool `attention` returns them (see [MCP](mcp.md)).

On the project level, alerts keep their own badge and Alerts card, so these places leave them out.

The signals are worked out after every refresh of an instance. Browsers are told when they change.

## Severities

| Severity | Meaning | Examples |
| --- | --- | --- |
| Critical | Broken | A service is down, restarts again and again, or fails its health check; an alert with severity `critical`, `page`, `error` or `high` fires; doco-cd does not answer |
| Warning | Wrong, but running | Errors in the logs; a failed deploy or job; a firing alert with another severity; a declared check finds something |
| Info | Worth knowing | A deploy behind its branch; warnings in the logs; a pending alert; a check that could not run |

The "Needs attention" figure on the overview counts the critical and warning signals.

## Providers

| Id | Looks at | Signals |
| --- | --- | --- |
| `connection` | The instance | doco-cd does not answer (critical), or some of its API calls fail, e.g. for a missing key permission (warning) |
| `container` | Containers and Swarm services | Health check failing, not running or restarting (critical); a whole project stopped (warning); a container that exited with code 0, such as an init container (info); Swarm services with missing tasks, or whose update was paused or rolled back |
| `jobs` | doco-cd's scheduled jobs | Last run failed, or the schedule is invalid (warning) |
| `alerts` | Your Prometheus alerts (see [Alerts](alerts.md)) | By severity, see above. Alerts of no project doco-cd runs are about the host |
| `deploy` | doco-cd's runs, the Git repositories | The newest run that deployed the project failed (warning); the deployed commit is not the head of the configured branch (info) |
| `logs` | VictoriaLogs (see [Logs](logs.md)) | Error and warning lines per service in the last 15 minutes, see [below](#errors-in-the-logs) |
| `checks` | Prometheus, with queries from labels | What the checks a project declares find, see [below](#checks-a-project-declares) |

`logs` and `checks` ask another system. They run once a minute (`signals.interval`) instead of on every refresh. When
a provider cannot check, for example because VictoriaLogs does not answer, the list says so as an info signal of the
instance.

## Tenants

A tenant sees the signals of the projects and stacks it sees. Signals about an instance or its host, such as an
alert of no project or doco-cd being unreachable, are shown only to tenants without a repository or label limit. The
same goes for declared checks: their queries can read anything in Prometheus, so tenants with a limit do not see them.

## Errors in the logs

With a log store, the dashboard counts each service's `error` and `warn` lines with one query per instance:

```text
host:="<logs.host>" level:in("error", "warn") | stats by (project, service, level) count() hits
```

| Lines in the window | Signal |
| --- | --- |
| At least `errors-critical` errors (default 100) | Critical |
| At least `errors` errors (default 1) | Warning |
| At least `warnings` warnings (default 50) | Info |

This needs the `level` field described in [Logs](logs.md#fields). A service can set its own thresholds with labels;
0 means never:

```yaml
services:
  noisy-app:
    labels:
      doco-cd-dashboard.signals.logs.errors: "20"
      doco-cd-dashboard.signals.logs.errors-critical: "500"
      doco-cd-dashboard.signals.logs.warnings: "0"
```

Like the Logs card, the count covers the projects of the instance's first Docker context.

## Checks a project declares

A check is a PromQL query that returns series only when something is wrong, the same way as the expression of a
Prometheus alert rule. Each series it returns becomes a signal on the service that declares the check. It is meant
for things that do not deserve an alert rule but should be seen, such as a battery running low or a queue filling up:

```yaml
services:
  zigbee2mqtt:
    labels:
      # short form: the id and the query
      doco-cd-dashboard.check.battery: min by (friendly_name) (zigbee2mqtt_device_battery) < 15
      doco-cd-dashboard.check.battery.title: Battery low
      doco-cd-dashboard.check.battery.severity: warning
      doco-cd-dashboard.check.battery.detail: "{{friendly_name}} at {{value}} %"
```

| Label `doco-cd-dashboard.check.<id>...` | |
| --- | --- |
| `<id>` or `<id>.query` | The PromQL, run as an instant query. `$__rate_interval` becomes `5m` |
| `<id>.title` | What the signal says (default: the id) |
| `<id>.severity` | `critical`, `warning` (default) or `info` |
| `<id>.detail` | Text per series, with `{{label}}` for its label values and `{{value}}` for its value; default: its labels and value |

- `<id>`: lower-case letters, digits and dashes.
- A project runs at most 12 checks, and each check shows at most 10 series.
- A check that is declared wrong shows up as an info signal that says what is wrong.
- The check runs against the instance's Prometheus connection (`instances.<id>.prometheus`). Unlike the dashboard's
  own queries, it is not narrowed to `prometheus.labels`, so write the host's labels into the query yourself.

## Turning signals off

For the whole dashboard, by provider id:

```yaml
dashboard:
  signals:
    disabled: [deploy]
```

An unknown id is a configuration error.

For one service, with a label on it: provider ids separated by commas, or `all`. A signal about the whole project is
dropped when all of its services turned that provider off.

```yaml
services:
  experiment:
    labels:
      doco-cd-dashboard.signals.disabled: logs, checks
```

## Configuration

```yaml
dashboard:
  signals:
    disabled: []        # provider ids
    interval: 1m        # how often logs and checks run
    logs:
      window: 15m       # lines are counted over this window
      errors: 1
      errors-critical: 100
      warnings: 50
```

## Your own

Signals come from small Java classes, one per kind of check. To add one, see
[Architecture: signal providers](architecture.md#signal-providers).
