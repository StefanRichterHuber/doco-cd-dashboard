# doco-cd dashboard

A web dashboard for [doco-cd](https://doco.cd), the GitOps tool that deploys Docker Compose projects and Swarm stacks
from Git. It shows what your doco-cd instances have deployed, whether it is healthy and up to date, and lets your
team act on it. Several doco-cd instances fit into one dashboard, and your identity provider's groups decide who
sees and may do what.

> **Unofficial.** This project is not affiliated with or endorsed by the doco-cd project. It only uses doco-cd's
> public [REST API](https://doco.cd/latest/Endpoints/REST-API/).

![Overview of a tenant: what needs attention, key figures, instance health and an activity heatmap](docs/images/overview.png)

## Why

With doco-cd you push to Git, and it deploys. That is the point of GitOps, but it leaves questions that Git cannot
answer:

- Did the last push actually deploy, and did it succeed?
- Which commit is running on which host, and is it behind its branch?
- Are all containers up? When does the backup job run next, and did its last run fail?
- Where is that service reachable, and what did it log just now?

The dashboard answers them on one page per host and project. It also gives people who should not have shell access
to the Docker hosts a safe way to restart a project, run a job or trigger a deployment.

## Features

### See what is deployed

- **Overview**: what needs attention across all instances, worst first: services that are down or fail their
  health check, failed jobs and deploys, firing alerts, errors in the logs, and checks a project declares in its
  labels. Below that, every instance's health and doco-cd version, key figures and an activity heatmap. See
  [Needs attention](docs/signals.md).
- **Projects**: each Compose project with its containers, state, health, images and labels, sortable and filterable
  (deployed by doco-cd or not, healthy or not, services or jobs, and by the containers' labels). Secret-looking label
  values are masked. Projects doco-cd did not deploy, or that carry a label, can be hidden. See [Hiding projects](docs/configuration.md#hiding-projects).
- **Links and details from labels**: published ports, Traefik routes and the source repository become clickable
  links. Job schedules, Traefik access rules and Watchtower settings are shown in plain words. See
  [Annotations](docs/annotations.md).
- **Stacks** (Swarm): services with their replicas and tasks.
- **Runs**: every deployment of every instance (webhook, poll, scheduled job), filterable.
- **Repositories**: the deployed commit per instance, compared to the current head of the branch or tag (drift).
- **Jobs and sync windows**: scheduled jobs with their next and last run; allow and deny windows with their current
  state.
- **Metrics**: charts from doco-cd's Prometheus endpoint (deployments, durations, polls, webhooks, job runs).
- **Logs** (optional): a project's container logs from [VictoriaLogs](https://docs.victoriametrics.com/victorialogs/),
  filtered by service, level and text, or followed live, with lines per level over time and the deploys marked. See
  [Logs](docs/logs.md).
- **Alerts** (optional): the firing and pending alerts of your Prometheus, on the project they are about. See
  [Alerts](docs/alerts.md).
- **Container and host metrics** (optional): CPU, memory and network per project and service (cAdvisor), summed up
  per instance, the Docker host (node-exporter), and metrics a project declares in its labels, from your Prometheus.
  Charts whose series add up can switch between lines and stacked areas that show their sum. See [Metrics](docs/metrics.md).
- Ask from an AI agent: a read-only MCP endpoint answers with what the user may see. See [MCP](docs/mcp.md).

### Act on it

- Start, stop, restart and recreate Compose projects; scale, restart and run Swarm services.
- Run a scheduled job now; ask doco-cd to deploy a repository now.
- Open an issue in the project's repository about its errors or an alert, from your own templates, which can also
  start a Git bot. Or let Alertmanager's alerts open issues, restart a project or run a job, as declared in its
  labels. See [Issues and reactions](docs/reactions.md).
- Admins: remove projects and stacks (optionally with volumes and images), compact Git mirrors.

### Share it safely

- Login with OpenID Connect (Keycloak, Authentik, Authelia, Zitadel, Entra ID, Nextcloud ...).
- **Tenants**: each team sees only its instances, the projects deployed from its repositories, or the projects that
  carry its labels (with wildcards, e.g. `team: "shop-*"`).
- **Roles** per tenant: viewer, operator, admin, mapped from your identity provider's groups.
- doco-cd API keys and Git tokens stay on the server; every action is written to an audit log.
- Health checks for the dashboard and for every doco-cd instance and Git repository it watches.
- Live updates: open pages update as soon as the dashboard sees a change on an instance.

## Screenshots

A Compose project: its source with links to the repository and the deployed commit, its containers with state,
published ports, Traefik routes and access rules, and the schedule of its backup job.

![Project page with containers, links and job schedule](docs/images/project.png)

The projects of an instance, with their state, deployed revision and links:

![Projects list of an instance](docs/images/projects.png)

Repositories: the revision deployed on each instance compared to the branch or tag, and "Deploy now":

![Repositories with deployed revision per instance](docs/images/repositories.png)

The screenshots show the dashboard's test data.

## How it works

The dashboard asks each doco-cd instance for its state every few seconds (15 by default) through doco-cd's REST API
and keeps the result in memory. Browsers see that state, narrowed to their tenant, and are told when it changes.
When someone clicks an action, the dashboard checks their role and calls doco-cd with that instance's API key.

There is no database: all configuration is one YAML file (or, for a single doco-cd instance, a few environment
variables), and the dashboard can be replaced or restarted at any time. Deployment history comes from doco-cd, which keeps it in memory for 7 days.

More detail: [Architecture](docs/architecture.md).

## Getting started

You need a running doco-cd whose HTTP port the dashboard can reach, an OpenID Connect identity provider, and Docker.
Just want to look at it first? The [Quick start](#quick-start) needs neither a login nor a configuration file.

**1. Create an API key in doco-cd.** Add a key to doco-cd's `API_KEYS`. Its role limits what anyone can do through
the dashboard: `inspect` for viewing only, `write` to also start, stop and deploy, `full` to also remove. See
[doco-cd API keys](docs/configuration.md#doco-cd-api-keys).

**2. Register an OIDC client** at your identity provider: authorization code flow, confidential client, with
`https://<dashboard host>/` as redirect URI and post-logout redirect URI. Make sure the ID token (or userinfo)
contains the user's groups.

**3. Write a `dashboard.yaml`.** A minimal one, with one instance and one team:

```yaml
dashboard:
  instances:
    prod:
      url: https://cd.example.com       # doco-cd's HTTP port, without /v1
      api-key: ${DOCO_PROD_API_KEY}      # from the environment
  tenants:
    platform:
      instances: [prod]
      roles:
        viewer: [developers]             # groups from your identity provider
        operator: [platform-team]
        admin: [platform-admins]
```

[examples/dashboard.yaml](examples/dashboard.yaml) shows every option with comments.

**4. Start it.** [examples/compose.yaml](examples/compose.yaml) runs the dashboard behind Traefik:

```sh
cp .env.example .env    # fill in host name, OIDC client and API key
docker compose -f examples/compose.yaml up -d
```

The image is `ghcr.io/stefanrichterhuber/doco-cd-dashboard` for amd64 and arm64: `latest` is the newest release,
`1`, `1.2` and `1.2.3` pin a release, `main` is the current development state. The UI is on port 8080, health checks
on port 9000. No reverse proxy? See [plain HTTP on a private network](docs/configuration.md#network).

**5. Log in.** Open the dashboard and log in. If you land on a "No tenant" page, none of your groups is in a tenant's
roles: that page lists the groups the dashboard received from your identity provider, so you can fix the mapping.

If `dashboard.yaml` has errors, the dashboard does not start and logs all of them at once.

## Quick start

To try the dashboard, or to run it on a network you trust: no login, no configuration file, only the address of
doco-cd and an API key. Save this as `compose.yaml`, fill in the two values, run `docker compose up -d` and open
`http://<host>:8080`:

```yaml
services:
  dashboard:
    image: ghcr.io/stefanrichterhuber/doco-cd-dashboard:latest
    ports: ["8080:8080"]
    environment:
      DOCO_CD_URL: http://192.168.1.10:8090   # doco-cd's HTTP port
      DOCO_CD_API_KEY: change-me              # from doco-cd's API_KEYS; role inspect is enough to look
      DASHBOARD_AUTH_MODE: none               # no login: everyone who reaches port 8080 is a viewer
      DOCO_CD_LOGS_URL: http://victorialogs:9428   # optional: logs
      DOCO_CD_PROMETHEUS_URL: http://prometheus:9090   # optional: metrics
      DOCO_CD_PROMETHEUS_LABELS: host=docker           # optional: metrics

  # Optional: container logs of this host for the Logs card. Run on the host doco-cd deploys to.
  victorialogs:
    image: victoriametrics/victoria-logs:v1.55.0
    command: ["-storageDataPath=/vlogs", "-retentionPeriod=14d"]
    volumes: ["vlogs:/vlogs"]
  vector:
    image: timberio/vector:0.63.0-distroless-libc
    command: ["--config", "/etc/vector/vector.yaml"]
    volumes: ["/var/run/docker.sock:/var/run/docker.sock:ro"]
    configs: [{ source: vector, target: /etc/vector/vector.yaml }]

  # Optional: CPU, memory and network of this host's containers for the Metrics card and the projects table
  prometheus:
    image: prom/prometheus:v3.16.0
    command: ["--config.file=/etc/prometheus/prometheus.yml", "--storage.tsdb.retention.time=15d"]
    volumes: ["prometheus:/prometheus"]
    configs: [{ source: prometheus, target: /etc/prometheus/prometheus.yml }]
  cadvisor:
    image: gcr.io/cadvisor/cadvisor:v0.55.1
    command: ["--docker_only=true", "--enable_metrics=cpu,memory,network", "--store_container_labels=false",
              "--whitelisted_container_labels=com.docker.compose.project,com.docker.compose.service"]
    volumes: ["/:/rootfs:ro", "/var/run:/var/run:ro", "/sys:/sys:ro", "/var/lib/docker/:/var/lib/docker:ro"]

configs:
  prometheus:
    content: |
      scrape_configs:
        - job_name: cadvisor
          static_configs: [{ targets: ["cadvisor:8080"], labels: { host: docker } }]
  vector:
    content: |
      sources:
        docker: { type: docker_logs }
      transforms:
        shaped:
          type: remap
          inputs: [docker]
          source: |
            .host = "docker"
            .project = string(.label."com.docker.compose.project") ?? "none"
            .service = string(.label."com.docker.compose.service") ?? string(.container_name) ?? "unknown"
            .container = del(.container_name)
            del(.label)
      sinks:
        victorialogs:
          type: elasticsearch
          inputs: [shaped]
          endpoints: ["http://victorialogs:9428/insert/elasticsearch/"]
          api_version: v8
          healthcheck: { enabled: false }
          query: { _msg_field: message, _time_field: timestamp, _stream_fields: "host,project,service" }

volumes:
  vlogs:
  prometheus:
```

Without logs, leave out `DOCO_CD_LOGS_URL`, `victorialogs`, `vector` and the `vector` config. Without metrics, leave out
the `DOCO_CD_PROMETHEUS_*` lines, `prometheus`, `cadvisor` and the `prometheus` config; with a Prometheus of your own,
point `DOCO_CD_PROMETHEUS_URL` at it instead (see [Metrics](docs/metrics.md)). Needs Docker Compose v2.23 or newer.
[examples/compose.quickstart.yaml](examples/compose.quickstart.yaml) is the same with comments and log levels.

> **No login means: anyone who can reach port 8080 sees everything.** With
> `DASHBOARD_AUTH_ANONYMOUS_ROLE: operator` they can also restart and deploy. Use it only on a network you trust,
> and give doco-cd's key no more rights than that. See [Without login](docs/configuration.md#without-login).

## Documentation

| Topic | |
| --- | --- |
| [Configuration](docs/configuration.md) | Environment variables, identity providers, reverse proxy or plain HTTP, every `dashboard.yaml` option, roles, API keys |
| [Annotations](docs/annotations.md) | Links and details from labels and ports, and how to turn them off |
| [Needs attention](docs/signals.md) | What the overview lists as needing attention, thresholds, checks projects declare, turning signals off |
| [Logs](docs/logs.md) | Setting up VictoriaLogs and a log agent for the Logs card |
| [Alerts](docs/alerts.md) | Showing Prometheus alerts on their projects |
| [Metrics](docs/metrics.md) | Container and host metrics from Prometheus, and metrics projects declare |
| [Issues and reactions](docs/reactions.md) | Issues in the project's repository, issue templates, reactions to alerts |
| [MCP](docs/mcp.md) | The read-only MCP endpoint for AI agents, and when to use the data sources' own MCP servers |
| [Operations](docs/operations.md) | Image tags, health checks, audit log, security notes |
| [Architecture](docs/architecture.md) | How the dashboard works inside, and how to extend it |
| [Development](docs/development.md) | Building, testing and releasing |

## Compatibility

Developed and tested against doco-cd 0.139. The dashboard only uses doco-cd's REST API. When the API key lacks a
permission or doco-cd does not answer a request, the affected section of the page says so, and the rest keeps
working.

## Contributing

Issues and pull requests are welcome. [docs/development.md](docs/development.md) explains how to run the dashboard
locally against a fake doco-cd, without a Docker host.

## License

[Apache License 2.0](LICENSE).

The icons are from [Font Awesome Free](https://fontawesome.com) 7.3.1 by Fonticons, Inc., licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The UI components are [Web Awesome](https://webawesome.com)
and [Lit](https://lit.dev).
