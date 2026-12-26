package io.github.stefanrichterhuber.dococd.dashboard.signals.providers;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.doco.model.Run;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.StackService;
import io.github.stefanrichterhuber.dococd.dashboard.git.RepoStatus;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.InstanceMonitor;
import io.github.stefanrichterhuber.dococd.dashboard.monitor.ProjectRow;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal;
import io.github.stefanrichterhuber.dococd.dashboard.signals.Signal.Severity;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalProvider;
import io.github.stefanrichterhuber.dococd.dashboard.signals.SignalSource;

/**
 * Deployments: the newest doco-cd run that deployed a project (or stack) failed (warning), or the deployed revision
 * is not the one the branch points to now (info; only for configured repositories, and only when the project was
 * deployed from the configured reference).
 */
@Singleton
@Priority(60)
public class DeploySignals implements SignalProvider {

    @Override
    public String id() {
        return "deploy";
    }

    @Override
    public Found signals(SignalSource s) {
        List<Signal> result = new ArrayList<>();
        for (ProjectRow p : s.projects()) {
            if (!p.managed() || p.allRetired()) {
                continue; // nobody deploys a retired project any more
            }
            Run run = newest(s.runs(), p.name(), p.context());
            if (run != null && "failed".equals(run.status())) {
                result.add(failed(run).project(p.context(), p.name()).build());
            }
            Signal.Builder drift = drift(s, p.repository(), p.reference(), p.revision());
            if (drift != null) {
                result.add(drift.project(p.context(), p.name()).build());
            }
        }
        // a stack: once, from the labels of its first service that names a revision
        Map<String, StackService> stacks = new LinkedHashMap<>();
        s.stacks().stream().filter(x -> x.labels() != null && x.labels().get(InstanceMonitor.LABEL_REVISION) != null)
                .forEach(x -> stacks.putIfAbsent(x.stack(), x));
        s.stacks().forEach(x -> stacks.putIfAbsent(x.stack(), x));
        String context = s.instance().contexts().getFirst();
        stacks.values().forEach(x -> {
            Run run = newest(s.runs(), x.stack(), null);
            if (run != null && "failed".equals(run.status())) {
                result.add(failed(run).stack(context, x.stack()).build());
            }
            Map<String, String> labels = x.labels() == null ? Map.of() : x.labels();
            Signal.Builder drift = drift(s, labels.get(InstanceMonitor.LABEL_REPOSITORY),
                    labels.get(InstanceMonitor.LABEL_REFERENCE), labels.get(InstanceMonitor.LABEL_REVISION));
            if (drift != null) {
                result.add(drift.stack(context, x.stack()).build());
            }
        });
        return Found.of(result);
    }

    private Signal.Builder failed(Run run) {
        String message = run.message() == null || run.message().isBlank() ? "doco-cd reports the run as failed"
                : run.message();
        return Signal.about(id(), Severity.WARNING, "Deploy failed").detail(message).since(time(run))
                .subject("run");
    }

    private Signal.Builder drift(SignalSource s, String repository, String reference, String revision) {
        RepoStatus head = s.repository(repository);
        if (head == null || head.sha() == null || revision == null || revision.isBlank()) {
            return null;
        }
        if (reference != null && head.ref() != null && !reference.equals(head.ref())) {
            return null; // deployed from another branch or tag than the configured one
        }
        if (revision.equalsIgnoreCase(head.sha())) {
            return null;
        }
        String ref = head.ref() == null ? "the branch" : head.ref().replaceFirst("^refs/(heads|tags)/", "");
        return Signal.about(id(), Severity.INFO, "Behind its branch")
                .detail("Deployed " + shortSha(revision) + ", " + ref + " is at " + shortSha(head.sha()))
                .subject("drift");
    }

    /** The newest run that deployed the project (stack name, and context when the run names one). */
    static Run newest(List<Run> runs, String project, String context) {
        return runs.stream()
                .filter(r -> r.deployments() != null && r.deployments().stream()
                        .anyMatch(d -> project.equals(d.stack())
                                && (context == null || d.context() == null || context.equals(d.context()))))
                .max(Comparator.comparing(r -> r.createdAt() == null ? OffsetDateTime.MIN : r.createdAt()))
                .orElse(null);
    }

    private static Instant time(Run r) {
        OffsetDateTime t = r.finishedAt() != null ? r.finishedAt() : r.createdAt();
        return t == null ? null : t.toInstant();
    }

    private static String shortSha(String sha) {
        return sha.length() > 7 ? sha.substring(0, 7) : sha;
    }
}
