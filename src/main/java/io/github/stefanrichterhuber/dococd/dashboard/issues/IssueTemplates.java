package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.config.DashboardConfig;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.quarkus.qute.Engine;
import io.quarkus.qute.Template;
import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigurationException;

/**
 * The issue templates: Qute files with the fragments title and body (required), labels, assignees (comma or line
 * separated) and comment (the follow-up with new findings; the built-in one when missing). Loaded and tried with
 * sample data at startup, so a broken template stops the dashboard instead of failing when an alert comes in.
 */
@Startup
@Singleton
public class IssueTemplates {

    public static final String DEFAULT = "default";
    static final int MAX_TITLE = 200;
    private static final String BUILT_IN = "issue-templates/default.md";
    private static final Pattern TYPE = Pattern.compile("logs|alert(:.+)?");

    /** A rendered issue; comment is the follow-up text with the model's findings. */
    public record Rendered(String title, String body, List<String> labels, List<String> assignees, String comment) {
    }

    private final Map<String, Template> templates = new TreeMap<>();
    private final Map<String, String> byType;
    private final Template builtIn;

    @Inject
    public IssueTemplates(Engine engine, DashboardConfig config, Registry registry) {
        this(engine, config.issues().templates(), config.issues().byType(), registry.repositories());
    }

    IssueTemplates(Engine engine, Map<String, Path> files, Map<String, String> byType, Iterable<RepoDef> repos) {
        List<String> problems = new ArrayList<>();
        this.builtIn = engine.parse(builtInText(), null, "issue-template:" + DEFAULT);
        templates.put(DEFAULT, builtIn);
        new TreeMap<>(files).forEach((name, file) -> {
            String where = "dashboard.issues.templates." + name;
            try {
                templates.put(name, engine.parse(Files.readString(file), null, "issue-template:" + name));
            } catch (IOException e) {
                problems.add(where + ": cannot read " + file);
            } catch (RuntimeException e) {
                problems.add(where + " (" + file + "): " + e.getMessage());
            }
        });
        this.byType = Map.copyOf(byType);
        check(byType, "dashboard.issues.by-type", problems);
        for (RepoDef repo : repos) {
            repo.issues().ifPresent(i -> check(i.byType(), "dashboard.repositories." + repo.id() + ".issues.by-type",
                    problems));
        }
        templates.forEach((name, template) -> {
            for (String fragment : List.of("title", "body")) {
                if (template.getFragment(fragment) == null) {
                    problems.add("issue template " + name + " has no fragment " + fragment
                            + " ({#fragment id=" + fragment + "}...{/fragment})");
                }
            }
            if (problems.isEmpty()) {
                for (String type : typesOf(name, repos)) {
                    try {
                        render(name, IssueModel.sample(type));
                    } catch (RuntimeException e) {
                        problems.add("issue template " + name + " fails for an issue of type " + type
                                + (type.equals("logs") ? " (alert is not set)" : "") + ": " + e.getMessage());
                    }
                }
            }
        });
        if (!problems.isEmpty()) {
            throw new ConfigurationException("Invalid issue templates:\n - " + String.join("\n - ", problems));
        }
    }

    /**
     * The issue types a template is tried with at startup: those it is chosen for (default: all types that are not
     * mapped elsewhere, so both); alert for one that is only picked by hand.
     */
    private java.util.Set<String> typesOf(String name, Iterable<RepoDef> repos) {
        java.util.Set<String> types = new java.util.TreeSet<>();
        List<Map<String, String>> maps = new ArrayList<>(List.of(byType));
        repos.forEach(r -> r.issues().ifPresent(i -> maps.add(i.byType())));
        for (Map<String, String> m : maps) {
            m.forEach((type, template) -> {
                if (template.equals(name)) {
                    types.add(type.startsWith("alert") ? "alert" : type);
                }
            });
        }
        if (DEFAULT.equals(name)) {
            types.addAll(List.of("alert", "logs"));
        }
        if (types.isEmpty()) {
            types.add("alert");
        }
        return types;
    }

    private void check(Map<String, String> types, String where, List<String> problems) {
        types.forEach((type, name) -> {
            if (!TYPE.matcher(type).matches()) {
                problems.add(where + ": unknown issue type '" + type + "' (logs, alert or alert:<alert name>)");
            }
            if (!templates.containsKey(name)) {
                problems.add(where + "." + type + ": unknown template '" + name + "'; one of " + templates.keySet());
            }
        });
    }

    private static String builtInText() {
        try (InputStream in = IssueTemplates.class.getClassLoader().getResourceAsStream(BUILT_IN)) {
            if (in == null) {
                throw new IllegalStateException(BUILT_IN + " is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public List<String> names() {
        return List.copyOf(templates.keySet());
    }

    public boolean exists(String name) {
        return templates.containsKey(name);
    }

    /**
     * The template for an issue type (logs, or alert with the alert's name): the repository's by-type before the
     * dashboard's, alert:&lt;name&gt; before alert, default last.
     */
    public String choose(String type, String alertName, Optional<RepoDef> repo) {
        List<String> keys = alertName == null ? List.of(type) : List.of(type + ":" + alertName, type);
        Map<String, String> repoTypes = repo.flatMap(RepoDef::issues).map(i -> i.byType()).orElse(Map.of());
        for (String key : keys) {
            if (repoTypes.containsKey(key)) {
                return repoTypes.get(key);
            }
            if (byType.containsKey(key)) {
                return byType.get(key);
            }
        }
        return DEFAULT;
    }

    /** Renders the template's fragments; the comment from the built-in template when the template has none. */
    public Rendered render(String name, IssueModel model) {
        Template t = templates.get(name);
        if (t == null) {
            throw new IllegalArgumentException("unknown issue template " + name);
        }
        Map<String, Object> data = model.data();
        Template.Fragment comment = t.getFragment("comment") != null ? t.getFragment("comment")
                : builtIn.getFragment("comment");
        return new Rendered(title(fragment(t, "title", data)), tidy(fragment(t, "body", data)),
                list(fragment(t, "labels", data)), list(fragment(t, "assignees", data)),
                tidy(comment.instance().data(data).render()));
    }

    private static String fragment(Template t, String id, Map<String, Object> data) {
        Template.Fragment f = t.getFragment(id);
        return f == null ? "" : f.instance().data(data).render();
    }

    /** The first non-empty line, at most {@link #MAX_TITLE} characters. */
    public static String title(String text) {
        String line = Arrays.stream(text.split("\\R")).map(String::strip).filter(s -> !s.isEmpty()).findFirst()
                .orElse("");
        return line.length() <= MAX_TITLE ? line : line.substring(0, MAX_TITLE - 1) + "…";
    }

    /** Names separated by commas or lines, without blanks and duplicates. */
    static List<String> list(String text) {
        return Arrays.stream(text.split("[,\\r\\n]+")).map(String::strip).filter(s -> !s.isEmpty()).distinct()
                .toList();
    }

    /** Without the blank lines templates leave at start and end, and at most one empty line in a row. */
    static String tidy(String text) {
        return text.replaceAll("(?m)[ \\t]+$", "").replaceAll("\\n{3,}", "\n\n").strip();
    }

    private static final Pattern FENCE = Pattern.compile("(?m)^ {0,3}(`{3,}|~{3,})");

    /**
     * The body cut to max characters (with a note), closing a code block the cut left open, so the marker after it
     * stays a hidden comment.
     */
    public static String cap(String body, int max) {
        if (body.length() <= max) {
            return body;
        }
        String note = "\n\n_The text was cut: it was longer than the Git host allows._";
        String cut = body.substring(0, Math.max(0, max - note.length() - 40));
        String open = null;
        Matcher m = FENCE.matcher(cut);
        while (m.find()) {
            String fence = m.group(1);
            if (open == null) {
                open = fence;
            } else if (fence.charAt(0) == open.charAt(0) && fence.length() >= open.length()) {
                open = null;
            }
        }
        return cut + (open == null ? "" : "\n" + open) + note;
    }
}
