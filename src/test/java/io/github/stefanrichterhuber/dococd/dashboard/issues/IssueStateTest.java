package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class IssueStateTest {

    @Test
    void theMarkerIsAHiddenCommentThatReadsBack() {
        IssueState state = IssueState.of("alpha/shop/logs", List.of("aa", "bb", "aa"), "2026-12-03T10:00:00Z");
        String body = state.replaceIn("Some text\n\n");
        assertTrue(body.startsWith("Some text\n\n<!-- doco-cd-dashboard:state {"), body);
        assertTrue(body.endsWith(" -->"), body);
        assertEquals(state, IssueState.parse(body).orElseThrow());
        assertEquals(List.of("aa", "bb"), state.seen());
    }

    @Test
    void aKeyCannotEndTheComment() {
        IssueState state = IssueState.of("x/--> <b>/logs", List.of(), "t");
        String marker = state.marker();
        assertEquals(1, marker.split("-->", -1).length - 1, marker);
        assertEquals("x/--> <b>/logs", IssueState.parse("a " + marker).orElseThrow().key());
    }

    @Test
    void theLastMarkerCountsAndIsTheOneReplaced() {
        String first = IssueState.of("a/b/logs", List.of("1"), "t1").marker();
        String second = IssueState.of("a/b/logs", List.of("2"), "t2").marker();
        String body = "quoted: " + first + "\n\ntext\n\n" + second + "\ntrailer";
        assertEquals(List.of("2"), IssueState.parse(body).orElseThrow().seen());
        String replaced = IssueState.of("a/b/logs", List.of("3"), "t3").replaceIn(body);
        assertTrue(replaced.startsWith("quoted: " + first), replaced);
        assertTrue(replaced.endsWith("\ntrailer"), replaced);
        assertEquals(List.of("3"), IssueState.parse(replaced).orElseThrow().seen());
    }

    @Test
    void brokenOrForeignMarkersDoNotCount() {
        assertTrue(IssueState.parse(null).isEmpty());
        assertTrue(IssueState.parse("no marker").isEmpty());
        assertTrue(IssueState.parse("<!-- doco-cd-dashboard:state {not json -->").isEmpty());
        assertTrue(IssueState.parse("<!-- doco-cd-dashboard:state {\"v\":1} -->").isEmpty(), "no key");
        assertTrue(IssueState.parse("<!-- doco-cd-dashboard:state {\"v\":1,\"key\":\"a/b/logs\"").isEmpty());
        assertFalse(IssueState.parse("<!-- doco-cd-dashboard:state {\"v\":2,\"key\":\"a/b/logs\",\"new\":1} -->")
                .isEmpty(), "unknown fields are fine");
    }

    @Test
    void onlyTheNewestFindingsAreKept() {
        IssueState state = IssueState.of("k", IntStream.range(0, 150).mapToObj(i -> "h" + i).toList(), "t");
        IssueState more = state.plus(IntStream.range(100, 260).mapToObj(i -> "h" + i).toList(), "t2");
        assertEquals(IssueState.MAX_SEEN, more.seen().size());
        assertEquals("h60", more.seen().getFirst());
        assertEquals("h259", more.seen().getLast());
        assertEquals("t2", more.at());
    }
}
