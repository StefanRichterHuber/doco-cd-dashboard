package io.github.stefanrichterhuber.dococd.dashboard.issues;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class MarkdownTest {

    @Test
    void aCodeBlockFenceIsLongerThanAnyBacktickRunInside() {
        assertEquals("```text\nplain\n```", MarkdownExtensions.codeBlock("plain\n"));
        assertEquals("`````text\nsee ```` here\n`````", MarkdownExtensions.codeBlock("see ```` here"));
    }

    @Test
    void textFromOutsideCannotFormatLinkOrMention() {
        String md = MarkdownExtensions.md("**hi** [x](http://e) <img> @admin fixes #12\nnext");
        assertEquals("\\*\\*hi\\*\\* \\[x\\]\\(http://e\\) \\<img\\> @​admin fixes #​12 next", md);
        assertEquals("\\- item", MarkdownExtensions.md("- item"));
        assertEquals("\\# title", MarkdownExtensions.md("# title"));
        assertEquals("\\1. one", MarkdownExtensions.md("1. one"));
    }

    @Test
    void titlesAreOneShortLineAndListsAreSplit() {
        assertEquals("first", IssueTemplates.title("\n  \n first \nsecond"));
        assertEquals(IssueTemplates.MAX_TITLE, IssueTemplates.title("x".repeat(500)).length());
        assertEquals(List.of("bug", "ai-fix"), IssueTemplates.list(" bug, ai-fix\n,bug\n"));
        assertEquals("a\n\nb", IssueTemplates.tidy("\n\na  \n\n\n\nb\n\n"));
        assertEquals("…", MarkdownExtensions.truncate("abc", 1));
    }

    @Test
    void aCutBodyClosesItsCodeBlock() {
        String body = "intro\n\n````text\n" + "line\n".repeat(1000) + "````\n";
        String cut = IssueTemplates.cap(body, 500);
        assertTrue(cut.length() <= 500, cut.length() + "");
        assertTrue(cut.contains("\n````\n\n_The text was cut"), cut);
        assertEquals("short", IssueTemplates.cap("short", 500));
    }
}
