// The actions users start on projects, stacks, jobs and repositories: confirmation, call, feedback.
import { del, enc, post, query } from '../api';
import { confirmAction, runAction } from './ui';

const base = (tenant: string, instance: string) => `api/t/${enc(tenant)}/i/${enc(instance)}`;

const PROJECT_TEXT: Record<string, { label: string; message: string }> = {
  start: { label: 'Start', message: 'Start all containers of the project.' },
  stop: { label: 'Stop', message: 'Stop all containers of the project. Nothing is removed.' },
  restart: { label: 'Restart', message: 'Restart all containers of the project.' },
  recreate: {
    label: 'Recreate',
    message:
      'Recreate the containers from the revision doco-cd last deployed (not the latest commit). Containers are replaced.',
  },
};

export async function projectAction(tenant: string, instance: string, project: string, context: string, action: string) {
  const text = PROJECT_TEXT[action];
  const ok = await confirmAction({
    title: `${text.label} ${project}?`,
    message: text.message,
    confirmLabel: text.label,
    danger: action === 'stop' || action === 'recreate',
  });
  if (!ok) return null;
  return runAction(`${text.label} ${project}`, () =>
    post(`${base(tenant, instance)}/projects/${enc(project)}/${action}${query({ context })}`),
  );
}

export async function deleteProject(tenant: string, instance: string, project: string, context: string) {
  const values = await confirmAction({
    title: `Remove project ${project}?`,
    message:
      'Stops and removes the containers and networks of the project. doco-cd deploys it again on its next poll or webhook unless it is removed from the repository.',
    confirmLabel: 'Remove',
    danger: true,
    typeToConfirm: project,
    checkboxes: [
      { name: 'volumes', label: 'Also remove its volumes (data is lost)' },
      { name: 'images', label: 'Also remove its images' },
    ],
  });
  if (!values) return null;
  return runAction(`Remove ${project}`, () =>
    del(`${base(tenant, instance)}/projects/${enc(project)}${query({ context, volumes: !!values.volumes, images: !!values.images })}`),
  );
}

export async function stackAction(tenant: string, instance: string, stack: string, action: 'restart' | 'run', service?: string) {
  const target = service ? `${service} of ${stack}` : stack;
  const ok = await confirmAction({
    title: action === 'restart' ? `Restart ${target}?` : `Run job service ${target}?`,
    message:
      action === 'restart'
        ? 'Forces a rolling update of the services, which restarts their tasks.'
        : 'Starts the job service once (replicated-job or global-job mode).',
    confirmLabel: action === 'restart' ? 'Restart' : 'Run',
  });
  if (!ok) return null;
  return runAction(`${action === 'restart' ? 'Restart' : 'Run'} ${target}`, () =>
    post(`${base(tenant, instance)}/stacks/${enc(stack)}/${action}${query({ service })}`),
  );
}

export async function scaleService(tenant: string, instance: string, stack: string, service: string, current: number) {
  const values = await confirmAction({
    title: `Scale ${service}`,
    message: 'Set the number of replicas. doco-cd may change it back on its next deployment of the stack.',
    confirmLabel: 'Scale',
    number: { name: 'replicas', label: 'Replicas', value: current, min: 0 },
  });
  if (!values) return null;
  return runAction(`Scale ${service} to ${values.replicas}`, () =>
    post(`${base(tenant, instance)}/stacks/${enc(stack)}/scale${query({ service, replicas: Number(values.replicas) })}`),
  );
}

export async function deleteStack(tenant: string, instance: string, stack: string) {
  const values = await confirmAction({
    title: `Remove stack ${stack}?`,
    message: 'Removes all services, networks, configs and secrets of the stack.',
    confirmLabel: 'Remove',
    danger: true,
    typeToConfirm: stack,
  });
  if (!values) return null;
  return runAction(`Remove ${stack}`, () => del(`${base(tenant, instance)}/stacks/${enc(stack)}`));
}

export async function runJob(tenant: string, instance: string, job: string, context: string, stack?: string) {
  const ok = await confirmAction({
    title: `Run ${job} now?`,
    message: 'Runs the scheduled job once, in the background. Its result shows up under runs.',
    confirmLabel: 'Run now',
  });
  if (!ok) return null;
  return runAction(`Run ${job}`, () => post(`${base(tenant, instance)}/jobs/${enc(job)}/run${query({ context, stack })}`));
}

export async function deploy(tenant: string, repo: string, repoName: string, instance: string, instanceName: string) {
  const ok = await confirmAction({
    title: `Deploy ${repoName} on ${instanceName}?`,
    message:
      'doco-cd polls the repository once and deploys what changed. Pauses, sync windows and trust checks still apply.',
    confirmLabel: 'Deploy now',
  });
  if (!ok) return null;
  return runAction(`Deploy ${repoName}`, () => post(`api/t/${enc(tenant)}/repos/${enc(repo)}/deploy${query({ instance })}`));
}

export async function compact(tenant: string, instance: string, repo?: string, repoName?: string) {
  const ok = await confirmAction({
    title: `Compact Git mirrors${repoName ? ` of ${repoName}` : ''}?`,
    message: 'Repacks doco-cd\'s cached Git mirrors to save disk space. Runs in the background.',
    confirmLabel: 'Compact',
  });
  if (!ok) return null;
  return runAction('Compact mirrors', () => post(`${base(tenant, instance)}/compact${query({ repository: repo })}`));
}
