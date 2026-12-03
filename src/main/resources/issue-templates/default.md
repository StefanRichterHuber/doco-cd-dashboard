{! The built-in issue template of doco-cd dashboard. Copy it to start your own: see docs/reactions.md. !}
{#fragment id=title}
{#if alert}[{project.name}] {alert.name}{#if alert.summary}: {alert.summary}{/if}{#else}[{project.name}] {#if logs}{logs.errors} error lines{#else}Errors{/if} on {instance.name}{/if}
{/fragment}
{#fragment id=labels}
{/fragment}
{#fragment id=assignees}
{/fragment}
{#fragment id=body}
{#if alert}
**{alert.name.md}** is {alert.state}{#if alert.severity} ({alert.severity.md}){/if} since {alert.since ?: 'unknown'}{#if alert.service}, service `{alert.service}`{/if}.
{#if alert.summary}

{alert.summary.md}
{/if}
{#if alert.description}

{alert.description.md}
{/if}

{/if}
| | |
| --- | --- |
| Project | {project.name} ({project.status ?: 'unknown'}) on {instance.name}, context {project.context} |
| Repository | {repository.name}{#if repository.reference} ({repository.reference}){/if} |
| Deployed revision | {deploy.revision ?: 'unknown'}{#if deploy.at}, since {deploy.at}{/if} |
{#if link}
| Dashboard | {link} |
{/if}
{#if deploy.runs}

Last runs:
{#for run in deploy.runs}
- {run.at}: {run.status} ({run.trigger}){#if run.revision}, {run.revision}{/if}
{/for}
{/if}
{#if findings}

### Findings

{#for f in findings}
- {#if f.kind == 'error'}{f.count}× {/if}{#if f.service}`{f.service}`: {/if}{f.text.md}
{/for}
{/if}
{#if logs}

### Logs {logs.from} to {logs.to}

{#for entry in logs.counts.entrySet}{entry.key}: {entry.value}{#if entry_hasNext}, {/if}{/for}
{#if logs.error}

The log store could not be asked: {logs.error.md}
{/if}
{#if logs.text}

Newest error lines:

{logs.text.codeBlock}
{/if}
{/if}

Opened by doco-cd dashboard{#if triggeredBy} for {triggeredBy.md}{/if}.
{/fragment}
{#fragment id=comment}
New since the last report{#if triggeredBy} (for {triggeredBy.md}){/if}:

{#for f in findings}
- {#if f.kind == 'error'}{f.count}× {/if}{#if f.service}`{f.service}`: {/if}{f.text.md}{#if f.lastSeen}, last {f.lastSeen}{/if}
{/for}
{#if logs}
{#if logs.text}

{logs.text.codeBlock}
{/if}
{/if}
{/fragment}
