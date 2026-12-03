package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.quarkus.qute.TemplateExtension;

/**
 * Template helpers for text from outside (log lines, alert texts), which must not turn into Markdown, mentions or
 * HTML in the issue: {text.codeBlock}, {text.md}, {text.truncate(200)}.
 */
@TemplateExtension
public final class MarkdownExtensions {

    private static final Pattern BACKTICKS = Pattern.compile("`+");
    /** Characters that format, link or open HTML anywhere in a line. */
    private static final Pattern SPECIAL = Pattern.compile("([\\\\`*_{}\\[\\]()<>|~])");
    /** Mentions (@user) and references (#12, !3): a zero-width space keeps the hosts from linking them. */
    private static final Pattern REFERENCE = Pattern.compile("([@#!])(?=\\w)");
    /** Characters that only format at the start of a line: headings, lists, quotes. */
    private static final Pattern LEADING = Pattern.compile("^(\\s*)([-+#>=]|\\d+[.)])");

    private MarkdownExtensions() {
    }

    /** The text in a fenced code block whose fence is longer than any backtick run inside it. */
    static String codeBlock(String text) {
        int longest = 0;
        Matcher m = BACKTICKS.matcher(text);
        while (m.find()) {
            longest = Math.max(longest, m.group().length());
        }
        String fence = "`".repeat(Math.max(3, longest + 1));
        return fence + "text\n" + text.stripTrailing() + "\n" + fence;
    }

    /**
     * The text with Markdown characters escaped, on one line: no formatting, links, HTML, mentions (@user) or
     * references (#12) take effect.
     */
    static String md(String text) {
        String flat = text.replaceAll("[\\r\\n]+", " ");
        String escaped = SPECIAL.matcher(flat).replaceAll("\\\\$1");
        escaped = REFERENCE.matcher(escaped).replaceAll("$1\u200B");
        return LEADING.matcher(escaped).replaceFirst("$1\\\\$2");
    }

    /** At most max characters; a cut text ends with "…". */
    static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, Math.max(0, max - 1)) + "…";
    }
}
