# Logs

doco-cd has no log API, so container logs come from a log store. The dashboard reads
[VictoriaLogs](https://docs.victoriametrics.com/victorialogs/). With `instances.<id>.logs` configured, each project
page gets a Logs card.

The [Quick start](../README.md#quick-start) compose file sets up VictoriaLogs and Vector for one Docker host;
[examples/compose.quickstart.yaml](../examples/compose.quickstart.yaml) is the same with log levels.

## Fields

The dashboard expects these fields on every line, as a log agent such as [Vector](https://vector.dev)
(`docker_logs` source) can set them:

| Field | Value |
| --- | --- |
| `_msg`, `_time` | The line and its time |
| `host` | The Docker host; `instances.<id>.logs.host` selects it |
| `project`, `service` | The labels `com.docker.compose.project` and `com.docker.compose.service` |
| `container`, `stream` | Container name, `stdout` or `stderr` |
| `level` | `error`, `warn`, `info`, `debug` or `unknown` (optional; parsed from the line by the agent) |

## Vector

A transform that sets them from the `docker_logs` source, and a sink to VictoriaLogs:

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

Then point the instance at it:

```yaml
dashboard:
  instances:
    prod:
      logs:
        url: http://victorialogs:9428
        host: my-docker-host   # the value of .host above
```

## The Logs card

- Above the lines, a chart shows how many lines of each level arrived over the chosen time range. Dashed markers show
  the project's deploys: doco-cd's runs that deployed it, and the deployment time on its containers. A click on a
  column shows the lines up to that time; **Back to now** returns. In live mode, the chart follows along once a
  minute.
- Shows up to 500 lines of the chosen time range (15 minutes to 14 days; the newest lines when there are more),
  filtered by service, level and text.
- Shows its LogsQL query, to continue in the VictoriaLogs web UI.
- **Live** appends new lines as VictoriaLogs receives them, a few seconds late. At most 2000 lines stay in the
  browser.

Operators of a project whose repository has issues configured can open an issue about the error lines of the window
shown (**Create issue…**); see [Issues and reactions](reactions.md).

The query is built by the dashboard from the user's filters, never taken as raw LogsQL from the browser, and is
always limited to one project the user's tenant can see.

## Limits

- The log store covers the host of the instance's first Docker context: projects of other contexts have no Logs card.
- VictoriaLogs has no authentication of its own; keep it on a private network.
