package io.github.stefanrichterhuber.dococd.dashboard.metrics;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.RepoUrls;
import io.github.stefanrichterhuber.dococd.dashboard.metrics.PrometheusTextParser.Sample;

/**
 * Scraped metrics per instance, in memory for dashboard.metrics-retention. Each scrape keeps the raw samples of the
 * doco_cd_* families we chart (so they can be filtered per tenant later) and drops the rest.
 */
@Singleton
public class MetricsStore {

    /** One scrape: when, and the samples of the charted families. */
    public record Scrape(Instant at, List<Sample> samples) {
    }

    /** A charted point: start of the bucket and the value (increase for counters, average for gauges). */
    public record Point(Instant t, Double v) {
    }

    public record SeriesView(String key, String label, String kind, String unit, List<Point> points) {
    }

    /** Totals per repository since doco-cd started (counters are cumulative). */
    public record RepositoryTotals(String repository, double deployments, double errors, double polls,
            double pollErrors, Double avgDeploymentSeconds) {
    }

    public record MetricsView(String version, String startTime, Instant lastScrape, List<SeriesView> series,
            List<RepositoryTotals> repositories) {
    }

    private static final Set<String> KEPT = Set.of(java.util.Arrays.stream(Series.values()).map(s -> s.metric)
            .toArray(String[]::new));

    private final Duration retention;
    private final Map<String, Deque<Scrape>> scrapes = new ConcurrentHashMap<>();
    private final Map<String, Sample> info = new ConcurrentHashMap<>();

    @Inject
    public MetricsStore(DashboardConfig config) {
        this.retention = config.metricsRetention();
    }

    public MetricsStore(Duration retention) {
        this.retention = retention;
    }

    public void add(String instance, Instant at, List<Sample> samples) {
        samples.stream().filter(s -> s.name().equals("doco_cd_info")).findFirst().ifPresent(s -> info.put(instance, s));
        List<Sample> kept = samples.stream().filter(s -> KEPT.contains(s.name())).toList();
        Deque<Scrape> deque = scrapes.computeIfAbsent(instance, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(new Scrape(at, kept));
            Instant oldest = at.minus(retention);
            while (!deque.isEmpty() && deque.peekFirst().at().isBefore(oldest)) {
                deque.removeFirst();
            }
        }
    }

    /** doco-cd's version from doco_cd_info, when scraped. */
    public Optional<String> version(String instance) {
        return Optional.ofNullable(info.get(instance)).map(s -> s.label("version")).filter(v -> !v.isEmpty());
    }

    private List<Scrape> scrapes(String instance) {
        Deque<Scrape> deque = scrapes.get(instance);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }

    /**
     * Series of an instance over the last range, in buckets; only samples whose repository label passes the filter
     * (samples without a repository label always pass).
     */
    public MetricsView view(String instance, Duration range, int buckets, Predicate<String> repositoryFilter,
            Instant now) {
        Predicate<Sample> filter = s -> !s.labels().containsKey("repository")
                || repositoryFilter.test(s.label("repository"));
        List<Scrape> all = scrapes(instance);
        Instant from = now.minus(range);
        Duration step = range.dividedBy(buckets);
        List<SeriesView> series = new ArrayList<>();
        for (Series s : Series.values()) {
            series.add(new SeriesView(s.name(), s.label, s.kind.name(), s.unit, points(all, s, filter, from, step,
                    buckets)));
        }
        Sample i = info.get(instance);
        Instant last = all.isEmpty() ? null : all.getLast().at();
        List<RepositoryTotals> repos = all.isEmpty() ? List.of() : totals(all.getLast().samples(), repositoryFilter);
        return new MetricsView(i == null ? null : i.label("version"), i == null ? null : i.label("start_time"), last,
                series, repos);
    }

    static List<Point> points(List<Scrape> all, Series s, Predicate<Sample> filter, Instant from, Duration step,
            int buckets) {
        Map<Integer, List<double[]>> byBucket = new TreeMap<>();
        double previous = Double.NaN;
        for (Scrape scrape : all) {
            double value = s.sum(scrape.samples(), filter);
            double point;
            if (s.kind == Series.Kind.COUNTER) {
                if (Double.isNaN(previous)) {
                    point = Double.NaN; // first scrape: no increase known
                } else if (Double.isNaN(value)) {
                    point = Double.NaN;
                } else {
                    point = value >= previous ? value - previous : value; // a reset restarts at value
                }
                if (!Double.isNaN(value)) {
                    previous = value;
                }
            } else {
                point = value;
            }
            if (scrape.at().isBefore(from) || Double.isNaN(point)) {
                continue;
            }
            int bucket = (int) Math.min(buckets - 1, Duration.between(from, scrape.at()).toMillis() / step.toMillis());
            byBucket.computeIfAbsent(bucket, k -> new ArrayList<>()).add(new double[] { point });
        }
        List<Point> points = new ArrayList<>(buckets);
        for (int b = 0; b < buckets; b++) {
            List<double[]> values = byBucket.get(b);
            Double v = null;
            if (values != null) {
                double sum = values.stream().mapToDouble(x -> x[0]).sum();
                v = s.kind == Series.Kind.COUNTER ? sum : sum / values.size();
            }
            points.add(new Point(from.plus(step.multipliedBy(b)), v));
        }
        return points;
    }

    static List<RepositoryTotals> totals(List<Sample> samples, Predicate<String> repositoryFilter) {
        Map<String, double[]> byRepo = new LinkedHashMap<>();
        for (Sample s : samples) {
            String repo = s.label("repository");
            if (repo.isEmpty() || !repositoryFilter.test(repo)) {
                continue;
            }
            double[] t = byRepo.computeIfAbsent(RepoUrls.normalize(repo), k -> new double[6]);
            int index = switch (s.name()) {
                case "doco_cd_deployments_total" -> 0;
                case "doco_cd_deployment_errors_total" -> 1;
                case "doco_cd_polls_total" -> 2;
                case "doco_cd_poll_errors_total" -> 3;
                case "doco_cd_deployment_duration_seconds_sum" -> 4;
                case "doco_cd_deployment_duration_seconds_count" -> 5;
                default -> -1;
            };
            if (index >= 0 && Double.isFinite(s.value())) {
                t[index] += s.value();
            }
        }
        List<RepositoryTotals> result = new ArrayList<>();
        byRepo.forEach((repo, t) -> result.add(new RepositoryTotals(repo, t[0], t[1], t[2], t[3],
                t[5] > 0 ? t[4] / t[5] : null)));
        result.sort((a, b) -> Double.compare(b.deployments(), a.deployments()));
        return result;
    }

    /** For tests: the last value of a series (sum over all samples). */
    Map<Series, Double> latest(String instance) {
        List<Scrape> all = scrapes(instance);
        Map<Series, Double> result = new EnumMap<>(Series.class);
        if (!all.isEmpty()) {
            for (Series s : Series.values()) {
                result.put(s, s.sum(all.getLast().samples(), x -> true));
            }
        }
        return result;
    }
}
