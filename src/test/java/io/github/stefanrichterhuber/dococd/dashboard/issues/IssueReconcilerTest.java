package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueReconciler.Decision;
import io.github.stefanrichterhuber.dococd.dashboard.issues.IssueReconciler.Existing;

class IssueReconcilerTest {

    static final String KEY = "alpha/shop/alert:LogCrash";
    static final Finding OLD = Finding.error("app", "old error", 1, "t");
    static final Finding NEW = Finding.error("app", "new error", 1, "t");

    static Issue issue(long number, boolean open, String body) {
        return new Issue(number, "t", open, body, "u/" + number, "bot", "c", "u");
    }

    static Optional<Existing> existing(boolean open) {
        IssueState state = IssueState.of(KEY, List.of(OLD.hash()), "t");
        return Optional.of(new Existing(issue(1, open, state.replaceIn("body")), state));
    }

    @Test
    void followsTheRules() {
        assertEquals(Decision.CREATE, IssueReconciler.decide(Optional.empty(), List.of(OLD)));
        assertEquals(Decision.NOTHING, IssueReconciler.decide(Optional.empty(), List.of()));
        assertEquals(Decision.NOTHING, IssueReconciler.decide(existing(true), List.of(OLD)));
        assertEquals(Decision.COMMENT, IssueReconciler.decide(existing(true), List.of(OLD, NEW)));
        assertEquals(Decision.NOTHING, IssueReconciler.decide(existing(false), List.of(OLD)),
                "closing accepts the findings");
        assertEquals(Decision.REOPEN, IssueReconciler.decide(existing(false), List.of(OLD, NEW)));
        assertEquals(List.of(NEW), IssueReconciler.fresh(existing(true).get(), List.of(OLD, NEW)));
    }

    @Test
    void openBeatsClosedAndNewerBeatsOlder() {
        String mine = IssueState.of(KEY, List.of(), "t").marker();
        List<Issue> issues = List.of(issue(1, true, mine), issue(4, false, mine), issue(3, true, mine),
                issue(9, true, IssueState.of("alpha/shop/logs", List.of(), "t").marker()),
                issue(10, true, "no marker"), issue(11, true, "<!-- doco-cd-dashboard:state broken -->"));
        assertEquals(3, IssueReconciler.pickExisting(issues, KEY).orElseThrow().issue().number());
        assertEquals(4, IssueReconciler.pickExisting(List.of(issues.get(1), issue(2, false, mine)), KEY)
                .orElseThrow().issue().number());
        assertTrue(IssueReconciler.pickExisting(issues.subList(3, 6), KEY).isEmpty());
    }
}
