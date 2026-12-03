# Annotations

Docker labels already describe a lot about a container: where Traefik publishes it, which repository it was deployed
from, when a job runs. Annotations turn those labels, and the published ports, into links and short facts.

They appear on the project page (per container, and in the label table next to the labels they come from), in the
projects list and on the stack page. Links open in a new tab.

## What is shown

| Provider id | Shows |
| --- | --- |
| `traefik` | A link per Traefik router, from the hosts in `traefik.http.routers.<r>.rule` (`Host`, with `PathPrefix` or `Path`). https when the router has TLS or an https entry point. Skipped with `traefik.enable=false` |
| `ports` | A link per published TCP port, to the instance's `published-host` or the address the port is bound to. Ports bound to localhost, UDP ports, and ports without a known host are shown as text |
| `doco-source` | Links to the repository (`cd.doco.source.url`, also from an SSH clone URL) and the deployed commit (`cd.doco.deployment.target.sha`) |
| `job-schedule` | For doco-cd scheduled job containers: the schedule in words ("daily at 03:00"), when it runs next, the last run's result |
| `traefik-access` | Badges for the routers' middlewares: "private IPs only" or "IP allowlist", "auth", "redirect to https", or the middleware's name |
| `watchtower` | "auto-update off" or "Watchtower updates", from `com.centurylinklabs.watchtower.enable` |

## Port links

Docker reports a port bound to all addresses as `0.0.0.0`, which is no address a browser can use. The dashboard
therefore needs to know the host's address: `instances.<id>.published-host`. By default it is the host of the
instance's `url`. When that is a Docker service name such as `http://doco-cd`, there is no default, and ports are
shown without links until you set it:

```yaml
dashboard:
  instances:
    nas:
      url: http://doco-cd
      published-host: 192.168.1.10
```

## Turning providers off

```yaml
dashboard:
  annotations:
    disabled: [watchtower, ports]
```

An unknown id is a configuration error, so a typo does not go unnoticed.

## Safety

Providers never see masked labels (`masked-labels`), so a secret in a label never ends up in a link or badge. Only
absolute `http` and `https` links are shown, without credentials in them.

## Your own

Annotations come from small Java classes, one per kind of label. To add one, see
[Architecture: annotation providers](architecture.md#annotation-providers).
