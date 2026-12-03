package io.github.stefanrichterhuber.dococd.dashboard.reactions;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReactionTest {

    @Test
    void onlyReactionsThatKeepThingsRunningAreAllowed() {
        Reaction.Parsed p = Reaction.parse(" issue:bot-fix , RESTART, recreate, job:cleanup, issue, restart,, deploy, "
                + "stop, delete, job:, job, issue:, restart:now");
        assertEquals(List.of(new Reaction("issue", "bot-fix"), new Reaction("restart", null),
                new Reaction("recreate", null), new Reaction("job", "cleanup"), new Reaction("issue", null)),
                p.reactions());
        assertEquals(List.of("deploy", "stop", "delete", "job:", "job", "issue:", "restart:now"), p.rejected());
        assertEquals("issue:bot-fix", p.reactions().getFirst().toString());
    }
}
