package io.github.stefanrichterhuber.dococd.dashboard.prometheus;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.InstanceDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.PrometheusDef;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.CustomMetrics.CustomMetric;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.Matrix;
import io.github.stefanrichterhuber.dococd.dashboard.prometheus.PrometheusClient.TimeSeries;

/**
 * Metric charts from an instance's Prometheus connection: the containers of a Compose project (cAdvisor), the Docker
 * host (node-exporter) and the metrics a project declares in its labels ({@link CustomMetrics}). The dashboard builds
 * the standard queries itself, always narrowed to the instance's prometheus.labels.
 */
@Singleton
public class PrometheusMetrics {

    /** A time range of the charts and the distance between two points. */
    public record Range(String name, Duration length, Duration step) {

        /** The window of rate(): two steps, at least two minutes (several scrapes). */
        public Duration rateWindow() {
            Duration two = step.multipliedBy(2);
            return two.compareTo(Duration.ofMinutes(2)) < 0 ? Duration.ofMinutes(2) : two;
        }
    }

    public static final Map<String, Range> RANGES = ranges(new Range("1h", Duration.ofHours(1), Duration.ofMinutes(1)),
            new Range("6h", Duration.ofHours(6), Duration.ofMinutes(5)),
            new Range("24h", Duration.ofHours(24), Duration.ofMinutes(20)),
            new Range("7d", Duration.ofDays(7), Duration.ofHours(2)));

    /** One query of a chart; legend names its series: text with {{label}} placeholders, or null for the labels. */
    public record Part(String query, String legend) {
    }

    /**
     * A chart before it ran: its queries, or why it cannot run. stackable: its series add up to a meaningful total
     * (e.g. CPU per service), so the browser offers them as stacked areas; stacked: it starts that way (the series are
     * parts of a whole). A stacked chart is always stackable.
     */
    public record ChartSpec(String id, String title, String unit, List<Part> parts, String error, boolean stackable,
            boolean stacked) {

        public ChartSpec {
            stackable = stackable || stacked;
        }

        /** A chart whose series do not add up. */
        public ChartSpec(String id, String title, String unit, List<Part> parts, String error) {
            this(id, title, unit, parts, error, false, false);
        }
    }

    /** A line of a chart: its name and one value per column (null where there is none). */
    public record Series(String label, Double[] values) {
    }

    /**
     * A chart as the browser gets it. queries are the PromQL that ran; note says when series were left out; stackable
     * and stacked: see {@link ChartSpec}.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Chart(String id, String title, String unit, List<Series> series, List<String> queries, String error,
            String note, boolean stackable, boolean stacked) {
    }

    /** Charts of one time range; columns are the times of the points. */
    public record Charts(String range, String step, List<String> columns, List<Chart> charts) {
    }

    /** Current CPU (cores) and memory (bytes) of a project's containers. */
    public record Usage(Double cpu, Double memory) {
    }

    /** Current usage per Compose project, or why it is unknown. */
    public record ProjectUsage(Map<String, Usage> projects, String error) {
    }

    /** A filesystem of the host now: sizes in bytes. */
    public record Filesystem(String mountpoint, String device, String fstype, Double size, Double avail) {
    }

    /** What the host looks like now: uptime in seconds and filesystems. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HostNow(Double uptime, List<Filesystem> filesystems, String error) {
    }

    /** Filesystems that are not disks. */
    static final String PSEUDO_FS = "tmpfs|overlay|squashfs|nsfs|ramfs|devtmpfs|autofs|fuse.lxcfs";
    /**
     * Interfaces left out of every network sum: loopback, and those that only pass on traffic of other interfaces,
     * which a sum would count again. Bridges (Docker's br-* and docker*, QNAP's br0, libvirt's virbr*, LXC/LXD's
     * lxcbr*, lxdbr*), bonds (their member NICs carry the same traffic), veths (the host's ends of containers) and
     * dummies. What is left are the physical NICs (eth*, en*, wlan*, ...).
     */
    static final String PSEUDO_NET = "lo|veth.*|br-.*|br[0-9]+|bond.*|docker.*|virbr.*|lxcbr.*|lxdbr.*|dummy.*";
    /**
     * The interfaces a container's network sum counts: a container on the host network (network_mode: host) sees all
     * the host's interfaces, and the bridges, bonds and veths among them would count the same traffic again.
     */
    static final String CONTAINER_NET = "interface!~" + PromQL.quote(PSEUDO_NET);

    private final PrometheusClient client;

    @Inject
    public PrometheusMetrics(PrometheusClient client) {
        this.client = client;
    }

    private static Map<String, Range> ranges(Range... all) {
        Map<String, Range> map = new LinkedHashMap<>();
        for (Range r : all) {
            map.put(r.name(), r);
        }
        return Collections.unmodifiableMap(map);
    }

    // ---- the standard queries ----

    /** CPU, memory and network of a Compose project's containers, per service. */
    public static List<ChartSpec> containerCharts(PrometheusDef p, String project, Duration w) {
        Map<String, String> labels = new LinkedHashMap<>(p.labels());
        labels.put(p.projectLabel(), project);
        String window = "[" + PromQL.duration(w) + "]";
        String byService = "sum by (" + p.serviceLabel() + ") ";
        String service = "{{" + p.serviceLabel() + "}}";
        return List.of(
                new ChartSpec("cpu", "CPU", "cores", List.of(new Part(byService
                        + "(rate(" + PromQL.selector("container_cpu_usage_seconds_total", labels) + window + "))",
                        service)), null, true, true),
                new ChartSpec("memory", "Memory", "bytes", List.of(new Part(byService
                        + "(" + PromQL.selector("container_memory_working_set_bytes", labels) + ")", service)), null,
                        true, true),
                new ChartSpec("network", "Network", "bytes/s", List.of(
                        new Part("sum(rate("
                                + PromQL.selector("container_network_receive_bytes_total", labels, CONTAINER_NET)
                                + window + "))", "received"),
                        new Part("sum(rate("
                                + PromQL.selector("container_network_transmit_bytes_total", labels, CONTAINER_NET)
                                + window + "))", "sent")), null, true, false));
    }

    /**
     * CPU and memory per project and the network of all containers of an instance, summed up. projects: the projects
     * the tenant sees, or null for all containers that belong to a Compose project, except those in excluded (the
     * hidden ones; only used when projects is null).
     */
    public static List<ChartSpec> instanceCharts(PrometheusDef p, Set<String> projects, Set<String> excluded,
            Duration w) {
        String matcher = projects != null ? p.projectLabel() + "=~" + PromQL.quote(PromQL.anyOf(projects))
                : excluded == null || excluded.isEmpty() ? p.projectLabel() + "!=\"\""
                        : p.projectLabel() + "!=\"\"," + p.projectLabel() + "!~"
                                + PromQL.quote(PromQL.anyOf(excluded));
        String window = "[" + PromQL.duration(w) + "]";
        String byProject = "sum by (" + p.projectLabel() + ") ";
        String project = "{{" + p.projectLabel() + "}}";
        return List.of(
                new ChartSpec("cpu", "CPU by project", "cores", List.of(new Part(byProject + "(rate("
                        + PromQL.selector("container_cpu_usage_seconds_total", p.labels(), matcher) + window + "))",
                        project)), null, true, true),
                new ChartSpec("memory", "Memory by project", "bytes", List.of(new Part(byProject + "("
                        + PromQL.selector("container_memory_working_set_bytes", p.labels(), matcher) + ")", project)),
                        null, true, true),
                new ChartSpec("network", "Network of all containers", "bytes/s", List.of(
                        new Part("sum(rate(" + PromQL.selector("container_network_receive_bytes_total", p.labels(),
                                matcher, CONTAINER_NET) + window + "))", "received"),
                        new Part("sum(rate(" + PromQL.selector("container_network_transmit_bytes_total", p.labels(),
                                matcher, CONTAINER_NET) + window + "))", "sent")), null, true, false));
    }

    /** CPU, memory, load and network of the Docker host (node-exporter). */
    public static List<ChartSpec> hostCharts(PrometheusDef p, Duration w) {
        Map<String, String> l = p.labels();
        String window = "[" + PromQL.duration(w) + "]";
        String net = "device!~" + PromQL.quote(PSEUDO_NET);
        return List.of(
                new ChartSpec("cpu", "CPU", "percent", List.of(new Part("100 * (1 - avg(rate("
                        + PromQL.selector("node_cpu_seconds_total", l, "mode=\"idle\"") + window + ")))", "used")),
                        null),
                new ChartSpec("memory", "Memory", "bytes", List.of(
                        new Part("sum(" + PromQL.selector("node_memory_MemTotal_bytes", l) + ") - sum("
                                + PromQL.selector("node_memory_MemAvailable_bytes", l) + ")", "used"),
                        new Part("sum(" + PromQL.selector("node_memory_MemTotal_bytes", l) + ")", "total")), null),
                new ChartSpec("load", "Load", "count", List.of(
                        new Part("sum(" + PromQL.selector("node_load1", l) + ")", "1 min"),
                        new Part("sum(" + PromQL.selector("node_load5", l) + ")", "5 min"),
                        new Part("sum(" + PromQL.selector("node_load15", l) + ")", "15 min"),
                        new Part("count(" + PromQL.selector("node_cpu_seconds_total", l, "mode=\"idle\"") + ")",
                                "cores")), null),
                new ChartSpec("network", "Network", "bytes/s", List.of(
                        new Part("sum(rate(" + PromQL.selector("node_network_receive_bytes_total", l, net) + window
                                + "))", "received"),
                        new Part("sum(rate(" + PromQL.selector("node_network_transmit_bytes_total", l, net) + window
                                + "))", "sent")), null, true, false));
    }

    /** A metric a project declared; $__rate_interval becomes the rate window. */
    public static ChartSpec customChart(CustomMetric m, Duration w) {
        String id = "custom-" + m.id();
        if (m.error() != null) {
            return new ChartSpec(id, m.title(), m.unit(), List.of(), m.error());
        }
        String query = m.query().replace(CustomMetrics.RATE_INTERVAL, PromQL.duration(w));
        return new ChartSpec(id, m.title(), m.unit(), List.of(new Part(query, m.legend())), null, m.stack(),
                m.stack());
    }

    // ---- running them ----

    /** Runs the charts' queries (all at once) over the range up to now. */
    public Charts charts(InstanceDef def, List<ChartSpec> specs, Range range, Instant now) {
        Instant start = now.minus(range.length());
        int steps = PrometheusClient.steps(start, now, range.step());
        Map<ChartSpec, List<CompletableFuture<Matrix>>> running = new LinkedHashMap<>();
        for (ChartSpec spec : specs) {
            running.put(spec, spec.error() != null ? List.of()
                    : spec.parts().stream()
                            .map(part -> client.queryRange(def, part.query(), start, now, range.step())).toList());
        }
        List<Chart> charts = new ArrayList<>();
        running.forEach((spec, futures) -> {
            if (spec.error() != null) {
                charts.add(new Chart(spec.id(), spec.title(), spec.unit(), List.of(), List.of(), spec.error(), null,
                        false, false));
                return;
            }
            List<Series> series = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            int dropped = 0;
            for (int i = 0; i < futures.size(); i++) {
                Part part = spec.parts().get(i);
                Matrix m = futures.get(i).join();
                if (m.error() != null) {
                    errors.add(m.error());
                    continue;
                }
                dropped += m.total() - m.series().size();
                for (TimeSeries s : m.series()) {
                    series.add(new Series(legend(part.legend(), s.labels(), spec.title()), s.values()));
                }
            }
            String error = errors.isEmpty() ? null : errors.getFirst();
            String note = dropped > 0 ? "The " + series.size() + " largest series are shown; " + dropped
                    + " more were left out." : null;
            charts.add(new Chart(spec.id(), spec.title(), spec.unit(), series,
                    spec.parts().stream().map(Part::query).toList(), error, note, spec.stackable(), spec.stacked()));
        });
        List<String> columns = new ArrayList<>(steps);
        for (int i = 0; i < steps; i++) {
            columns.add(start.plus(range.step().multipliedBy(i)).toString());
        }
        return new Charts(range.name(), range.step().toString(), columns, charts);
    }

    /** Current CPU and memory per Compose project of the instance, only for the given projects. */
    public ProjectUsage usage(InstanceDef def, Set<String> projects, Instant now) {
        PrometheusDef p = def.prometheus().orElseThrow();
        String[] any = { p.projectLabel() + "!=\"\"" };
        String by = "sum by (" + p.projectLabel() + ") ";
        var cpu = client.query(def,
                by + "(rate(" + PromQL.selector("container_cpu_usage_seconds_total", p.labels(), any) + "[2m]))", now);
        var memory = client.query(def, by + "(" + PromQL.selector("container_memory_working_set_bytes", p.labels(), any)
                + ")", now);
        Matrix c = cpu.join();
        Matrix m = memory.join();
        String error = c.error() != null ? c.error() : m.error();
        Map<String, Double> cpus = byLabel(c, p.projectLabel());
        Map<String, Double> memories = byLabel(m, p.projectLabel());
        Map<String, Usage> result = new TreeMap<>();
        for (String project : projects) {
            if (cpus.containsKey(project) || memories.containsKey(project)) {
                result.put(project, new Usage(cpus.get(project), memories.get(project)));
            }
        }
        return new ProjectUsage(result, error);
    }

    /** Uptime and filesystems of the host now. */
    public HostNow hostNow(InstanceDef def, Instant now) {
        Map<String, String> l = def.prometheus().orElseThrow().labels();
        String fs = "fstype!~" + PromQL.quote(PSEUDO_FS);
        var uptime = client.query(def, "max(" + PromQL.selector("node_time_seconds", l) + " - "
                + PromQL.selector("node_boot_time_seconds", l) + ")", now);
        var size = client.query(def, "max by (mountpoint, device, fstype) ("
                + PromQL.selector("node_filesystem_size_bytes", l, fs) + ")", now);
        var avail = client.query(def, "max by (mountpoint, device, fstype) ("
                + PromQL.selector("node_filesystem_avail_bytes", l, fs) + ")", now);
        Matrix u = uptime.join();
        Matrix s = size.join();
        Matrix a = avail.join();
        String error = u.error() != null ? u.error() : s.error() != null ? s.error() : a.error();
        Map<String, Double> avails = byLabel(a, "mountpoint");
        List<Filesystem> filesystems = s.series().stream()
                .map(x -> new Filesystem(x.labels().get("mountpoint"), x.labels().get("device"),
                        x.labels().get("fstype"), x.values()[0], avails.get(x.labels().get("mountpoint"))))
                .filter(f -> f.mountpoint() != null)
                .sorted(java.util.Comparator.comparing(Filesystem::mountpoint)).toList();
        Double up = u.series().isEmpty() ? null : u.series().getFirst().values()[0];
        return new HostNow(up, filesystems, error);
    }

    private static Map<String, Double> byLabel(Matrix m, String label) {
        return m.series().stream().filter(s -> s.labels().get(label) != null && s.values()[0] != null)
                .collect(Collectors.toMap(s -> s.labels().get(label), s -> s.values()[0], (x, y) -> x));
    }

    /**
     * The name of a series: the legend with {{label}} replaced by the series' label values, or (without legend) its
     * labels as name=value, or the chart's title when it has none.
     */
    static String legend(String legend, Map<String, String> labels, String title) {
        if (legend != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{\\{\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*}}")
                    .matcher(legend);
            StringBuilder out = new StringBuilder();
            while (m.find()) {
                m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(labels.getOrDefault(m.group(1), "")));
            }
            m.appendTail(out);
            String text = out.toString().strip();
            return text.isEmpty() ? "(none)" : text;
        }
        String text = labels.entrySet().stream().filter(e -> !e.getKey().equals("__name__"))
                .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(", "));
        return text.isEmpty() ? title : text;
    }
}
