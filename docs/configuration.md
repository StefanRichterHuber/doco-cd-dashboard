# Configuration

The dashboard is configured with environment variables (login, network) and one YAML file (instances, repositories,
tenants). [examples/dashboard.yaml](../examples/dashboard.yaml) is a commented example of the file, and
[.env.example](../.env.example) of the environment.

## Environment

| Variable | Purpose |
| --- | --- |
| `QUARKUS_OIDC_AUTH_SERVER_URL` | Issuer URL of the identity provider, e.g. `https://login.example.com/realms/example` |
| `QUARKUS_OIDC_CLIENT_ID`, `QUARKUS_OIDC_CREDENTIALS_SECRET` | The OIDC client |
| `QUARKUS_OIDC_ROLES_ROLE_CLAIM_PATH` | Claim that holds the user's groups, when it is not `groups` (or Keycloak's `realm_access/roles`), e.g. `roles` |
| `QUARKUS_OIDC_ROLES_SOURCE=userinfo` | For providers that put groups only into the userinfo response (also set `QUARKUS_OIDC_AUTHENTICATION_USER_INFO_REQUIRED=true`) |
| `QUARKUS_HTTP_HOST_VALIDATION_ALLOWED_HOSTS` | Host name(s) the dashboard is reached at; requests for other hosts are refused |
| `DASHBOARD_CONFIG` | Path of the YAML configuration (default `/config/dashboard.yaml`); optional when `DOCO_CD_URL` is set |
| `DASHBOARD_AUTH_MODE`, `DASHBOARD_AUTH_ANONYMOUS_ROLE` | `none` turns login off; see [Without login](#without-login) |

**One doco-cd instance without a configuration file.** These variables add an instance with the id `doco-cd`. With
`DASHBOARD_AUTH_MODE=none`, they are a complete configuration:

| Variable | Purpose |
| --- | --- |
| `DOCO_CD_URL` | doco-cd's `HTTP_PORT` base URL, without `/v1` |
| `DOCO_CD_API_KEY` | API key from doco-cd's `API_KEYS` |
| `DOCO_CD_METRICS_URL` | Optional: doco-cd's metrics endpoint, e.g. `http://doco-cd:9120/metrics` |
| `DOCO_CD_PUBLISHED_HOST` | Optional: host for the port links (see `published-host` below) |
| `DOCO_CD_LOGS_URL`, `DOCO_CD_LOGS_HOST` | Optional: VictoriaLogs URL and the `host` field of this host's logs (default `docker`); see [Logs](logs.md) |
| `DOCO_CD_PROMETHEUS_URL`, `DOCO_CD_PROMETHEUS_LABELS` | Optional: Prometheus API for this host's alerts and metrics, and the labels that mark them (`host=my-host,env=prod`); see [Alerts](alerts.md) and [Metrics](metrics.md) |
| `DOCO_CD_PROMETHEUS_CONTAINER_LABELS` | Optional: other names for cAdvisor's project and service labels (`project=...,service=...`) |

They can be combined with a `dashboard.yaml` that configures more instances, repositories or tenants.

Any value in `dashboard.yaml` may reference an environment variable as `${NAME}`. Use that, or the `*-file`
settings, to keep API keys and tokens out of the file.

## Identity provider

Register a confidential client with the authorization code flow. Its redirect URI and post-logout redirect URI are
the dashboard's root URL, e.g. `https://dashboard.example.com/`.

The dashboard needs the user's groups. It reads the `groups` claim of the ID token (or Keycloak's
`realm_access/roles`); set `QUARKUS_OIDC_ROLES_ROLE_CLAIM_PATH` for another claim.

**Nextcloud** (OpenID Connect app): request the groups scope and read the groups from userinfo:

```sh
QUARKUS_OIDC_AUTHENTICATION_SCOPES=profile,email,groups
QUARKUS_OIDC_ROLES_SOURCE=userinfo
QUARKUS_OIDC_AUTHENTICATION_USER_INFO_REQUIRED=true
```

**Troubleshooting**: a user who belongs to no tenant lands on the "No tenant" page. It lists the groups the
dashboard received and the claims in the ID token, so you can see what is missing.

## Without login

```yaml
dashboard:
  auth:
    mode: none              # oidc (default) | none
    anonymous-role: viewer  # viewer (default) | operator | admin
```

or `DASHBOARD_AUTH_MODE=none` and `DASHBOARD_AUTH_ANONYMOUS_ROLE=operator`. Everyone who can reach the dashboard is
then `anonymous`, with that role in every tenant. Without any `tenants`, the dashboard makes up one with all
instances and repositories; tenants' `roles` are ignored. No identity provider is needed: the OIDC settings are
not read.

Meant for trying the dashboard and for networks you trust. What stays in place, and what you should add:

- **Off by default.** It is never a fallback: a dashboard without OIDC settings and without this mode does not start.
- **Read-only by default.** Raise `anonymous-role` only if everyone on the network may restart and deploy.
- **Limit the API key.** doco-cd's key caps what anyone can do; `role: inspect` keeps the dashboard read-only even
  if the role is raised.
- **Visible.** Every page shows "No login · everyone is viewer", and the dashboard logs a warning at startup.
- **CSRF and host checks remain.** A web page someone on the network opens cannot trigger actions. Set
  `QUARKUS_HTTP_HOST_VALIDATION_ALLOWED_HOSTS` to the names you reach the dashboard by, to block DNS rebinding.
- **Audit.** Actions are logged as `user=anonymous` with the client's address.

The defaults are then those for plain HTTP without a reverse proxy: the CSRF cookie also works without HTTPS,
and `X-Forwarded-*` headers are ignored, so no client can fake its address in the audit log. Behind a reverse proxy,
set `QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING=true` (and, with HTTPS, `QUARKUS_REST_CSRF_COOKIE_FORCE_SECURE=true`).

## Network

**Behind a reverse proxy** (the default): the dashboard trusts `X-Forwarded-*` and `Forwarded` headers, so the
redirect URI sent to the identity provider uses the public URL. The proxy must set them. Forward port 8080;
[examples/compose.yaml](../examples/compose.yaml) shows Traefik labels.

**Plain HTTP on a private network**, without a proxy: publish port 8080 and set (not needed
[without login](#without-login), where these are the defaults)

```sh
QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING=false   # nobody in front to set forwarded headers
QUARKUS_REST_CSRF_COOKIE_FORCE_SECURE=false         # the CSRF cookie must work without HTTPS
QUARKUS_HTTP_HOST_VALIDATION_ALLOWED_HOSTS=192.168.1.10,dockerhost
```

and register `http://<host>:<port>/` as redirect URI. Only do this on a network you trust: login cookies then
travel unencrypted.

## `dashboard.yaml`

All keys are under `dashboard:`.

| Key | Default | Meaning |
| --- | --- | --- |
| `refresh-interval` | `15s` | How often each instance is asked for its state |
| `metrics-retention` | `24h` | How long metric samples are kept for the charts |
| `admin-groups` | – | Groups that are admin in every tenant |
| `masked-labels` | names containing password, secret, token, api key, credential, private key | Regular expression for label names whose values are hidden |
| `auth.mode` | `oidc` | `none`: no login, see [Without login](#without-login) |
| `auth.anonymous-role` | `viewer` | With `auth.mode: none`: the role everyone gets |
| `public-url` | – | The dashboard's address, e.g. `https://dashboard.example.com`; for the project link in issues |
| `mcp.enabled` | `false` | The MCP endpoint `/mcp` for AI agents, read-only; see [MCP](mcp.md) |
| `hide-unmanaged-projects` | `false` | Leave out the Compose projects doco-cd did not deploy, on every instance without its own setting; see [Hiding projects](#hiding-projects) |
| **`instances.<id>`** | | A doco-cd instance |
| `.name` | id | Display name |
| `.url` | required | doco-cd's `HTTP_PORT` base URL, without `/v1` |
| `.api-key` / `.api-key-file` | one required | API key from doco-cd's `API_KEYS` |
| `.metrics-url` | – | doco-cd's `METRICS_PORT` endpoint, e.g. `http://doco-cd:9120/metrics`; enables the Metrics tab and the version display |
| `.logs.url` | – | VictoriaLogs base URL, e.g. `http://victorialogs:9428`; enables the Logs card of the projects (see [Logs](logs.md)) |
| `.logs.host` | required with `.logs.url` | Value of the `host` field for this instance's host |
| `.prometheus.url` | – | Prometheus-compatible API, e.g. `http://prometheus:9090`; shows this host's alerts and metrics (see [Alerts](alerts.md), [Metrics](metrics.md)) |
| `.prometheus.labels` | – | Label values all of this host's alerts and series carry, e.g. `host: prod-docker-1` |
| `.prometheus.container-labels.project`, `.service` | `container_label_com_docker_compose_project`, `..._service` | Labels with a container's Compose project and service (cAdvisor's names) |
| `.contexts` | `[default]` | Docker contexts doco-cd manages on this host |
| `.swarm` | `auto` | `auto`, `true` or `false`: whether to show stacks. `auto` asks doco-cd; after a "not a Swarm manager" answer it asks again only once an hour, since doco-cd logs each such answer as an error. `false` never asks |
| `.timeout` / `.action-timeout` | `10s` / `120s` | For reading state / for actions |
| `.tls.trust-store`, `.tls.trust-store-password` | – | PKCS12 or JKS trust store for a private CA |
| `.tls.insecure` | `false` | Accept any certificate (testing only) |
| `.published-host` | host of `.url`, none for a single-label name such as `doco-cd` | Host or IP address that published ports are reachable at; port links use it (see [Annotations](annotations.md)) |
| `.hide-unmanaged-projects` | `hide-unmanaged-projects` | The same for this instance only |
| `.retired` | – | Projects (`project`) and services (`project/service`) that were stopped for good; see [Retired services](signals.md#retired-services) |
| **`repositories.<id>`** | | A Git repository deployed by the instances |
| `.name` | id | Display name |
| `.url` | required | Clone URL, as doco-cd uses it (HTTPS or SSH) |
| `.reference` | remote HEAD | Branch or tag |
| `.instances` | all of the tenant | Instances "Deploy now" may ask to poll it |
| `.auth.token` / `.auth.token-file` | – | Access token for a private repository (HTTPS only) |
| `.auth.username` | `x-access-token` | User name sent with the token. GitHub: `x-access-token`, GitLab: `oauth2`, Gitea/Forgejo: any |
| `.auth.allow-insecure` | `false` | Allow sending the token over plain HTTP (also the issue token) |
| `.deploy-config.path` | – | The doco-cd deploy config that lists all projects of the repository, e.g. `.doco-cd.yml`; stopped projects it no longer lists show as [retired](signals.md#retired-services). Needs an HTTPS `.url` |
| `.deploy-config.type`, `.deploy-config.api-url` | from the clone URL, like `.issues` | The kind of Git host (required unless github.com or gitlab.com) and its API |
| `.issues.token` / `.issues.token-file` | – | A token that may write issues; turns issues on for the repository (see [Issues and reactions](reactions.md)) |
| `.issues.type` | from the host: `github` for github.com, `gitlab` for gitlab.com | `gitea` (also Forgejo), `github` or `gitlab` |
| `.issues.api-url`, `.issues.path` | from the clone URL | The host's API and the repository's path on it (`owner/name`) |
| `.issues.by-type` | – | Template per issue type for this repository; wins over `issues.by-type` |
| **`tenants.<id>`** | | Who sees what |
| `.name` | id | Display name |
| `.instances` | required | Instances of the tenant |
| `.repositories` | – | When set, the tenant only sees runs, projects, stacks, jobs and sync windows of these repositories |
| `.projects.labels.<label>` | – | When set, the tenant only sees the projects whose containers carry these labels; see [Limiting a tenant to projects](#limiting-a-tenant-to-projects) |
| `.roles.viewer` / `.operator` / `.admin` | – | Groups per role; at least one is required (not used without login) |
| `.reactions` | `false` | Whether alerts may start the reactions declared in the tenant's projects |
| **`issues`** | | Issue templates, see [Issues and reactions](reactions.md#templates) |
| `.templates.<name>` | – | A Qute template file; `default` is built in |
| `.by-type.<type>` | `default` | Template for `logs`, `alert` or `alert:<alert name>` |
| **`reactions`** | | Reactions to alerts from Alertmanager, see [Issues and reactions](reactions.md#reactions-to-alerts) |
| `.enabled` | `false` | Turns `/hooks/alertmanager` on |
| `.token` / `.token-file` | required when enabled | The bearer token Alertmanager sends |
| `.dry-run` | `false` | Only log and answer what would happen |
| `.cooldown` / `.max-per-hour` | `30m` / `20` | The same reaction of a service at most once per cooldown; at most so many reactions per hour |
| **`annotations`** | | |
| `.disabled` | – | Ids of [annotation providers](annotations.md) to turn off |
| **`signals`** | | What the overview lists as [needing attention](signals.md) |
| `.disabled` | – | Ids of signal providers to turn off |
| `.interval` | `1m` | How often the providers that ask VictoriaLogs or Prometheus (`logs`, `checks`) run |
| `.logs.window` | `15m` | Error and warning lines are counted over this window |
| `.logs.errors` / `.logs.errors-critical` / `.logs.warnings` | `1` / `100` / `50` | Lines in the window from which a service shows up as a warning, as critical, or (warnings) as info |
| **`health`** | | |
| `.dependencies-in-readiness` | `false` | Whether unreachable instances or repositories make `/q/health/ready` fail |
| `.git-interval` / `.git-timeout` | `5m` / `10s` | How often and how long repositories are probed |

If the configuration is invalid, the dashboard does not start. It logs every problem at once:

```text
Invalid dashboard configuration:
 - dashboard.instances.a.url must be an absolute http(s) URL: ftp://nope
 - dashboard.tenants.t.instances: unknown instance 'missing'
```

## Hiding projects

The dashboard shows every Compose project of an instance, also those doco-cd did not deploy (the projects list marks
them "not deployed by doco-cd"). Two ways leave projects out:

- **Projects doco-cd did not deploy**, on all instances or on one:

  ```yaml
  dashboard:
    hide-unmanaged-projects: true      # DASHBOARD_HIDE_UNMANAGED_PROJECTS=true
    instances:
      nas:
        hide-unmanaged-projects: false # this instance shows them anyway
  ```

- **One project**, with a label on any of its services:

  ```yaml
  services:
    cleanup:
      labels:
        - doco-cd-dashboard.hidden=true
  ```

A hidden project is gone from the dashboard as if the tenant could not see it. It is left out of the projects list, the
counts and health on the instance card, the CPU and memory sums, the "by project" charts and the alerts, and its project
page answers 404. Its runs and scheduled jobs still show, since they belong to doco-cd and the repository. Reactions to
alerts still reach it. A masked label (`masked-labels`) does not hide anything, because the dashboard does not see its value.

## Limiting a tenant to projects

A tenant sees everything on its instances, or with `repositories` what was deployed from those repositories. With
`projects.labels` it sees only the projects whose containers carry certain labels:

```yaml
dashboard:
  tenants:
    shop:
      instances: [prod, staging]
      projects:
        labels:
          team: "shop-*"            # * stands for any characters, ? for one
          env: [prod, staging]      # a list: any of these values
          com.example.owner: "*"    # the label must be there, with any value
      roles:
        operator: [shop-devs]
```

- **Matching:**
  - Every label must match, and within a list any value may.
  - A project belongs to the tenant when one of its containers carries all the labels. A Swarm stack belongs to the
    tenant when one of its services does.
  - Patterns match the whole value, case-sensitively. Characters other than `*` and `?` are literal.
- **Combined with `repositories`:** a project must come from one of those repositories and match the labels.
- **New projects:** a project that gets matching labels in its compose file shows up without a change to the
  dashboard's configuration.

What the tenant sees:

- **Its projects:** the projects list, their pages, logs, metrics and alerts. Other projects answer 404, also for
  actions.
- **Runs, scheduled jobs and sync windows** of its projects' repositories. A run that names what it deployed only shows
  when that includes one of its projects; a job only when it belongs to one of them.
- **Repositories:** those of its projects, read-only. **Deploy now** and compacting Git mirrors act on a whole
  repository, which may deploy projects the tenant does not see. So these need `repositories`: a tenant limited by
  labels only cannot use them.
- **Nothing host-wide:** no host charts, no host alerts and no metrics the projects declare, as for tenants limited to
  repositories. Those would show other teams' containers.

A "role for some projects" is a tenant with labels plus its roles. For example, a group can be viewer of everything in
one tenant and operator of its own projects in a second, label-limited tenant. Users switch between their tenants in
the dashboard.

Keep in mind:

- **Labels come from the compose files.** Whoever can change a project's compose file decides which label-limited
  tenants see it. To make sure a tenant sees only what you allow, combine the labels with `repositories`.
- **Masked labels cannot be used.** The dashboard never sees the value of a label that matches `masked-labels`, so the
  configuration is refused with such a label.
- **Runs may name other projects.** A run of a repository that deploys several projects can mention the ones the
  tenant does not see in its message.

## Roles

A user's role in a tenant is the highest role any of their groups grants. Groups in `admin-groups` are admin
everywhere. Users who belong to no tenant see a "no access" page. Tenants a user does not belong to answer
"not found", just like tenants that do not exist.

| Dashboard role | May |
| --- | --- |
| viewer | See everything of the tenant |
| operator | ... and start, stop, restart, recreate projects; scale, restart, run stack services; run jobs; deploy repositories (not in tenants limited by labels only); open issues |
| admin | ... and remove projects and stacks; compact Git mirrors |

## doco-cd API keys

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

Issue tokens (`repositories.<id>.issues.token`) are used only to list, open and comment on the dashboard's issues.

Git tokens in `repositories.<id>.auth` are used only by the dashboard (health check, current revision, drift).
doco-cd's poll API has no per-repository credentials, so for private repositories doco-cd still needs its own
`GIT_ACCESS_TOKEN`.
