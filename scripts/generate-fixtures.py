#!/usr/bin/env python3
"""Writes the WireMock fixtures in src/test/resources/wiremock: two fake doco-cd instances (alpha: healthy, full API
key; beta: Swarm, a key without projects permissions) and a fake Git smart-HTTP server. Tests and dev mode use them.

Usage (from the project root): python3 scripts/generate-fixtures.py [target directory]
Timestamps are WireMock response templates ({{now offset=...}}), so runs always look recent.
"""
import json, os, sys, base64
root = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'src/test/resources/wiremock')
M = os.path.join(root, 'mappings'); F = os.path.join(root, '__files')
os.makedirs(M, exist_ok=True); os.makedirs(F, exist_ok=True)
for d in (M, F):
    for f in os.listdir(d): os.remove(os.path.join(d, f))

SHOP = 'localhost/git/acme/shop'
DOCS = 'localhost/git/acme/docs'
SHOP_SHA = '3f1c2a9b8e7d6c5b4a3928170615f4e3d2c1b0a9'
OLD_SHA = '9a8b7c6d5e4f30211203f4e5d6c7b8a9f0e1d2c3'
DOCS_SHA = 'b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7'
DOCS_TAG_OBJ = 'aa11bb22cc33dd44ee55ff6600778899aabbccdd'

def now(offset):
    return "{{now offset='%s'}}" % offset

n = 0
def mapping(name, method, url=None, urlPath=None, urlPattern=None, urlPathPattern=None, status=200, body=None,
            json_body=None, headers=None, req_headers=None, priority=5, template=False, file=None, query=None):
    global n
    n += 1
    req = {'method': method}
    for k, v in (('url', url), ('urlPath', urlPath), ('urlPattern', urlPattern), ('urlPathPattern', urlPathPattern)):
        if v: req[k] = v
    if req_headers: req['headers'] = req_headers
    if query: req['queryParameters'] = query
    resp = {'status': status, 'headers': headers or {'Content-Type': 'application/json'}}
    if json_body is not None:
        if template:
            resp['body'] = json.dumps(json_body)
        else:
            resp['jsonBody'] = json_body
    if body is not None: resp['body'] = body
    if file: resp['bodyFileName'] = file
    if template: resp['transformers'] = ['response-template']
    m = {'name': name, 'priority': priority, 'request': req, 'response': resp}
    with open(os.path.join(M, f'{n:02d}-{name}.json'), 'w') as fh:
        json.dump(m, fh, indent=2)

env = lambda content, job='01a2372c-0000-7000-8000-000000000001': {'content': content, 'job_id': job}
key = lambda k: {'x-api-key': {'equalTo': k}}

UNIT_SECONDS = {'seconds': 1, 'minutes': 60, 'hours': 3600, 'days': 86400}

def later(offset, seconds):
    amount, unit = offset.split()
    return '%d seconds' % (int(amount) * UNIT_SECONDS[unit] + seconds)

def run(job, trigger, status, repo, offset, msg=None, rev=None, deployments=None, took=47):
    """A run created at now+offset ("-35 minutes"); finished ones took `took` seconds."""
    r = {'job_id': job, 'trigger': trigger, 'status': status, 'repository': repo,
         'created_at': now(offset), 'started_at': now(offset), 'updated_at': now(offset)}
    if status in ('succeeded', 'failed', 'skipped'):
        r['finished_at'] = r['updated_at'] = now(later(offset, took))
    if msg: r['message'] = msg
    if rev: r['revision'] = rev
    if deployments: r['deployments'] = deployments
    if repo is None: del r['repository']
    return r

# ---------------- alpha: healthy, full key ----------------
mapping('alpha-health', 'GET', url='/alpha/v1/health', json_body=env('healthy'))
mapping('alpha-wrong-key', 'ANY', urlPattern='/alpha/v1/api/.*', status=401, priority=9,
        json_body={'error': 'invalid api key', 'content': '', 'job_id': 'x'})
alpha_runs = [
    run('run-shop-1', 'webhook', 'succeeded', SHOP, '-35 minutes', 'deployed shop-web', SHOP_SHA, [{'stack': 'shop-web', 'context': 'default'}]),
    run('run-shop-0', 'poll', 'failed', SHOP, '-5 hours', 'compose up failed: image not found', OLD_SHA, [{'stack': 'shop-web', 'context': 'default'}], took=12),
    run('run-docs-1', 'poll', 'succeeded', DOCS, '-26 hours', 'deployed docs-site', DOCS_SHA, [{'stack': 'docs-site', 'context': 'default'}]),
    run('run-mirror-1', 'mirror_compaction', 'succeeded', None, '-2 hours', 'compacted 2 mirrors', took=3),
    run('run-job-1', 'scheduled_job', 'failed', SHOP, '-1 hours', 'backup failed: exit code 1', took=95),
]
mapping('alpha-runs', 'GET', urlPath='/alpha/v1/api/runs', req_headers=key('alpha-key'), json_body=env(alpha_runs), template=True)
mapping('alpha-run', 'GET', urlPathPattern='/alpha/v1/api/run/.*', req_headers=key('alpha-key'), json_body=env(alpha_runs[0]), template=True)
mapping('alpha-projects', 'GET', urlPath='/alpha/v1/api/projects', req_headers=key('alpha-key'), json_body=env([
    {'ID': 'shop-web', 'Name': 'shop-web', 'Status': 'running(2)', 'ConfigFiles': '/data/repos/shop/compose.yaml', 'Reason': ''},
    {'ID': 'docs-site', 'Name': 'docs-site', 'Status': 'exited(1)', 'ConfigFiles': '/data/repos/docs/compose.yaml', 'Reason': ''},
    {'ID': 'manual-tool', 'Name': 'manual-tool', 'Status': 'running(1)', 'ConfigFiles': '/opt/tool/compose.yaml', 'Reason': ''},
    # only a scheduled job container, which exits between runs (like a cleanup cron job)
    {'ID': 'nightly-cleanup', 'Name': 'nightly-cleanup', 'Status': 'exited(1)', 'ConfigFiles': '/data/repos/docs/cleanup/compose.yaml', 'Reason': ''},
]))
JOB = {'cd.doco.job.enabled': 'true', 'cd.doco.job.execution_mode': 'restart'}
# Clone URLs as doco-cd puts them into cd.doco.source.url: HTTPS with .git, and the SSH form
SOURCE_URL = {SHOP: 'https://git.example.com/acme/shop.git', DOCS: 'git@git.example.com:acme/docs.git'}
def labels(repo, sha, name, extra=None):
    l = {'cd.doco.metadata.manager': 'doco-cd', 'cd.doco.source.name': repo, 'cd.doco.source.url': SOURCE_URL[repo],
         'cd.doco.deployment.target.sha': sha,
         'cd.doco.deployment.target.ref': 'refs/heads/main', 'cd.doco.deployment.name': name,
         'cd.doco.deployment.timestamp': '2026-12-02T09:15:00Z', 'com.docker.compose.project': name}
    l.update(extra or {})
    return l
mapping('alpha-project-shop', 'GET', urlPath='/alpha/v1/api/project/shop-web', req_headers=key('alpha-key'), json_body=env([
    {'ID': 'c1', 'Name': 'shop-web-app-1', 'Image': 'ghcr.io/acme/shop:1.4.2', 'Project': 'shop-web', 'Service': 'app', 'State': 'running',
     'Status': 'Up 35 minutes (healthy)', 'Health': 'healthy', 'ExitCode': 0, 'Networks': ['shop-web_default'],
     # published on all addresses (Docker lists 0.0.0.0 and ::), an exposed-only port, one bound to localhost, a UDP port
     'Publishers': [{'URL': '0.0.0.0', 'TargetPort': 8080, 'PublishedPort': 8081, 'Protocol': 'tcp'},
                    {'URL': '::', 'TargetPort': 8080, 'PublishedPort': 8081, 'Protocol': 'tcp'},
                    {'URL': '', 'TargetPort': 9000, 'PublishedPort': 0, 'Protocol': 'tcp'},
                    {'URL': '127.0.0.1', 'TargetPort': 9090, 'PublishedPort': 9091, 'Protocol': 'tcp'},
                    {'URL': '0.0.0.0', 'TargetPort': 514, 'PublishedPort': 1514, 'Protocol': 'udp'}],
     'Labels': labels(SHOP, SHOP_SHA, 'shop-web', {
         'com.docker.compose.service': 'app', 'shop.db_password': 'hunter2',
         # reactions to alerts; deploy is not allowed, other-job is not a job of this project
         'doco-cd-dashboard.on-alert.LogErrorsSustained': 'issue, restart, job:shop-web-backup-1, deploy, job:other-job',
         'doco-cd-dashboard.on-alert.LogCrash': 'recreate, issue:missing-template',
         'com.centurylinklabs.watchtower.enable': 'false',
         # Traefik: an http router that redirects and an https router behind an IP allowlist and auth from a file
         'traefik.enable': 'true',
         'traefik.http.routers.shop.entrypoints': 'http',
         'traefik.http.routers.shop.rule': 'Host(`shop.example.com`) && PathPrefix(`/store`)',
         'traefik.http.routers.shop.middlewares': 'shop-redirect',
         'traefik.http.middlewares.shop-redirect.redirectscheme.scheme': 'https',
         'traefik.http.routers.shop-secure.entrypoints': 'https',
         'traefik.http.routers.shop-secure.rule': 'Host(`shop.example.com`) && PathPrefix(`/store`)',
         'traefik.http.routers.shop-secure.tls': 'true',
         'traefik.http.routers.shop-secure.middlewares': 'shop-allowlist, sso@file',
         'traefik.http.middlewares.shop-allowlist.ipallowlist.sourcerange': '10.0.0.0/8, 192.168.0.0/16',
         'traefik.http.services.shop.loadbalancer.server.port': '8080',
         # masked (name contains "token"): must not turn into a link
         'traefik.http.routers.token-preview.rule': 'Host(`hidden.example.com`)'})},
    {'ID': 'c2', 'Name': 'shop-web-db-1', 'Image': 'postgres:17', 'Project': 'shop-web', 'Service': 'db', 'State': 'running',
     'Status': 'Up 2 days', 'Health': '', 'ExitCode': 0, 'Networks': ['shop-web_default'],
     'Labels': labels(SHOP, SHOP_SHA, 'shop-web', {'com.docker.compose.service': 'db',
                                                   'doco-cd-dashboard.on-alert.LogErrorsSustained': 'issue'})},
    # scheduled job container whose last run failed (see the shop-web-backup-1 job)
    {'ID': 'c5', 'Name': 'shop-web-backup-1', 'Image': 'postgres:17', 'Project': 'shop-web', 'Service': 'backup', 'State': 'exited',
     'Status': 'Exited (1) 1 hour ago', 'Health': '', 'ExitCode': 1, 'Networks': ['shop-web_default'],
     'Labels': labels(SHOP, SHOP_SHA, 'shop-web', {'com.docker.compose.service': 'backup', **JOB,
                                                   'cd.doco.job.schedule': '0 3 * * *', 'cd.doco.job.timeout': '1h'})},
]))
mapping('alpha-project-cleanup', 'GET', urlPath='/alpha/v1/api/project/nightly-cleanup', req_headers=key('alpha-key'), json_body=env([
    {'ID': 'c6', 'Name': 'nightly-cleanup-cleanup-1', 'Image': 'docker:29-cli', 'Project': 'nightly-cleanup', 'Service': 'cleanup',
     'State': 'exited', 'Status': 'Exited (0) 9 hours ago', 'Health': '', 'ExitCode': 0, 'Networks': ['nightly-cleanup_default'],
     'Labels': labels(DOCS, DOCS_SHA, 'nightly-cleanup', {'com.docker.compose.service': 'cleanup', **JOB,
                                                          'cd.doco.job.schedule': '@daily'})},
]))
mapping('alpha-project-docs', 'GET', urlPath='/alpha/v1/api/project/docs-site', req_headers=key('alpha-key'), json_body=env([
    {'ID': 'c3', 'Name': 'docs-site-web-1', 'Image': 'nginx:1.29', 'Project': 'docs-site', 'Service': 'web', 'State': 'exited',
     'Status': 'Exited (1) 3 hours ago', 'Health': '', 'ExitCode': 1, 'Networks': ['docs-site_default'],
     'Labels': labels(DOCS, DOCS_SHA, 'docs-site', {'com.docker.compose.service': 'web'})},
]))
mapping('alpha-project-manual', 'GET', urlPath='/alpha/v1/api/project/manual-tool', req_headers=key('alpha-key'), json_body=env([
    {'ID': 'c4', 'Name': 'manual-tool-1', 'Image': 'busybox', 'Project': 'manual-tool', 'Service': 'tool', 'State': 'running',
     'Status': 'Up 9 days', 'Health': '', 'ExitCode': 0, 'Networks': [], 'Labels': {'com.docker.compose.project': 'manual-tool'}},
]))
mapping('alpha-project-unknown', 'GET', urlPathPattern='/alpha/v1/api/project/[^/]+', req_headers=key('alpha-key'), status=404, priority=7,
        json_body={'error': 'project not found', 'content': '', 'job_id': 'x'})
mapping('alpha-jobs', 'GET', urlPath='/alpha/v1/api/jobs', req_headers=key('alpha-key'), template=True, json_body=env([
    {'name': 'shop-web-backup-1', 'context': 'default', 'stack': 'shop-web', 'mode': 'exec', 'schedule': '0 3 * * *', 'timeout': '1h0m0s',
     'repository': SHOP, 'enabled': True, 'valid': True, 'skip_running': True, 'status': 'idle',
     'last_run_at': now('-1 hours'), 'next_run_at': now('+15 hours'), 'last_run': alpha_runs[4]},
    {'name': 'nightly-cleanup-cleanup-1', 'context': 'default', 'stack': 'nightly-cleanup', 'mode': 'run', 'schedule': '@daily',
     'repository': DOCS, 'enabled': True, 'valid': True, 'skip_running': False, 'status': 'idle', 'next_run_at': now('+6 hours'), 'last_run': None},
]))
mapping('alpha-windows', 'GET', urlPath='/alpha/v1/api/sync-windows', req_headers=key('alpha-key'), template=True, json_body=env({
    'time': now('+0 seconds'),
    'windows': [
        {'name': 'shop-freeze', 'kind': 'deny', 'schedule': '0 18 * * 5', 'duration': '60h', 'timezone': 'Europe/Berlin',
         'repositories': [SHOP], 'deployments': [], 'contexts': [], 'manual_sync': True, 'active': False, 'next_start': now('+3 days')},
        {'name': 'night-maintenance', 'kind': 'allow', 'schedule': '0 1 * * *', 'duration': '4h', 'timezone': 'UTC',
         'repositories': [], 'deployments': [], 'contexts': [], 'manual_sync': False, 'active': True,
         'active_since': now('-1 hours'), 'active_until': now('+3 hours')},
    ]}))
mapping('alpha-stacks', 'GET', urlPath='/alpha/v1/api/stacks', req_headers=key('alpha-key'), status=500, json_body={
    'error': 'Error response from daemon: This node is not a swarm manager. Use "docker swarm init" or "docker swarm join" to connect this node to swarm and try again.',
    'content': 'failed to get stacks', 'job_id': 'x'})
mapping('alpha-project-action', 'POST', urlPathPattern='/alpha/v1/api/project/[^/]+/(start|stop|restart|recreate)', req_headers=key('alpha-key'),
        json_body=env('project action done'))
mapping('alpha-project-delete', 'DELETE', urlPathPattern='/alpha/v1/api/project/[^/]+', req_headers=key('alpha-key'), json_body=env('project removed'))
mapping('alpha-poll', 'POST', urlPath='/alpha/v1/api/poll/run', req_headers=key('alpha-key'), status=202,
        json_body={'content': 'poll job accepted', 'job_id': 'poll-0001'})
mapping('alpha-job-run', 'POST', urlPathPattern='/alpha/v1/api/job/[^/]+/run', req_headers=key('alpha-key'), status=202,
        json_body={'content': 'job started', 'job_id': 'job-0001'})
mapping('alpha-compact', 'POST', urlPath='/alpha/v1/api/storage/compact', req_headers=key('alpha-key'), status=202,
        json_body={'content': {'job_id': 'compact-0001', 'status': 'running', 'message': 'compaction started'}, 'job_id': 'compact-0001'})
metrics = f'''# HELP doco_cd_info Information about doco-cd
# TYPE doco_cd_info gauge
doco_cd_info{{log_level="info",start_time="2026-12-01T08:00:00Z",version="v0.139.0"}} 1
# TYPE doco_cd_deployments_total counter
doco_cd_deployments_total{{context="default",deployment="shop-web",repository="{SHOP}"}} 12
doco_cd_deployments_total{{context="default",deployment="docs-site",repository="{DOCS}"}} 4
doco_cd_deployment_errors_total{{context="default",deployment="shop-web",repository="{SHOP}"}} 2
doco_cd_deployment_duration_seconds_sum{{context="default",deployment="shop-web",repository="{SHOP}"}} 96.5
doco_cd_deployment_duration_seconds_count{{context="default",deployment="shop-web",repository="{SHOP}"}} 12
doco_cd_deployment_duration_seconds_bucket{{context="default",deployment="shop-web",repository="{SHOP}",le="+Inf"}} 12
doco_cd_polls_total{{repository="{SHOP}"}} 140
doco_cd_polls_total{{repository="{DOCS}"}} 140
doco_cd_poll_errors_total{{repository="{DOCS}"}} 3
doco_cd_webhook_requests_total{{repository="{SHOP}"}} 9
doco_cd_deployments_active{{repository="{SHOP}"}} 0
doco_cd_deployments_queued{{repository="{SHOP}"}} 0
doco_cd_git_mirror_size_bytes{{repository="{SHOP}"}} 7340032
doco_cd_git_mirror_size_bytes{{repository="{DOCS}"}} 1048576
doco_cd_scheduled_runs_total{{context="default",execution_mode="exec",job="shop-web-backup-1",mode="exec",stack="shop-web"}} 30
doco_cd_scheduled_run_errors_total{{context="default",execution_mode="exec",job="shop-web-backup-1",mode="exec",stack="shop-web"}} 1
'''
mapping('alpha-metrics', 'GET', url='/alpha-metrics/metrics', headers={'Content-Type': 'text/plain; version=0.0.4'}, body=metrics)

# ---------------- alpha's log store: a fake VictoriaLogs (JSON lines, as /select/logsql/* answers) ----------------
def log(offset, service, level, msg, stream='stdout'):
    return json.dumps({'_time': now(offset), '_stream': '{host="alpha-host",project="shop-web",service="%s"}' % service,
                       '_msg': msg, 'host': 'alpha-host', 'project': 'shop-web', 'service': service,
                       'container': 'shop-web-%s-1' % service, 'stream': stream, 'level': level})
# newest first, as `| sort by (_time desc)` returns them; the error line carries ANSI colour codes
shop_logs = [log('-1 minutes', 'app', 'error', '\u001b[31mERROR\u001b[0m payment provider timed out', 'stderr'),
             log('-3 minutes', 'app', 'info', 'GET /cart 200 12ms'),
             log('-5 minutes', 'db', 'info', 'checkpoint complete')]
mapping('alpha-logs-query', 'GET', urlPath='/alpha-logs/select/logsql/query', template=True,
        query={'query': {'contains': 'host:="alpha-host" project:="shop-web"'}},
        headers={'Content-Type': 'application/stream+json'}, body='\n'.join(shop_logs) + '\n')
# the live tail: two lines, then the stream ends
mapping('alpha-logs-tail', 'GET', urlPath='/alpha-logs/select/logsql/tail', template=True,
        query={'query': {'contains': 'host:="alpha-host" project:="shop-web"'}},
        headers={'Content-Type': 'application/stream+json'},
        body=log('-0 seconds', 'app', 'warn', 'slow query: 1200ms') + '\n' + log('-0 seconds', 'app', 'info', 'GET / 200') + '\n')

# ---------------- beta: Swarm, key without projects:inspect, actions forbidden ----------------
mapping('beta-health', 'GET', url='/beta/v1/health', json_body=env('healthy'))
mapping('beta-wrong-key', 'ANY', urlPattern='/beta/v1/api/.*', status=401, priority=9, json_body={'error': 'invalid api key', 'content': '', 'job_id': 'x'})
mapping('beta-runs', 'GET', urlPath='/beta/v1/api/runs', req_headers=key('beta-key'), template=True, json_body=env([
    run('run-beta-1', 'poll', 'succeeded', 'github.com/acme/infra', '-3 hours', 'deployed monitoring', 'c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00', took=128),
]))
mapping('beta-projects', 'GET', urlPathPattern='/beta/v1/api/projects?', req_headers=key('beta-key'), status=403,
        json_body={'error': 'insufficient API key permissions', 'content': '', 'job_id': 'x'})
mapping('beta-jobs', 'GET', urlPath='/beta/v1/api/jobs', req_headers=key('beta-key'), json_body=env(None))
mapping('beta-windows', 'GET', urlPath='/beta/v1/api/sync-windows', req_headers=key('beta-key'), template=True,
        json_body=env({'time': now('+0 seconds'), 'windows': []}))
def service(id, name, stack, image, replicas, running, repo='github.com/acme/infra', extra=None, ports=None):
    return {'ID': id, 'Version': {'Index': 10}, 'Spec': {'Name': name, 'Labels': {'com.docker.stack.namespace': stack,
            'cd.doco.source.name': repo, 'cd.doco.source.url': 'https://github.com/acme/infra.git',
            'cd.doco.deployment.target.sha': 'c0ffee00c0ffee00c0ffee00c0ffee00c0ffee00', **(extra or {})},
            'TaskTemplate': {'ContainerSpec': {'Image': image + '@sha256:0123456789abcdef'}},
            'Mode': {'Replicated': {'Replicas': replicas}}},
            'Endpoint': {'Ports': ports or []},
            'ServiceStatus': {'RunningTasks': running, 'DesiredTasks': replicas}, 'UpdateStatus': {'State': 'completed', 'Message': 'update completed'}}
beta_services = [service('s1', 'monitoring_prometheus', 'monitoring', 'prom/prometheus:v3.5.0', 1, 1),
                 service('s2', 'monitoring_grafana', 'monitoring', 'grafana/grafana:12.2.0', 2, 1,
                         extra={'traefik.http.routers.grafana.rule': 'Host(`grafana.example.com`)',
                                'traefik.http.routers.grafana.tls.certresolver': 'le'},
                         ports=[{'Protocol': 'tcp', 'TargetPort': 3000, 'PublishedPort': 3000, 'PublishMode': 'ingress'}])]
mapping('beta-stacks', 'GET', urlPath='/beta/v1/api/stacks', req_headers=key('beta-key'), json_body=env({'monitoring': beta_services}))
mapping('beta-stack', 'GET', urlPath='/beta/v1/api/stack/monitoring', req_headers=key('beta-key'), json_body=env(beta_services))
mapping('beta-forbidden', 'POST', urlPathPattern='/beta/v1/api/.*', req_headers=key('beta-key'), status=403, priority=6,
        json_body={'error': 'insufficient API key permissions', 'content': '', 'job_id': 'x'})
mapping('beta-scale', 'POST', urlPath='/beta/v1/api/stack/monitoring/scale', req_headers=key('beta-key'), priority=4,
        json_body=env('service scaled'))

# ---------------- Git smart HTTP ----------------
def pkt(line):
    data = line.encode()
    return f'{len(data) + 4:04x}'.encode() + data
def advert(refs, head_target):
    out = pkt('# service=git-upload-pack\n') + b'0000'
    first = True
    for name, sha in refs:
        if first:
            caps = f'multi_ack thin-pack side-band side-band-64k ofs-delta shallow no-progress include-tag symref=HEAD:{head_target} agent=git/2.47.0'
            out += pkt(f'{sha} {name}\0{caps}\n')
            first = False
        else:
            out += pkt(f'{sha} {name}\n')
    return out + b'0000'
shop = advert([('HEAD', SHOP_SHA), ('refs/heads/main', SHOP_SHA), ('refs/heads/develop', OLD_SHA)], 'refs/heads/main')
docs = advert([('HEAD', DOCS_SHA), ('refs/heads/main', DOCS_SHA), ('refs/tags/v1.0', DOCS_TAG_OBJ), ('refs/tags/v1.0^{}', DOCS_SHA)], 'refs/heads/main')
open(os.path.join(F, 'shop-info-refs.bin'), 'wb').write(shop)
open(os.path.join(F, 'docs-info-refs.bin'), 'wb').write(docs)
git_headers = {'Content-Type': 'application/x-git-upload-pack-advertisement', 'Cache-Control': 'no-cache'}
auth = 'Basic ' + base64.b64encode(b'x-access-token:git-token').decode()
mapping('git-shop', 'GET', urlPath='/git/acme/shop.git/info/refs', query={'service': {'equalTo': 'git-upload-pack'}},
        req_headers={'Authorization': {'equalTo': auth}}, headers=git_headers, file='shop-info-refs.bin', priority=3)
mapping('git-shop-unauthorized', 'GET', urlPath='/git/acme/shop.git/info/refs', status=401,
        headers={'WWW-Authenticate': 'Basic realm="git"', 'Content-Type': 'text/plain'}, body='Unauthorized', priority=8)
mapping('git-docs', 'GET', urlPath='/git/acme/docs.git/info/refs', query={'service': {'equalTo': 'git-upload-pack'}},
        headers=git_headers, file='docs-info-refs.bin')
# ---------------- alpha's log store: lines per level over time (/select/logsql/hits) ----------------
# Buckets without lines are left out, as VictoriaLogs does; the -3 hours bucket lies outside a 1h window.
mapping('alpha-logs-hits', 'GET', urlPath='/alpha-logs/select/logsql/hits', template=True,
        query={'query': {'contains': 'host:="alpha-host" project:="shop-web"'}},
        json_body={'hits': [
            {'fields': {'level': 'error'}, 'timestamps': [now('-20 minutes'), now('-1 minutes')], 'values': [4, 1], 'total': 5},
            {'fields': {'level': 'info'}, 'timestamps': [now('-3 hours'), now('-50 minutes'), now('-3 minutes')],
             'values': [99, 30, 12], 'total': 141},
            {'fields': {'level': ''}, 'timestamps': [now('-10 minutes')], 'values': [2], 'total': 2}]})

# ---------------- alpha's Prometheus: active alerts (/api/v1/alerts) ----------------
# A firing project alert, a pending service alert, a host alert, one of a project doco-cd does not know (counts as
# host), one of another host and an inactive one (both must not show).
def alert(name, state, labels, summary, active):
    return {'labels': {'alertname': name, **labels}, 'annotations': {'summary': summary, 'description': ''},
            'state': state, 'activeAt': active, 'value': '1.5e+01'}
mapping('alpha-prometheus-alerts', 'GET', urlPath='/alpha-prometheus/api/v1/alerts', template=True, json_body={
    'status': 'success', 'data': {'alerts': [
        alert('LogErrorsSustained', 'firing', {'host': 'alpha-host', 'project': 'shop-web', 'severity': 'warning'},
              'shop-web logs errors', now('-20 minutes')),
        alert('LogCrash', 'pending', {'host': 'alpha-host', 'project': 'shop-web', 'service': 'app', 'severity': 'critical'},
              'app panicked', now('-2 minutes')),
        alert('DocsDown', 'firing', {'host': 'alpha-host', 'project': 'docs-site', 'severity': 'warning'},
              'docs-site is down', now('-1 hours')),
        alert('DiskAlmostFull', 'firing', {'host': 'alpha-host', 'severity': 'critical', 'mountpoint': '/data'},
              'Disk /data is 93% full', now('-3 hours')),
        alert('LogErrorsSustained', 'firing', {'host': 'alpha-host', 'project': 'old-thing', 'severity': 'warning'},
              'old-thing logs errors', now('-5 hours')),
        alert('LogCrash', 'firing', {'host': 'other-host', 'project': 'shop-web', 'severity': 'critical'},
              'elsewhere', now('-1 hours')),
        alert('Watchdog', 'inactive', {'host': 'alpha-host'}, 'always', now('-1 days'))]}})

# ---------------- alpha's log store: only the error lines (issues collect these) ----------------
# the two payment lines differ only in numbers: one error signature, counted twice
shop_errors = [log('-1 minutes', 'app', 'error', 'ERROR payment provider timed out after 3000 ms (order 4711)', 'stderr'),
               log('-4 minutes', 'app', 'error', 'ERROR payment provider timed out after 2950 ms (order 4702)', 'stderr'),
               log('-6 minutes', 'db', 'error', 'could not serialize access due to concurrent update', 'stderr')]
mapping('alpha-logs-errors', 'GET', urlPath='/alpha-logs/select/logsql/query', template=True, priority=3,
        query={'query': {'contains': 'host:="alpha-host" project:="shop-web" level:in("error")'}},
        headers={'Content-Type': 'application/stream+json'}, body='\n'.join(shop_errors) + '\n')

# ---------------- a Gitea for the shop repository's issues (token issue-token, user dashboard-bot) ----------------
import hashlib
def finding_hash(key):
    return hashlib.sha256(key.encode()).hexdigest()[:12]
def marker(key, seen):
    return '<!-- doco-cd-dashboard:state ' + json.dumps({'v': 1, 'key': key, 'seen': seen, 'at': '2026-12-01T10:00:00Z'},
                                                        separators=(',', ':')) + ' -->'
DB_ERROR = finding_hash('error\ndb\ncould not serialize access due to concurrent update')
def gitea_issue(number, title, state, body, user='dashboard-bot'):
    return {'number': number, 'title': title, 'state': state, 'body': body,
            'html_url': 'https://git.example.com/acme/shop/issues/%d' % number, 'user': {'login': user},
            'created_at': '2026-12-01T10:00:00Z', 'updated_at': '2026-12-02T10:00:00Z'}
issue_token = {'Authorization': {'equalTo': 'token issue-token'}}
G = '/gitea/api/v1/repos/acme/shop'
mapping('gitea-user', 'GET', urlPath='/gitea/api/v1/user', req_headers=issue_token, json_body={'login': 'dashboard-bot', 'id': 7})
mapping('gitea-user-unauthorized', 'GET', urlPathPattern='/gitea/api/v1/.*', status=401, priority=9,
        json_body={'message': 'token is required'})
mapping('gitea-issues', 'GET', urlPath=G + '/issues', req_headers=issue_token,
        query={'created_by': {'equalTo': 'dashboard-bot'}, 'state': {'equalTo': 'all'}}, json_body=[
            gitea_issue(12, '[shop-web] 3 error lines on Alpha', 'open',
                        'Errors.\n\n' + marker('alpha/shop-web/logs', [DB_ERROR])),
            gitea_issue(9, '[shop-web] LogErrorsSustained', 'closed',
                        'Alert.\n\n' + marker('alpha/shop-web/alert:LogErrorsSustained', [])),
            gitea_issue(8, 'Broken marker', 'open', 'x <!-- doco-cd-dashboard:state {not json -->'),
            gitea_issue(5, 'Written by a person', 'open', 'a person ' + marker('alpha/shop-web/logs', []), user='alice'),
            gitea_issue(3, '[docs-site] errors', 'open', marker('alpha/docs-site/logs', []))])
mapping('gitea-labels', 'GET', urlPath=G + '/labels', req_headers=issue_token,
        json_body=[{'id': 1, 'name': 'incident'}, {'id': 2, 'name': 'bug'}])
mapping('gitea-create', 'POST', urlPath=G + '/issues', req_headers=issue_token, status=201,
        json_body=gitea_issue(13, 'created', 'open', 'body'))
mapping('gitea-edit', 'PATCH', urlPathPattern=G + '/issues/[0-9]+', req_headers=issue_token, status=201,
        json_body=gitea_issue(12, 'edited', 'open', 'body'))
mapping('gitea-comment', 'POST', urlPathPattern=G + '/issues/[0-9]+/comments', req_headers=issue_token, status=201,
        json_body={'id': 100, 'body': 'comment'})

print(n, 'mappings')
