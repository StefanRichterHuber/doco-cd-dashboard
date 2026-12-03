package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.util.ArrayList;
import java.util.List;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Schedule;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;
import io.github.stefanrichterhuber.dococd.dashboard.doco.model.ScheduledJob;

/**
 * The schedule of a doco-cd scheduled job container (cd.doco.job.enabled=true): its cron expression in words, and the
 * next and last run as doco-cd reports them in its jobs list. Without jobs:read only the labels are known.
 */
@Singleton
@Priority(70)
public class JobSchedule implements AnnotationProvider {

    static final String ENABLED = "cd.doco.job.enabled";
    static final String SCHEDULE = "cd.doco.job.schedule";
    static final String TIMEOUT = "cd.doco.job.timeout";
    static final String NOTIFY_ON = "cd.doco.job.notify_on";

    @Override
    public String id() {
        return "job-schedule";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        if (!"true".equalsIgnoreCase(String.valueOf(s.label(ENABLED)).strip())) {
            return List.of();
        }
        ScheduledJob job = s.job();
        String cron = job != null && job.schedule() != null && !job.schedule().isBlank() ? job.schedule()
                : s.label(SCHEDULE);
        if (cron == null || cron.isBlank()) {
            return List.of();
        }
        List<String> labels = new ArrayList<>(List.of(ENABLED));
        for (String l : List.of(SCHEDULE, TIMEOUT, NOTIFY_ON)) {
            if (s.label(l) != null) {
                labels.add(l);
            }
        }
        String timeout = job != null && job.timeout() != null ? job.timeout() : s.label(TIMEOUT);
        String notifyOn = job != null && job.notifyOn() != null ? job.notifyOn() : s.label(NOTIFY_ON);
        return List.of(new Schedule(Scope.CONTAINER, labels, true, cron.strip(), CronText.describe(cron),
                job == null ? null : job.nextRunAt(), job == null ? null : job.lastRunAt(),
                job == null || job.lastRun() == null ? null : job.lastRun().status(), timeout, notifyOn,
                job == null || job.scheduleError() == null || job.scheduleError().isBlank() ? null
                        : job.scheduleError()));
    }
}
