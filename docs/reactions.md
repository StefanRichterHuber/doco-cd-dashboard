# Issues and reactions

The dashboard can open issues in a project's repository: by hand from the project page, or as a reaction to an
alert that Alertmanager sends. Issue texts come from templates you write, so an issue can also start a Git bot,
for example by mentioning it, assigning it or setting a label.

Reactions can also restart or recreate the project, or run one of its doco-cd jobs. They never stop, remove or
deploy anything.

## Issues

### Setup

Give the repository a token that may write issues. It is separate from `auth.token`, which only reads:

```yaml
dashboard:
  public-url: https://dashboard.example.com   # for the project link in issues (optional)
  repositories:
    shop:
      url: https://git.example.com/acme/shop.git
      issues:
        type: gitea                   # gitea (also Forgejo), github, gitlab; found for github.com and gitlab.com
        token: ${SHOP_ISSUE_TOKEN}    # or token-file
        # api-url: https://git.example.com/api/v1   # derived from the clone URL
        # path: acme/shop                           # derived from the clone URL
```

| Host | Token needs | API (derived) |
| --- | --- | --- |
| Gitea, Forgejo | `write:issue`, `read:user` | `https://<host>/api/v1` |
| GitHub | Issues: read and write (fine-grained token) | `https://api.github.com`, Enterprise: `https://<host>/api/v3` |
| GitLab | `api` | `https://<host>/api/v4` |

Use an account of its own for the token, for example a bot user: the dashboard finds its issues among those that
account created.

### On the project page

When the project's repository has `issues`, the project page gets an **Issues** card. It lists the issues the
dashboard opened for this project, open and closed.

Operators can open an issue from three places:

- **Create issue…** in the Issues card: about the error lines of the last hour.
- **Create issue…** in the Logs card: about the error lines of the window shown, with its service and text filter.
- **Create issue…** next to an alert in the Alerts card: about that alert and the error lines since it started.

The dialog shows the issue as the template renders it, and the findings it reports. Title, body, labels and
assignees can be changed before sending; another template can be chosen. If an issue about the same thing exists,
the dialog offers **Add to #N** instead: a comment with what is new, which reopens a closed issue.

### How the dashboard finds its issues again

Every issue the dashboard writes ends with a hidden marker:

```text
<!-- doco-cd-dashboard:state {"v":1,"key":"prod/shop-web/alert:LogErrorsSustained","seen":["3b2f9c1e0a47"],"at":"..."} -->
```

- `key` says what the issue is about: instance, project, and `logs` or `alert:<name>`.
- `seen` lists the findings the issue already reports. A finding is either an error message, with numbers, IDs, hex
  strings and quoted values ignored, so the same error with other values counts once. Or it is an alert that
  started firing at a certain time.

The state lives in the issue, not in the dashboard: a restart loses nothing.

**Keep the marker.** Editing the rest of the issue is fine. An issue without its marker is no longer the
dashboard's, and the next report opens a new one.

### Rules for reactions

When an alert opens issues by itself (see below), nobody reviews the text first. These rules keep it to one issue
per alert and project, and report each finding once:

| Issue with the same key | Findings | What happens |
| --- | --- | --- |
| none | any | A new issue |
| open | all reported already | Nothing |
| open | some new | A comment with the new ones |
| closed | all reported already | Nothing: closing the issue accepted them |
| closed | some new | Reopen, and a comment with the new ones |

When several issues have the key, an open one wins over closed ones, and a newer one over older ones.

## Templates

Templates are [Qute](https://quarkus.io/guides/qute-reference) files with fragments:

| Fragment | |
| --- | --- |
| `title` | Required. The first line is the title (at most 200 characters) |
| `body` | Required. Markdown |
| `labels`, `assignees` | Optional. Names separated by commas or lines. Gitea uses only labels that exist in the repository |
| `comment` | Optional. The comment when an issue gets new findings; the built-in one otherwise |

```yaml
dashboard:
  issues:
    templates:                       # name: file
      bot-fix: /config/issue-templates/bot-fix.md
    by-type:                         # which template an issue type uses; default otherwise
      alert: default                 # any alert
      alert:LogCrash: bot-fix        # this alert (wins over alert)
      logs: default                  # error lines from the Logs card
  repositories:
    shop:
      issues:
        by-type:                     # wins over dashboard.issues.by-type for this repository
          alert: bot-fix
```

The built-in template is called `default`; a file named `default` replaces it.
[examples/issue-templates/](../examples/issue-templates/) has a copy of it and a template for a bot.

The dashboard reads and tries every template at startup, with sample data for the issue types it is chosen for. A
missing fragment, a syntax error or an unknown name stops the start with a message, instead of failing when an alert
comes in.

### Data

| Name | Fields |
| --- | --- |
| `type` | `logs` or `alert` |
| `project` | `name`, `context`, `status`, `services` |
| `instance` | `id`, `name` |
| `repository` | `id`, `name`, `url` (without credentials), `reference` |
| `deploy` | `revision`, `at`, `runs` (the last 5: `at`, `status`, `trigger`, `revision`) |
| `alert` | `name`, `state`, `severity`, `summary`, `description`, `since`, `service`, `labels`; not set for `logs` |
| `logs` | `from`, `to`, `query`, `counts` (lines per level), `errors` (number of error lines), `lines` (the newest 20: `time`, `service`, `level`, `message`), `text` (the same as plain text), `error`; not set without a log store |
| `findings` | `kind` (`error`, `alert`), `service`, `text`, `example`, `count`, `lastSeen`. In `comment`: only the new ones |
| `link` | The project page, with `public-url`; otherwise not set |
| `triggeredBy` | The user, or `alertmanager` |

Use `{#if alert}…{/if}` in templates that serve both types: a name that is not set is an error, not an empty text.

### Text from outside

Log lines and alert texts may contain anything. Three helpers keep them from turning into Markdown, mentions or
links:

| Helper | |
| --- | --- |
| `{text.md}` | Escapes Markdown; `@name` and `#12` do not mention or link; one line |
| `{text.codeBlock}` | A code block whose fence is longer than any run of backticks inside |
| `{text.truncate(200)}` | At most 200 characters |

Bodies longer than the host accepts (60 000 characters) are cut, with a note.

### A template for a bot

The template's own text can mention a bot, assign it and set labels; text from outside cannot:

```text
{#fragment id=title}[{project.name}] {alert.name}{/fragment}
{#fragment id=labels}incident, ai-fix{/fragment}
{#fragment id=assignees}fix-bot{/fragment}
{#fragment id=body}
@fix-bot please look into this. {alert.summary.md}

Deployed revision {deploy.revision} since {deploy.at}.
{#if logs}{logs.text.codeBlock}{/if}
{/fragment}
```

Here `fix-bot` stands for your bot's user name. Map the template to the alerts it is meant for
(`by-type: alert:LogCrash: bot-fix`): it uses `alert`, so it cannot serve `logs`.

## Reactions to alerts

### Setup

1. Switch reactions on, give them a token, and allow them per tenant:

   ```yaml
   dashboard:
     reactions:
       enabled: true
       token: ${REACTIONS_TOKEN}      # or token-file
       # dry-run: true                # only log and answer what would happen
       # cooldown: 30m
       # max-per-hour: 20
     tenants:
       platform:
         reactions: true
   ```

   A project reacts if a tenant that sees it allows reactions. Without tenants (no login, one instance from the
   environment), `enabled` is enough.

2. Send alerts to the dashboard. In Alertmanager:

   ```yaml
   route:
     routes:
       - matchers: ['project=~".+"']
         receiver: dashboard
         continue: true               # your other receivers still get the alert
   receivers:
     - name: dashboard
       webhook_configs:
         - url: http://doco-cd-dashboard:8080/hooks/alertmanager
           send_resolved: false
           http_config:
             authorization:
               credentials_file: /etc/alertmanager/dashboard-token
   ```

3. Declare reactions as labels on the services in your compose files, per alert name:

   ```yaml
   services:
     app:
       labels:
         doco-cd-dashboard.on-alert.LogErrorsSustained: issue
         doco-cd-dashboard.on-alert.LogCrash: issue:bot-fix, restart
         doco-cd-dashboard.on-alert.DiskAlmostFull: job:cleanup
   ```

| Reaction | Does |
| --- | --- |
| `issue` | Reports the alert by the rules above, with the template chosen by type |
| `issue:<template>` | The same with this template |
| `restart` | Restarts the project |
| `recreate` | Recreates the alert's service (the project, without a `service` label) from the deployed revision |
| `job:<name>` | Runs one of the project's doco-cd jobs |

Anything else (also `deploy`, `stop`, `delete`) is ignored and logged. A one-off task belongs in the repository as a
doco-cd job; the dashboard only starts it.

### Which project

The alert must carry all `prometheus.labels` of an instance and a `project` label naming one of its projects; see
[Alerts](alerts.md). With a `service` label, only that service's labels count; otherwise those of all services of
the project.

### Guardrails

- **Off by default**, and off for every tenant that does not allow it.
- **Dry run** (`dry-run: true`): the answer and the log say what would happen; nothing changes.
- **Cooldown**: the same reaction of the same service runs at most once per `cooldown` (default 30 minutes).
- **Limit**: at most `max-per-hour` reactions per hour in all (default 20).
- **Same path as a user**: reactions run as user `alertmanager` with the operator role, through the same checks
  as a user's actions. Each one writes an audit line with `reason="alert <name>"`. The doco-cd API key still limits
  what can happen.

Cooldowns and the limit are kept in memory. After a restart, a reaction can run once more; issues are still not
duplicated, because their state lives in the issue.

### The answer

The webhook answers 404 while reactions are off, 401 without the right token, and otherwise 200 with what happened
to each alert:

```json
{"results": [
  {"alert": "LogCrash", "instance": "prod", "project": "shop", "service": "app", "reaction": "issue:bot-fix",
   "outcome": "done", "detail": "create #14"},
  {"alert": "LogCrash", "instance": "prod", "project": "shop", "service": "app", "reaction": "restart",
   "outcome": "skipped", "detail": "cooldown until 2026-12-03T10:30:00Z"}
]}
```

Outcomes: `done`, `skipped`, `rejected`, `failed`, `dry-run`. A failed reaction still answers 200: Alertmanager
only retries on server errors, and the reaction would fail the same way again. Failures are logged.
