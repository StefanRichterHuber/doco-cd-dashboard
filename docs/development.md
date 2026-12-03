# Development

You need Java 25 and Docker; Node.js is not needed. The frontend is TypeScript with Lit and Web Awesome. The
[Quarkus Web Bundler](https://docs.quarkiverse.io/quarkus-web-bundler/dev/) bundles it with esbuild, and it gets npm
packages from [mvnpm](https://mvnpm.org) through Maven.

## Run it

```sh
cp .env.example .env   # OIDC client, DEV_ADMIN_GROUP; optionally the ngrok tunnel
./mvnw quarkus:dev
```

In dev mode the dashboard uses [dev/dashboard.yaml](../dev/dashboard.yaml). It points at a fake doco-cd and a fake
Git server that the WireMock Dev Service serves from `src/test/resources/wiremock`. There are two instances: *alpha*
is healthy and has a fake log store (VictoriaLogs at `/alpha-logs`), and *beta* is a Swarm instance whose key lacks
the projects permissions. Changes to the mappings are
picked up on reload.

Log in through your identity provider. `DEV_ADMIN_GROUP` names one of your groups, which becomes admin in every
tenant. To try the other roles, map your group to `viewer` or `operator` in `dev/dashboard.yaml` instead.

**Identity provider on another host.** It must be able to redirect back to your machine. Enable the ngrok tunnel
(`QUARKUS_NGROK_ENABLED=true`, `QUARKUS_NGROK_DOMAIN`, `QUARKUS_NGROK_AUTH_TOKEN`) and add
`https://<ngrok domain>/` as redirect URI. Put the domain into `QUARKUS_HTTP_HOST_VALIDATION_ALLOWED_HOSTS` too.

**A real doco-cd.** Start one, for example as in its [docs](https://doco.cd), with `API_KEYS` holding a key. Copy
`dev/dashboard.yaml`, change URL and key, and point `DASHBOARD_CONFIG` at the copy.

## Tests

```sh
./mvnw verify
```

The tests run against the same WireMock fixtures, with OIDC disabled and `@TestSecurity` users. The fixtures are
generated:

```sh
python3 scripts/generate-fixtures.py
```

The responses follow what doco-cd 0.139.0 returns. Its OpenAPI description is served at `/openapi/rest.json` when
`OPENAPI_ENABLED=true`. When doco-cd changes its API, compare against a real instance and update the generator
rather than the JSON files.

The build measures test coverage with JaCoCo: `quarkus-jacoco` for the `@QuarkusTest` classes, the JaCoCo agent for
plain unit tests, both into `target/jacoco-quarkus.exec`. The combined report is in `target/jacoco-report/`
(`index.html`, `jacoco.xml`).

## Layout

| Path | Contents |
|---|---|
| `config/` | `DashboardConfig` (the YAML mapping) and `Registry` (validated configuration with secrets loaded) |
| `doco/` | REST client for doco-cd's API, its models, one client per instance |
| `logs/` | `LogsClient`: LogsQL queries, level counts and live tail against VictoriaLogs (Logs card) |
| `prometheus/` | `PrometheusClient`, `AlertsMonitor` (the alerts of each host), `PrometheusMetrics`, `PromQL` and `CustomMetrics` (container, host and declared metrics) |
| `issues/` | Issue trackers per Git host, the state marker, the reconcile rules, the templates and their data |
| `reactions/` | `/hooks/alertmanager` and the reactions declared in service labels |
| `monitor/` | `InstanceMonitor` polls every instance into an `InstanceSnapshot`; `LiveEvents` tells browsers about changes |
| `annotations/` | `Annotations` runs the `AnnotationProvider`s (`providers/`) over containers and services: links and facts from labels and ports |
| `metrics/` | Prometheus text parser, scraper and in-memory store for the charts |
| `git/` | `GitRepoProbe`: reads a repository's refs over Git smart HTTP (no clone) |
| `health/` | SmallRye Health checks |
| `security/` | Tenants, roles, audit log |
| `web/` | Qute pages (`PageResource`), JSON API (`api/ApiResource`), tenant views, actions and issues (`IssueService`) |
| `src/main/resources/templates/` | Page shell: top bar, navigation, breadcrumbs |
| `src/main/resources/web/app/` | Frontend: `api.ts` mirrors the Java records in `Views.java`; `components/` holds one Lit element per page and the widgets they use; `components/annotations/` one element per annotation kind |

Each page is rendered by Qute with the first state embedded as JSON. A Lit component then shows it and reloads
when the server-sent event stream reports a change.

## Icons

The UI uses Font Awesome Free icons bundled in `icons.ts`, so no CDN is involved. To add one, add its name to
`ICONS` in [scripts/generate-icons.py](../scripts/generate-icons.py), then:

```sh
./mvnw -q dependency:get -Dartifact=org.mvnpm.at.fortawesome:fontawesome-free:7.3.1
python3 scripts/generate-icons.py
```

## Container image

The Quarkus Docker extension builds the image from
[src/main/docker/Dockerfile.jvm](../src/main/docker/Dockerfile.jvm) in the package phase. It is off by default, so a
plain `./mvnw verify` builds no image:

```sh
./mvnw package -Dquarkus.container-image.build=true   # ghcr.io/stefanrichterhuber/doco-cd-dashboard:<version>
```

Registry, group, name and the OCI labels are set in `application.properties`.

## CI and releases

[ci.yml](../.github/workflows/ci.yml) builds and tests every push and pull request, and builds the image. Pushes to
`main` also publish the image for amd64 and arm64 as `:main` and `:sha-<commit>`. Each run keeps the coverage report
as the artifact `coverage-report`; on pull requests, the coverage of the project and of the changed lines is posted as
a comment, which later pushes update.

[release.yml](../.github/workflows/release.yml) runs on version tags:

```sh
git tag -a v1.2.3 -m "v1.2.3"
git push origin v1.2.3
```

It builds and tests the tagged commit and publishes the image as `:1.2.3`, `:1.2`, `:1` and `:latest`. It then
creates the GitHub release, with notes generated from the changes since the previous tag. A pre-release tag such as
`v1.3.0-rc.1` is published only under its own version and marked as a pre-release. The version comes from the tag;
the version in `pom.xml` is not changed.
