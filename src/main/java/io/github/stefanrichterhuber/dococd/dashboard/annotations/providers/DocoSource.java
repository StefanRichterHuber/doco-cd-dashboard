package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;

import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Link;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.Annotation.Scope;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationProvider;
import io.github.stefanrichterhuber.dococd.dashboard.annotations.AnnotationSource;
import io.github.stefanrichterhuber.dococd.dashboard.config.RepoUrls;

/**
 * The repository a project was deployed from (cd.doco.source.url, set by doco-cd) as a link to its web page, and the
 * deployed commit (cd.doco.deployment.target.sha) as a link to &lt;repository&gt;/commit/&lt;sha&gt; (GitHub,
 * Gitea, Forgejo; GitLab redirects). Both for the whole project.
 */
@Singleton
@Priority(80)
public class DocoSource implements AnnotationProvider {

    static final String URL = "cd.doco.source.url";
    static final String NAME = "cd.doco.source.name";
    static final String SHA = "cd.doco.deployment.target.sha";
    private static final Pattern COMMIT = Pattern.compile("[0-9a-fA-F]{7,64}");

    @Override
    public String id() {
        return "doco-source";
    }

    @Override
    public List<Annotation> annotate(AnnotationSource s) {
        String web = webUrl(s.label(URL));
        if (web == null) {
            return List.of();
        }
        List<Annotation> result = new ArrayList<>();
        String name = s.label(NAME);
        String text = name != null && !name.isBlank() ? name.strip() : web.replaceFirst("^https?://", "");
        result.add(new Link(Scope.PROJECT, List.of(URL), false, "code-branch", text, web, "Repository " + web));
        String sha = s.label(SHA);
        if (sha != null && COMMIT.matcher(sha.strip()).matches()) {
            String commit = sha.strip().toLowerCase();
            result.add(new Link(Scope.PROJECT, List.of(SHA), false, "code-commit", commit.substring(0, 8),
                    web + "/commit/" + commit, "Deployed commit " + commit));
        }
        return result;
    }

    /**
     * The web page of a clone URL: https://host/owner/repo.git and http(s) URLs with credentials or a port keep their
     * scheme, host and port (without credentials and .git); SSH URLs (git@host:owner/repo.git, ssh://...) become
     * https://host/owner/repo. Null for anything else.
     */
    static String webUrl(String cloneUrl) {
        if (cloneUrl == null || cloneUrl.isBlank()) {
            return null;
        }
        String url = cloneUrl.strip();
        try {
            if (RepoUrls.isSsh(url)) {
                String name = RepoUrls.normalize(url);
                return name.contains("/") ? "https://" + name : null;
            }
            if (!RepoUrls.isHttp(url)) {
                return null;
            }
            URI uri = URI.create(url);
            String path = uri.getPath() == null ? "" : uri.getPath().replaceAll("/+$", "");
            if (path.endsWith(".git")) {
                path = path.substring(0, path.length() - 4);
            }
            if (path.isEmpty() || uri.getHost() == null) {
                return null;
            }
            return new URI(uri.getScheme().toLowerCase(), null, uri.getHost(), uri.getPort(), path, null, null)
                    .toASCIIString();
        } catch (IllegalArgumentException | java.net.URISyntaxException e) {
            return null;
        }
    }
}
