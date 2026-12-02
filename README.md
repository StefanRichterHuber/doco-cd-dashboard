# doco-cd dashboard

A web dashboard and management board for [doco-cd](https://doco.cd), the GitOps tool that deploys Docker Compose
projects and Swarm stacks from Git. You get one place to see and control several doco-cd instances and the
repositories they deploy. Tenants and OpenID Connect groups decide who sees what.

> **Unofficial.** This project is not affiliated with or endorsed by the doco-cd project. It only uses doco-cd's
> public [REST API](https://doco.cd/latest/Endpoints/REST-API/).

## Features

- **Overview** per tenant:
  - instance health and version
  - KPIs: instances up, projects running, runs and success rate over 24 h, failing jobs
  - recent runs, an activity heatmap, failing scheduled jobs and active sync windows
- **Runs**: deployments of all instances (webhook, poll, scheduled job, mirror compaction), filterable.
- **Projects**: Compose projects with their containers, images, health and labels (secret-looking label values are masked).
  - Operators: start, stop, restart, recreate.
  - Admins: remove, optionally with volumes and images.
- **Stacks** (Swarm): services and their tasks.
  - Operators: scale, restart, run.
  - Admins: remove.
- **Jobs and sync windows**: scheduled jobs with their next and last run, and "Run now". Allow and deny windows with their current state.
- **Repositories**:
  - The deployed revision per instance, compared to the current head of the branch or tag (drift).
  - "Deploy now" asks doco-cd to poll the repository once.
  - Admins: Git mirror compaction.
- **Metrics**: charts from doco-cd's Prometheus endpoint (deployments, durations, polls, webhooks, job runs, mirror size), kept in memory.
- **Logs** (optional): container logs of a project from a [VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) store, filtered by service, level and text, over the last 15 minutes to 14 days, or followed live. See [Logs](#logs).
- **Health checks** for the dashboard and its dependencies: is every doco-cd instance reachable with a valid key, and is every Git repository reachable (with optional tokens for private repositories).
- **Live updates** in the browser via server-sent events. **Audit log** of every action.

## How it works

The dashboard asks each doco-cd instance for its state at a fixed interval and keeps the result in memory. Browsers
read that snapshot, narrowed to their tenant, and are told when it changes. Actions go through the dashboard, which
checks the user's role and calls doco-cd with the instance's API key. Browsers never see an API key or Git token.

There is no database. All configuration lives in one YAML file. Runs come from doco-cd, which also keeps them only in
memory (for 7 days), so they start over when doco-cd restarts.

## Quick start

1. Create an API key in doco-cd (see [API keys](#doco-cd-api-keys)) and make sure its HTTP port is reachable from where
   the dashboard runs.
2. Register an OIDC client at your identity provider (Keycloak, Authentik, Authelia, Zitadel, Entra ID ...) with the
   authorization code flow. Use `https://<dashboard host>/` as redirect URI and post-logout redirect URI.
3. Write a `dashboard.yaml`, starting from [examples/dashboard.yaml](examples/dashboard.yaml).
4. Start the container; [examples/compose.yaml](examples/compose.yaml) is a complete example behind Traefik:

   ```sh
   cp .env.example .env   # fill in OIDC client, host name and secrets
   docker compose -f examples/compose.yaml up -d
   ```

The image is `ghcr.io/stefanrichterhuber/doco-cd-dashboard` (amd64 and arm64). Its tags are the release versions
(`1.2.3`, `1.2`, `1`), `latest` for the newest release and `main` for the current development state. It serves the
UI on port 8080 and the health endpoints on port 9000. It reads its configuration from `/config/dashboard.yaml`; set
`DASHBOARD_CONFIG` to change the path.

If the configuration is invalid, the dashboard does not start. It logs every problem at once:

```text
Invalid dashboard configuration:
 - dashboard.instances.a.url must be an absolute http(s) URL: ftp://nope
 - dashboard.tenants.t.instances: unknown instance 'missing'
```

## Configuration

### Environment

| Variable | Purpose |
| --- | --- |
| `QUARKUS_OIDC_AUTH_SERVER_URL` | Issuer URL of the identity provider, e.g. `https://login.example.com/realms/example` |
| `QUARKUS_OIDC_CLIENT_ID`, `QUARKUS_OIDC_CREDENTIALS_SECRET` | The OIDC client |
| `QUARKUS_OIDC_ROLES_ROLE_CLAIM_PATH` | Claim that holds the user's groups, when it is not `groups` (or Keycloak's `realm_access/roles`), e.g. `roles` |
| `QUARKUS_OIDC_ROLES_SOURCE=userinfo` | For providers that put groups only into the userinfo response (also set `QUARKUS_OIDC_AUTHENTICATION_USER_INFO_REQUIRED=true`) |
| `QUARKUS_HTTP_HOST_VALIDATION_ALLOWED_HOSTS` | Public host name(s); requests for other hosts are refused |
| `DASHBOARD_CONFIG` | Path of the YAML configuration (default `/config/dashboard.yaml`) |

**Nextcloud** as identity provider (OpenID Connect app): request the groups scope and read the groups from
userinfo:

```sh
QUARKUS_OIDC_AUTHENTICATION_SCOPES=profile,email,groups
QUARKUS_OIDC_ROLES_SOURCE=userinfo
QUARKUS_OIDC_AUTHENTICATION_USER_INFO_REQUIRED=true
```

If a user ends up on the "No tenant" page, that page lists the groups the dashboard received and the claims in the
ID token, so you can see what is missing.

The dashboard trusts `X-Forwarded-*` and `Forwarded` headers. The reverse proxy in front of it must set them, so the
redirect URI sent to the identity provider uses the public URL.

Any value in `dashboard.yaml` may reference an environment variable as `${NAME}`. Use that, or the `*-file`
settings, to keep API keys and tokens out of the file.

### `dashboard.yaml`

See [examples/dashboard.yaml](examples/dashboard.yaml) for a commented example.

| Key | Default | Meaning |
| --- | --- | --- |
| `refresh-interval` | `15s` | How often each instance is asked for its state |
| `metrics-retention` | `24h` | How long metric samples are kept for the charts |
| `admin-groups` | – | Groups that are admin in every tenant |
| `masked-labels` | names containing password, secret, token, api key, credential, private key | Regular expression for label names whose values are hidden |
| **`instances.<id>`** | | A doco-cd instance |
| `.name` | id | Display name |
| `.url` | required | doco-cd's `HTTP_PORT` base URL, without `/v1` |
| `.api-key` / `.api-key-file` | one required | API key from doco-cd's `API_KEYS` |
| `.metrics-url` | – | doco-cd's `METRICS_PORT` endpoint, e.g. `http://doco-cd:9120/metrics`; enables the Metrics tab and the version display |
| `.logs.url` | – | VictoriaLogs base URL, e.g. `http://victorialogs:9428`; enables the Logs card of the projects (see [Logs](#logs)) |
| `.logs.host` | required with `.logs.url` | Value of the `host` field for this instance's host |
| `.contexts` | `[default]` | Docker contexts doco-cd manages on this host |
| `.swarm` | `auto` | `auto`, `true` or `false`: whether to show stacks |
| `.timeout` / `.action-timeout` | `10s` / `120s` | For reading state / for actions |
| `.tls.trust-store`, `.tls.trust-store-password` | – | PKCS12 or JKS trust store for a private CA |
| `.tls.insecure` | `false` | Accept any certificate (testing only) |
| **`repositories.<id>`** | | A Git repository deployed by the instances |
| `.name` | id | Display name |
| `.url` | required | Clone URL, as doco-cd uses it (HTTPS or SSH) |
| `.reference` | remote HEAD | Branch or tag |
| `.instances` | all of the tenant | Instances "Deploy now" may ask to poll it |
| `.auth.token` / `.auth.token-file` | – | Access token for a private repository (HTTPS only) |
| `.auth.username` | `x-access-token` | User name sent with the token. GitHub: `x-access-token`, GitLab: `oauth2`, Gitea/Forgejo: any |
| `.auth.allow-insecure` | `false` | Allow sending the token over plain HTTP |
| **`tenants.<id>`** | | Who sees what |
| `.name` | id | Display name |
| `.instances` | required | Instances of the tenant |
| `.repositories` | – | When set, the tenant only sees runs, projects, stacks, jobs and sync windows of these repositories |
| `.roles.viewer` / `.operator` / `.admin` | – | Groups per role; at least one is required |
| **`health`** | | |
| `.dependencies-in-readiness` | `false` | Whether unreachable instances or repositories make `/q/health/ready` fail |
| `.git-interval` / `.git-timeout` | `5m` / `10s` | How often and how long repositories are probed |

### Roles

A user's role in a tenant is the highest role any of their groups grants. Groups in `admin-groups` are admin
everywhere. Users who belong to no tenant see a "no access" page. Tenants a user does not belong to answer
"not found", just like tenants that do not exist.

| Dashboard role | May |
| --- | --- |
| viewer | See everything of the tenant |
| operator | ... and start, stop, restart, recreate projects; scale, restart, run stack services; run jobs; deploy repositories |
| admin | ... and remove projects and stacks; compact Git mirrors |

### doco-cd API keys

The dashboard uses one doco-cd API key per instance for all its users. That key's
[role or permissions](https://doco.cd/latest/Endpoints/REST-API/) limit what anybody can do through the dashboard,
whatever their dashboard role. Give it only what your users need:

| Use | doco-cd key |
| --- | --- |
| Viewing only | `role: inspect` |
| Viewers and operators | `role: write` |
| Including removal of projects and stacks | `role: full` |

You can also list permissions explicitly. The dashboard reads with `runs:read`, `jobs:read`, `sync_windows:read`,
`projects:inspect` and `stacks:inspect`. Its actions need `projects:control`, `projects:delete`, `stacks:control`,
`stacks:delete`, `jobs:trigger`, `poll:trigger` and `mirrors:compact`. When the key lacks a permission, the
dashboard says which one, both on the page that needs it and in the health checks.

## Health checks

All of them are on the management port 9000.

| Endpoint | Checks |
| --- | --- |
| `/q/health/live` | The dashboard is running |
| `/q/health/ready` | The configuration is valid (and the dependencies, with `health.dependencies-in-readiness: true`) |
| `/q/health/well`, `/q/health/group/dependencies` | One entry per doco-cd instance and per Git repository |

The dependency checks report the result of the last background check. They never call doco-cd or Git themselves,
so polling them is cheap.

- **doco-cd instances**: DOWN when the instance is unreachable, a TLS error occurs, or the key is rejected. DEGRADED
  (reported as UP, with the reason) when the key lacks permissions. The data includes latency, version and the
  metrics endpoint.
- **Git repositories** (HTTPS): DOWN when the server is unreachable, rejects or requires the token, or the reference
  does not exist. Otherwise UP, with the commit the reference points to. SSH URLs are reported as UP with
  `checked: false`.

No check result contains a key, token or credentials.

The Connections page shows the same results to tenant admins, for the instances and repositories of their tenant.

## Security notes

- API keys and Git tokens stay on the server. URLs are shown without credentials.
- Every change goes through the dashboard's JSON API. That API requires a CSRF token, checks the user's role and the
  tenant, and writes an audit line: logger `audit`, with user, tenant, instance, action, target and result. Route it
  with `quarkus.log.category."audit".handlers` if you keep audit logs separately.
- Git tokens are used only by the dashboard (health check, current revision, drift). doco-cd's poll API has no
  per-repository credentials, so for private repositories doco-cd still needs its own `GIT_ACCESS_TOKEN`.
- doco-cd's API does not expose container logs. The Logs card reads them from a separate log store, with a query
  the dashboard builds from the user's filters (never raw LogsQL from the browser), always limited to one project
  the user's tenant can see.

## Logs

doco-cd has no log API, so container logs come from a log store. The dashboard reads
[VictoriaLogs](https://docs.victoriametrics.com/victorialogs/) and expects these fields on every line, as a log
agent such as [Vector](https://vector.dev) (`docker_logs` source) can set them:

| Field | Value |
| --- | --- |
| `_msg`, `_time` | The line and its time |
| `host` | The Docker host; `instances.<id>.logs.host` selects it |
| `project`, `service` | The labels `com.docker.compose.project` and `com.docker.compose.service` |
| `container`, `stream` | Container name, `stdout` or `stderr` |
| `level` | `error`, `warn`, `info`, `debug` or `unknown` (optional; parsed from the line by the agent) |

A Vector transform that sets them from the `docker_logs` source:

```yaml
transforms:
  shaped:
    type: remap
    inputs: [docker]
    source: |
      .host = "my-docker-host"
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
    healthcheck:
      enabled: false
    query:
      _msg_field: message
      _time_field: timestamp
      _stream_fields: host,project,service
```

The Logs card shows up to 500 lines of the chosen time range (the newest, when there are more) and its LogsQL query,
for the VictoriaLogs web UI. **Live** appends new lines as VictoriaLogs receives them, a few seconds late
(`/select/logsql/tail`, relayed as server-sent events); at most 2000 lines stay in the browser. The log store only
covers the host of the instance's first Docker context: projects of other contexts have no Logs card.
VictoriaLogs has no authentication of its own; keep it on a private network.

## Development

See [docs/development.md](docs/development.md).

## License

[Apache License 2.0](LICENSE).

The icons are from [Font Awesome Free](https://fontawesome.com) 7.3.1 by Fonticons, Inc., licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The UI components are [Web Awesome](https://webawesome.com)
and [Lit](https://lit.dev).
