package io.github.stefanrichterhuber.dococd.dashboard.config;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conversions between Git clone URLs and the repository names doco-cd reports (e.g. github.com/acme/app). */
public final class RepoUrls {

    /** scp-like SSH syntax: git@github.com:acme/app.git */
    private static final Pattern SCP_LIKE = Pattern.compile("^(?:[^@/]+@)?([^:/]+):(?!//)(.+)$");

    private RepoUrls() {
    }

    /**
     * The name doco-cd uses for a repository: host and path, without scheme, credentials, port and ".git", in lower
     * case. https://github.com/Acme/App.git, git@github.com:acme/app and ssh://git@github.com:22/acme/app.git all
     * become github.com/acme/app. Names that already have that form stay as they are.
     */
    public static String normalize(String url) {
        if (url == null) {
            return "";
        }
        String s = url.trim();
        String host;
        String path;
        if (s.contains("://")) {
            URI uri = URI.create(s);
            host = uri.getHost() == null ? "" : uri.getHost();
            path = uri.getPath() == null ? "" : uri.getPath();
        } else {
            Matcher m = SCP_LIKE.matcher(s);
            if (m.matches()) {
                host = m.group(1);
                path = m.group(2);
            } else {
                int slash = s.indexOf('/');
                host = slash < 0 ? s : s.substring(0, slash);
                path = slash < 0 ? "" : s.substring(slash);
            }
        }
        path = path.replaceAll("^/+", "").replaceAll("/+$", "");
        if (path.endsWith(".git")) {
            path = path.substring(0, path.length() - 4);
        }
        String name = path.isEmpty() ? host : host + "/" + path;
        return name.toLowerCase(Locale.ROOT);
    }

    /** The host of a clone URL (HTTPS, ssh:// or scp-like), without user and port. */
    public static String host(String url) {
        String name = normalize(url);
        int slash = name.indexOf('/');
        return slash < 0 ? name : name.substring(0, slash);
    }

    /** The repository's path on its host, without ".git": acme/app for git@github.com:acme/app.git. */
    public static String path(String url) {
        String name = normalize(url);
        int slash = name.indexOf('/');
        return slash < 0 ? "" : name.substring(slash + 1);
    }

    /** Whether the URL uses SSH (scp-like or ssh://), which the dashboard does not probe. */
    public static boolean isSsh(String url) {
        String s = url.trim();
        if (s.startsWith("ssh://") || s.startsWith("git+ssh://")) {
            return true;
        }
        return !s.contains("://") && SCP_LIKE.matcher(s).matches();
    }

    public static boolean isHttps(String url) {
        return url.trim().regionMatches(true, 0, "https://", 0, 8);
    }

    public static boolean isHttp(String url) {
        return isHttps(url) || url.trim().regionMatches(true, 0, "http://", 0, 7);
    }

    /** The URL without user info, so credentials never reach logs, health output or the browser. */
    public static String redact(String url) {
        if (url == null) {
            return null;
        }
        return url.replaceAll("(?i)^([a-z][a-z0-9+.-]*://)[^@/]+@", "$1");
    }
}
