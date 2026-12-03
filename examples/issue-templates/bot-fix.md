{! An issue for a bot: mentioned, assigned and labelled by the template, never by text from the logs.
   Replace fix-bot with your bot's user name. Uses alert, so map it to alerts only:
   dashboard.issues.by-type: alert:LogCrash: bot-fix !}
{#fragment id=title}[{project.name}] {alert.name}{#if alert.service} in {alert.service}{/if}{/fragment}
{#fragment id=labels}incident, ai-fix{/fragment}
{#fragment id=assignees}fix-bot{/fragment}
{#fragment id=body}
@fix-bot please look into this.

**{alert.name.md}**{#if alert.summary}: {alert.summary.md}{/if}, firing since {alert.since ?: 'unknown'}.

- Project: {project.name} on {instance.name}
- Repository: {repository.url}{#if repository.reference} ({repository.reference}){/if}
- Deployed revision: {deploy.revision ?: 'unknown'}{#if deploy.at} since {deploy.at}{/if}
{#if link}
- Dashboard: {link}
{/if}
{#if logs}
{#if logs.text}

Newest error lines:

{logs.text.codeBlock}
{/if}
{/if}
{/fragment}
{#fragment id=comment}
@fix-bot new since the last report:

{#for f in findings}
- {f.text.md}{#if f.count > 1} ({f.count}×){/if}
{/for}
{/fragment}
