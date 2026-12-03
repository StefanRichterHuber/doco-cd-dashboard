# Operations

## Image

`ghcr.io/stefanrichterhuber/doco-cd-dashboard`, for amd64 and arm64.

| Tag | |
| --- | --- |
| `latest` | The newest release |
| `1`, `1.2`, `1.2.3` | A release line or an exact release |
| `main` | The current development state |
| `sha-<commit>` | One build of `main` |

The container serves the UI on port 8080 and the health checks on port 9000. It reads its configuration from
`/config/dashboard.yaml` (or `DASHBOARD_CONFIG`); for a single instance, environment variables are enough
(see [Configuration](configuration.md#environment)). It keeps no state on disk: to upgrade, replace the container.
Metric samples for the charts are kept in memory and start over after a restart.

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
  metrics endpoint and, if configured, the Prometheus connection for alerts (`<instance>.prometheus`; it does not
  change the instance's state).
- **Git repositories** (HTTPS): DOWN when the server is unreachable, rejects or requires the token, or the reference
  does not exist. Otherwise UP, with the commit the reference points to. SSH URLs are reported as UP with
  `checked: false`.

No check result contains a key, token or credentials. The Connections page shows the same results to tenant admins,
for the instances and repositories of their tenant.

## Audit log

Every action is logged by the logger `audit`, with user, tenant, instance, action, target and result. Issues are
logged as `issue.create`, `issue.comment` or `issue.reopen` with the repository and number as target. Reactions to
alerts run as user `alertmanager` and add `reason="alert <name>"`. Route it with
`quarkus.log.category."audit".handlers` if you keep audit logs separately.

## Security notes

- doco-cd API keys and Git tokens stay on the server. URLs are shown without credentials.
- Every change goes through the dashboard's JSON API. That API requires a CSRF token, checks the user's role and the
  tenant, and writes an audit line.
- What a user can do is limited twice: by their dashboard role, and by the permissions of the instance's API key
  (see [doco-cd API keys](configuration.md#doco-cd-api-keys)).
- [Without login](configuration.md#without-login) (`auth.mode: none`), everyone who reaches the dashboard has the
  anonymous role. Use it only on networks you trust, with a limited API key.
- Label values whose names look like secrets are masked (`masked-labels`) before they reach the browser.
- The Logs card never passes the user's input to VictoriaLogs as a query; see [Logs](logs.md).
- `/hooks/alertmanager` is outside the login. It answers 404 unless `reactions.enabled` is set, and needs its own
  bearer token. Keep the token secret and the endpoint on a network Alertmanager reaches; see
  [Issues and reactions](reactions.md#guardrails).
