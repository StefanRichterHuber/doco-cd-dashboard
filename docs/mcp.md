# MCP for AI agents

The dashboard can serve the [Model Context Protocol](https://modelcontextprotocol.io) at `/mcp`. An AI agent such as
Claude Code can then ask what runs where, why a project is degraded, what its logs say or which deploy failed. It
sees exactly what the user sees on the pages: the same tenants, roles, hidden projects and masked labels. The tools
only read. They cannot restart, deploy or change anything.

## Setup

The endpoint is off by default. Turn it on in `dashboard.yaml`:

```yaml
dashboard:
  mcp:
    enabled: true
```

or with the environment variable `DASHBOARD_MCP_ENABLED=true`. While it is off, `/mcp` answers 404.

Then add the dashboard to the agent. With Claude Code:

```sh
claude mcp add --transport http doco-cd-dashboard http://dashboard.example.lan:8091/mcp
```

The endpoint speaks Streamable HTTP (MCP 2025-03-26 and later) at `/mcp`, and the older HTTP+SSE transport at
`/mcp/sse`.

### Login

MCP clients use the dashboard's login:

- **`auth.mode: none`**: the agent gets the anonymous role, like every browser (see
  [Without login](configuration.md#without-login)). That suits an agent on the same trusted network.
- **OpenID Connect**: the dashboard's login is the browser login, with a redirect to the identity provider. MCP clients
  cannot follow it, so they cannot use the endpoint yet. Bearer tokens for MCP clients are planned.

The endpoint refuses requests that a browser sends from another website (an `Origin` header with another host or
port than the dashboard's), so a page you visit cannot use your login or your network to ask the dashboard. MCP
clients send no `Origin`. Browser-based tools such as the MCP Inspector do, so they are refused too.

## Tools

Every tool takes the tenant's id (`tenant`). Users who belong to a single tenant may leave it out.

| Tool | What it returns |
| --- | --- |
| `whoami` | The user and their tenants, with the role in each |
| `tenant_overview` | The tenant's instances with health and counts, key figures of 24 hours, what needs attention, the start times of its runs, active sync windows |
| `attention` | What needs attention, worst first: unhealthy or stopped services, failed jobs and deploys, alerts, errors in the logs, declared checks (see [Needs attention](signals.md)); and which checks could run |
| `instance_overview` | One instance: projects with containers and state, stacks, jobs, sync windows, runs, alerts |
| `project` | One project: containers, labels, repository and revision, runs, alerts |
| `project_logs` | Log lines of a window (`range`: 15m to 14d, `end`), filtered by service, level or text; 200 lines unless `limit` says otherwise (at most 2000) |
| `project_metrics` | CPU, memory, network and declared metrics of a project, per series: last value, minimum, maximum, average over `range` (1h to 7d) |
| `resources` | Current CPU and memory of each project on an instance |
| `project_issues` | The issues the dashboard opened in the project's repository |
| `runs` | Recent doco-cd runs over all of the tenant's instances |
| `repositories` | The tenant's repositories: reachability, deployed revisions, drift, blocking sync windows |
| `stack` | One Swarm stack with its services |

Each answer is JSON, in the same shape as the dashboard's JSON API (`/api/...`), except `project_metrics`, which
summarizes the chart series. A project the user may not see is "not found", as on the pages.

## The dashboard's MCP, or the data sources' MCP servers?

The dashboard's tools join what belongs together: a project's containers, its repository and revision, its runs and
jobs, its alerts, logs and issues. They also keep the tenants' limits. An MCP server of a data source, such as one for
Prometheus, GitHub or Docker, acts with the full rights of its own token: it sees every project and the whole host.

Use such servers where an agent needs more than the dashboard shows, and only for people who may see everything:

- ad-hoc PromQL and metric exploration: a Prometheus or Grafana MCP server;
- code, pull requests and reviews: the MCP server of your Git host;
- silencing alerts: an Alertmanager MCP server.
