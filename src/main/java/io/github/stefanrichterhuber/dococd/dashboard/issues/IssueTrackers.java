package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import tools.jackson.databind.ObjectMapper;

import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.IssuesDef;
import io.github.stefanrichterhuber.dococd.dashboard.config.Registry.RepoDef;
import io.github.stefanrichterhuber.dococd.dashboard.support.HttpClients;

/** The issue tracker of each repository with issues configured, and the login of its token (asked once). */
@Singleton
public class IssueTrackers {

    static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final ObjectMapper json;
    private final HttpClient http = HttpClients.create(TIMEOUT, false, Optional.empty(), Optional.empty());
    private final Map<String, IssueTracker> trackers = new ConcurrentHashMap<>();
    private final Map<String, String> logins = new ConcurrentHashMap<>();

    @Inject
    public IssueTrackers(ObjectMapper json) {
        this.json = json;
    }

    /** The repository's tracker; empty when the repository has no issues configured. */
    public Optional<IssueTracker> of(RepoDef repo) {
        return repo.issues().map(def -> trackers.computeIfAbsent(repo.id(), id -> create(def)));
    }

    private IssueTracker create(IssuesDef def) {
        return switch (def.host()) {
            case GITEA -> new GiteaTracker(def, json, http, TIMEOUT);
            case GITHUB -> new GitHubTracker(def, json, http, TIMEOUT);
            case GITLAB -> new GitLabTracker(def, json, http, TIMEOUT);
        };
    }

    /** The login of the repository's issue token; asked once, a failure is asked again next time. */
    public String login(RepoDef repo, IssueTracker tracker) {
        String login = logins.get(repo.id());
        if (login == null) {
            login = tracker.login();
            logins.put(repo.id(), login);
        }
        return login;
    }
}
