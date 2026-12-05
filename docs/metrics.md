# Metrics

With a Prometheus connection (`instances.<id>.prometheus`, the same one as for [Alerts](alerts.md)), the dashboard
shows these metrics:

| What | Where | Source |
| --- | --- | --- |
| CPU, memory and network of a project's containers, per service | Project page, **Metrics** card | cAdvisor |
| Current CPU and memory of each project, and their sum | Projects table of the instance; the sum also on the instance's card in the overview | cAdvisor |
| CPU and memory per project (stacked, so the top is the instance's total) and the network of all containers, over time | Instance page, **Containers** tab | cAdvisor |
| CPU, memory, load, network, uptime and filesystems of the Docker host | Instance page, **Host** tab | node-exporter |
| Metrics a project declares, e.g. an app's requests or a device's battery | Project page, **Metrics** card | anything in Prometheus |

The dashboard only reads: it asks the Prometheus API (`/api/v1/query_range`, `/api/v1/query`) when a page shows the
charts, and stores nothing. Any Prometheus-compatible API works: Prometheus, VictoriaMetrics, Mimir, Thanos. The
**Metrics** tab of an instance is something else: doco-cd's own metrics, scraped from `metrics-url`.

```yaml
dashboard:
  instances:
    prod:
      prometheus:
        url: http://prometheus:9090
        labels:            # label values that mark this host's series (and alerts)
          host: prod-docker-1
        # container-labels:  # only when your Prometheus renames cAdvisor's labels
        #   project: container_label_com_docker_compose_project
        #   service: container_label_com_docker_compose_service
```

For the single instance from the environment: `DOCO_CD_PROMETHEUS_URL`, `DOCO_CD_PROMETHEUS_LABELS=host=prod-docker-1`
and, if needed, `DOCO_CD_PROMETHEUS_CONTAINER_LABELS=project=...,service=...`.

## Stacked charts

Charts whose series add up have a **Lines | Stacked** switch. Stacked draws the series as areas on top of each other,
so the top edge is the sum of all series. The tooltip and the values table add the total. This applies to CPU and
memory per service or per project, to network received and sent, and to the metrics a project declares with
`.stack: true`. CPU, memory and the declared metrics start stacked, the network starts as lines. Host CPU, host memory
(used against total) and load have no switch, because a sum of those would mean nothing. The browser remembers the
choice per chart. When a chart has more than 20 series and left some out, the total covers only the series shown.

## Setting up the exporters

Run cAdvisor and node-exporter on each Docker host, and let Prometheus scrape them with the labels of
`prometheus.labels`:

```yaml
services:
  cadvisor:
    image: gcr.io/cadvisor/cadvisor:v0.55.1
    restart: unless-stopped
    privileged: true
    devices: [/dev/kmsg]
    command:
      - --docker_only=true
      - --housekeeping_interval=30s
      - --enable_metrics=cpu,memory,network
      # Only the Compose labels become series labels; all others would multiply the series
      - --store_container_labels=false
      - --whitelisted_container_labels=com.docker.compose.project,com.docker.compose.service
    volumes:
      - /:/rootfs:ro
      - /var/run:/var/run:ro
      - /sys:/sys:ro
      - /var/lib/docker/:/var/lib/docker:ro   # Docker's data root, if it lives elsewhere on your host
      - /dev/disk/:/dev/disk:ro
    ports: ["8080:8080"]

  node-exporter:
    image: prom/node-exporter:v1.13.1
    restart: unless-stopped
    # The host's network and processes, not the container's: otherwise the network chart shows only the
    # exporter's own traffic
    network_mode: host
    pid: host
    volumes:
      - /:/host:ro,rslave
    command: [--path.rootfs=/host]
```

```yaml
# prometheus.yml
scrape_configs:
  - job_name: cadvisor
    scrape_interval: 30s
    static_configs:
      - targets: ['prod-docker-1:8080']
        labels: {host: prod-docker-1}
  - job_name: node
    static_configs:
      - targets: ['prod-docker-1:9100']
        labels: {host: prod-docker-1}
```

Neither exporter has authentication; keep their ports on a private network. When the series are missing, the
Metrics card and the Host tab say so and name the exporter.

Alert rules on these series show up on the project too, when the alert carries the `project` label (see
[Alerts](alerts.md)). With cAdvisor, copy it from `container_label_com_docker_compose_project`:

```yaml
- alert: ContainerMemoryHigh
  expr: |
    label_replace(
      container_memory_working_set_bytes{container_label_com_docker_compose_project!=""} > 1.5e9,
      "project", "$1", "container_label_com_docker_compose_project", "(.*)")
```

## Metrics a project declares

Many applications have metrics that say more than CPU and memory: requests, queue lengths, a device's battery. Their
series rarely carry the Compose project, so the project names them itself, with labels on a service in its compose
file:

```yaml
services:
  ntfy:
    labels:
      # short form: the id and the query ($$ is a literal $ in compose files)
      doco-cd-dashboard.metric.messages: sum(rate(ntfy_messages_published_success[$$__rate_interval]))
      # long form
      doco-cd-dashboard.metric.battery.query: zigbee2mqtt_device_battery
      doco-cd-dashboard.metric.battery.title: Battery
      doco-cd-dashboard.metric.battery.unit: percent
      doco-cd-dashboard.metric.battery.legend: "{{friendly_name}}"
      # parts of a whole: stacked areas, the top edge is the total
      doco-cd-dashboard.metric.levels.query: sum by (level) (rate(log_lines_total{host="prod-docker-1"}[$$__rate_interval]))
      doco-cd-dashboard.metric.levels.stack: "true"
```

| Label `doco-cd-dashboard.metric.<id>...` | |
| --- | --- |
| `<id>` or `<id>.query` | The PromQL, run as a range query over the chosen time range |
| `<id>.title` | Chart title (default: the id) |
| `<id>.unit` | `count`, `bytes`, `bytes/s`, `seconds`, `percent` (0–100), `ratio` (0–1) or `cores` (1 = one core, shown as %); without it, plain numbers |
| `<id>.legend` | Name of each series, with `{{label}}` for its label values; default: its labels as `name=value` |
| `<id>.stack` | `true`: the series are parts of a whole (requests by status, log lines by level), so the chart starts as [stacked areas](#stacked-charts) whose top edge is the total. Default `false`: one line per series |

- `<id>`: lower-case letters, digits and dashes. Each project shows up to 12 metrics, in the order of their ids.
- `$__rate_interval` becomes the window that suits the range: two steps, at least two minutes.
- The query runs as written. The dashboard adds no labels, so narrow it to the right host or job yourself.
- Each chart keeps the 20 largest series.
- When several services declare the same id differently, the first service by name wins.
- A definition with a mistake (an invalid id, no query, an unknown unit, a `stack` other than `true` or `false`) shows
  as a chart with the error, as does a query Prometheus rejects.
- In compose files write `$$__rate_interval`, as above: compose would replace `$__rate_interval` by an empty
  variable, and Prometheus would reject the query.

## Who sees what

- Container metrics are narrowed to the project on the server: every tenant that sees the project sees them.
- [Hidden projects](configuration.md#hiding-projects) are left out of the instance's charts and sums.
- The **Containers** tab of an instance charts all containers of Compose projects on the host, also projects doco-cd
  does not deploy. For a tenant limited to repositories it charts only that tenant's projects, and the sums on the
  card and in the projects table cover only those.
- Host metrics, and the metrics projects declare, show only to tenants without a repository limit
  (`tenants.<id>.repositories`). A declared query can read any series of that Prometheus, so a repository could
  otherwise show other teams' data to its tenant.
- The browser never sends PromQL. It asks for a project's charts by range; the server builds or looks up the
  queries. Each chart shows the query that ran.

## Limits

- Network sums count only interfaces that carry their own traffic. They leave out loopback and the interfaces that
  pass on the traffic of others: bridges (`br-*`, `br0`, `docker*`, `virbr*`, `lxcbr*`, `lxdbr*`), bonds (`bond*`,
  whose member NICs carry the same traffic), veths and dummies. On a NAS whose NIC sits in a bridge (QNAP: `eth2` in
  `br0`) the traffic would otherwise count twice. For node-exporter on such a host,
  `--collector.netdev.device-include=^eth[0-9]+$` keeps only the NICs in the first place.
- A container on the host network (`network_mode: host`) shows the traffic of the host's NICs, not only its own.

- Container and host metrics cover the instance's first Docker context: the host the labels describe.
- Swarm stacks have no metrics yet.
