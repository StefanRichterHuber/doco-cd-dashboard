package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;

/**
 * Links to the host names of Traefik HTTP routers (traefik.http.routers.&lt;name&gt;.rule): Host(`a`), Host(`a`, `b`),
 * alternatives with ||, and a PathPrefix or Path combined with &&. HostRegexp and TCP routers are not linked. A router
 * with TLS (tls, tls.* or an entry point like https/websecure) links with https; when a host has an http and an https
 * router (the usual redirect pair), only the https link is shown.
 */
@Singleton
@Priority(100)
public class TraefikLinks implements AnnotationProvider {

    static final String ROUTERS = "traefik.http.routers.";
    private static final Pattern RULE = Pattern.compile(Pattern.quote(ROUTERS) + "([^.]+)\\.rule");
    private static final Pattern HOST = Pattern.compile("\\bHost\\(([^)]*)\\)");
    private static final Pattern PATH = Pattern.compile("\\b(?:PathPrefix|Path)\\(\\s*[`\"]([^`\"]*)[`\"]\\s*\\)");
    private static final Pattern ARGUMENT = Pattern.compile("[`\"]([^`\"]+)[`\"]");
    private static final Pattern HOST_NAME = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?");
    private static final Pattern SAFE_PATH = Pattern.compile("/[A-Za-z0-9._~/-]*");

    @Override
    public String id() {
        return "traefik";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        if (!enabled(s)) {
            return List.of();
        }
        Map<String, Link> byTarget = new LinkedHashMap<>();
        Map<String, Boolean> secure = new LinkedHashMap<>();
        for (String key : new TreeSet<>(s.labels().keySet())) {
            Matcher m = RULE.matcher(key);
            if (!m.matches()) {
                continue;
            }
            String router = m.group(1);
            String rule = s.label(key);
            String path = rule.contains("||") ? "" : path(rule);
            boolean https = https(s, router);
            for (String host : hosts(rule)) {
                String target = host.toLowerCase(Locale.ROOT) + path;
                if (byTarget.containsKey(target) && (secure.get(target) || !https)) {
                    continue;
                }
                String url = (https ? "https://" : "http://") + host + (path.isEmpty() ? "/" : path);
                byTarget.put(target, new Link(Scope.CONTAINER, List.of(key), true, "globe", host + path, url,
                        "Traefik router " + router));
                secure.put(target, https);
            }
        }
        return new ArrayList<>(byTarget.values());
    }

    static boolean enabled(AnnotationSource s) {
        return !"false".equalsIgnoreCase(String.valueOf(s.label("traefik.enable")).strip());
    }

    /** Host names of the Host(...) matchers of a rule. */
    static List<String> hosts(String rule) {
        List<String> hosts = new ArrayList<>();
        Matcher m = HOST.matcher(rule);
        while (m.find()) {
            Matcher a = ARGUMENT.matcher(m.group(1));
            while (a.find()) {
                String host = a.group(1).strip();
                if (HOST_NAME.matcher(host).matches() && !hosts.contains(host)) {
                    hosts.add(host);
                }
            }
        }
        return hosts;
    }

    /** The path of the first PathPrefix or Path matcher, if it is a plain path; else "". */
    static String path(String rule) {
        Matcher m = PATH.matcher(rule);
        if (m.find()) {
            String path = m.group(1).strip();
            if (SAFE_PATH.matcher(path).matches() && !"/".equals(path)) {
                return path;
            }
        }
        return "";
    }

    static boolean https(AnnotationSource s, String router) {
        String prefix = ROUTERS + router + ".";
        if ("true".equalsIgnoreCase(String.valueOf(s.label(prefix + "tls")).strip())) {
            return true;
        }
        if (s.labels().keySet().stream().anyMatch(k -> k.startsWith(prefix + "tls."))) {
            return true;
        }
        String entryPoints = s.label(prefix + "entrypoints");
        if (entryPoints != null) {
            for (String e : entryPoints.split(",")) {
                String name = e.strip().toLowerCase(Locale.ROOT);
                if (name.contains("https") || name.contains("secure") || "443".equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
