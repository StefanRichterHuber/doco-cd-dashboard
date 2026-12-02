package io.github.stefanrichterhuber.dococd.dashboard.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RepoUrlsTest {

    @Test
    void normalizesCloneUrlsToDocoCdNames() {
        assertEquals("github.com/acme/app", RepoUrls.normalize("https://github.com/Acme/App.git"));
        assertEquals("github.com/acme/app", RepoUrls.normalize("https://token@github.com/acme/app"));
        assertEquals("github.com/acme/app", RepoUrls.normalize("git@github.com:acme/app.git"));
        assertEquals("github.com/acme/app", RepoUrls.normalize("ssh://git@github.com:22/acme/app.git"));
        assertEquals("gitea.example.com/team/sub/app", RepoUrls.normalize("https://gitea.example.com:3000/team/sub/app/"));
        assertEquals("github.com/acme/app", RepoUrls.normalize("github.com/acme/app"));
        assertEquals("github.com/octocat/hello-world", RepoUrls.normalize("github.com/octocat/Hello-World"));
    }

    @Test
    void recognizesSsh() {
        assertTrue(RepoUrls.isSsh("git@github.com:acme/app.git"));
        assertTrue(RepoUrls.isSsh("ssh://git@github.com/acme/app.git"));
        assertFalse(RepoUrls.isSsh("https://github.com/acme/app.git"));
        assertFalse(RepoUrls.isSsh("github.com/acme/app"));
    }

    @Test
    void redactsCredentials() {
        assertEquals("https://github.com/acme/app.git", RepoUrls.redact("https://user:secret@github.com/acme/app.git"));
        assertEquals("https://github.com/acme/app.git", RepoUrls.redact("https://github.com/acme/app.git"));
    }
}
