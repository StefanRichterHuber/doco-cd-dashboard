# Alerts

The dashboard shows the alerts your Prometheus already raises, next to the projects they are about. It does not
evaluate rules itself: grouping, silences and notifications stay in Prometheus and Alertmanager.

With `instances.<id>.prometheus` configured, the dashboard asks the Prometheus API for the firing and pending alerts
(`/api/v1/alerts`) every time it refreshes the instance. Any Prometheus-compatible API works: Prometheus,
VictoriaMetrics with vmalert, Mimir, Thanos.

```yaml
dashboard:
  instances:
    prod:
      prometheus:
        url: http://prometheus:9090
        labels:            # label values that mark this host's alerts
          host: prod-docker-1
```

For the single instance from the environment: `DOCO_CD_PROMETHEUS_URL` and
`DOCO_CD_PROMETHEUS_LABELS=host=prod-docker-1` (several as `name=value,name=value`).

The same connection gives the container and host charts; see [Metrics](metrics.md).

## Which alerts belong where

| Alert labels | Shown |
| --- | --- |
| Not all of `prometheus.labels` | Not at all: another host's alert |
| `project` (a Compose project of the instance) | On that project: badge in the header, Alerts card, count in the projects table |
| `project` and `service` | The same, with the service named |
| No `project`, or a project doco-cd does not run | On the instance page, above the tabs, as alerts of the host |

Tenants see alerts the same way as everything else:

- A tenant limited to repositories (`tenants.<id>.repositories`) sees the alerts of its projects only.
- Alerts of the host are shown only to tenants without that limit.

Pending alerts are amber, firing ones red. Labels whose names match `masked-labels` are left out.

## Alerts from log lines

Alerts about errors in the logs need the lines counted as a metric. With [Vector](https://vector.dev) (see
[Logs](logs.md) for the `shaped` transform), `log_to_metric` counts lines per host, project, service and level, and
Prometheus scrapes them:

```yaml
transforms:
  log_metrics:
    type: log_to_metric
    inputs: [shaped]
    metrics:
      - type: counter
        field: message
        name: log_lines_total
        tags:
          host: "{{ host }}"
          project: "{{ project }}"
          service: "{{ service }}"
          level: "{{ level }}"
sinks:
  metrics:
    type: prometheus_exporter
    inputs: [log_metrics]
    address: 0.0.0.0:9598
```

A rule that fires when a service keeps logging errors. Keep `host`, `project` and `service` on the alert, so the
dashboard can place it:

```yaml
groups:
  - name: logs
    rules:
      - alert: LogErrorsSustained
        expr: sum by (host, project, service) (rate(log_lines_total{level="error"}[5m])) > 0.1
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "{{ $labels.project }}/{{ $labels.service }} keeps logging errors"
```

## Health

The Prometheus connection shows up in `/q/health/well` (`<instance>.prometheus`: UP or DOWN with the reason) and on
the Connections page. Like the metrics endpoint, it does not change the instance's own state: without Prometheus the
dashboard works as before, only without alerts.

## What next

From an alert, operators can open an issue in the project's repository, and Alertmanager can send alerts to the
dashboard to react to them: see [Issues and reactions](reactions.md).
