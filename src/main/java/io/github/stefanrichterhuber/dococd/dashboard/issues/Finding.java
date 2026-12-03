package io.github.stefanrichterhuber.dococd.dashboard.issues;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

import io.quarkus.qute.TemplateData;

/**
 * Something an issue reports: an error message (by its signature, so the same error with other numbers counts once)
 * or an alert that started firing. hash identifies it in the issue's state marker.
 *
 * @param kind     error or alert
 * @param text     the signature (errors) or the alert's name and summary
 * @param example  an original line (errors) or the alert's summary
 * @param count    how often the error occurred in the window (1 for alerts)
 * @param lastSeen time of the newest occurrence (errors) or since when the alert fires
 */
@TemplateData
public record Finding(String hash, String kind, String service, String text, String example, long count,
        String lastSeen) {

    private static final Pattern UUID = Pattern
            .compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern HEX = Pattern.compile("(?i)\\b(?:0x)?[0-9a-f]{6,}\\b");
    private static final Pattern QUOTED = Pattern.compile("\"[^\"]*\"|'[^']*'|`[^`]*`");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,:]\\d+)*");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final int MAX_SIGNATURE = 300;

    /**
     * The message with what changes between occurrences of the same error collapsed: quoted values, UUIDs, hex
     * strings of at least 6 characters with digits and letters (ids, hashes, addresses), and numbers (times, ports,
     * counts, durations).
     */
    public static String signature(String message) {
        String s = message == null ? "" : message.strip();
        s = QUOTED.matcher(s).replaceAll("<str>");
        s = UUID.matcher(s).replaceAll("<id>");
        // only with a digit and a letter: words such as "facade" stay, plain numbers become <n> below
        s = HEX.matcher(s).replaceAll(m -> m.group().matches("(?i)(0x)?.*\\d.*") && m.group().matches("(?i)(0x)?.*[a-f].*")
                ? "<hex>" : m.group());
        s = NUMBER.matcher(s).replaceAll("<n>");
        s = SPACE.matcher(s).replaceAll(" ");
        return s.length() > MAX_SIGNATURE ? s.substring(0, MAX_SIGNATURE) : s;
    }

    /** An error of a service, identified by its signature. */
    public static Finding error(String service, String message, long count, String lastSeen) {
        String signature = signature(message);
        return new Finding(hash("error\n" + nullToEmpty(service) + "\n" + signature), "error", service, signature,
                message, count, lastSeen);
    }

    /**
     * An alert of a project (and service) that started firing at activeAt: a new start (after it resolved) is a new
     * finding, the same firing reported again is not. Other labels do not count: Alertmanager may add some
     * (external labels) that the Prometheus API leaves out.
     */
    public static Finding alert(String name, String project, String service, String summary, String activeAt) {
        String key = "alert\n" + name + "\n" + nullToEmpty(project) + "\n" + nullToEmpty(service) + "\n"
                + seconds(activeAt);
        return new Finding(hash(key), "alert", service, name + (summary == null ? "" : ": " + summary), summary, 1,
                activeAt);
    }

    /** The time to the second: Prometheus and Alertmanager may write fractions differently. */
    private static String seconds(String time) {
        try {
            return time == null ? "" : java.time.OffsetDateTime.parse(time).toInstant()
                    .truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString();
        } catch (java.time.format.DateTimeParseException e) {
            return time;
        }
    }

    static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
