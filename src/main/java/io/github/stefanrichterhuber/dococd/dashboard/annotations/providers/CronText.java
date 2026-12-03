package io.github.stefanrichterhuber.dococd.dashboard.annotations.providers;

import java.util.Locale;
import java.util.Map;

import com.cronutils.descriptor.CronDescriptor;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.parser.CronParser;

/**
 * A cron expression in words: "daily at 03:00", "Fridays at 18:00", "monthly on day 1 at 01:00", the @-shortcuts
 * (@daily, @every 5m ...), and cron-utils' description for everything else ("every 6 hours at minute 0"). Null when
 * the expression cannot be read.
 */
final class CronText {

    private static final CronParser UNIX = new CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX));
    private static final CronParser WITH_SECONDS = new CronParser(
            CronDefinitionBuilder.instanceDefinitionFor(CronType.SPRING53));
    private static final CronDescriptor DESCRIPTOR = CronDescriptor.instance(Locale.UK);

    private static final Map<String, String> SHORTCUTS = Map.of(
            "@yearly", "yearly on 1 January at 00:00", "@annually", "yearly on 1 January at 00:00",
            "@monthly", "monthly on day 1 at 00:00", "@weekly", "Sundays at 00:00", "@daily", "daily at 00:00",
            "@midnight", "daily at 00:00", "@hourly", "hourly at minute 0");
    private static final String[] DAYS = { "Sundays", "Mondays", "Tuesdays", "Wednesdays", "Thursdays", "Fridays",
            "Saturdays", "Sundays" };
    private static final Map<String, Integer> DAY_NAMES = Map.of("sun", 0, "mon", 1, "tue", 2, "wed", 3, "thu", 4,
            "fri", 5, "sat", 6);

    private CronText() {
    }

    static String describe(String expression) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        String cron = expression.strip().replaceAll("\\s+", " ");
        if (cron.startsWith("@")) {
            String lower = cron.toLowerCase(Locale.ROOT);
            if (lower.startsWith("@every ")) {
                return "every " + cron.substring(7).strip();
            }
            return SHORTCUTS.get(lower);
        }
        String[] f = cron.split(" ");
        if (f.length == 5) {
            String simple = simple(f);
            if (simple != null) {
                return simple;
            }
        }
        try {
            return DESCRIPTOR.describe((f.length == 6 ? WITH_SECONDS : UNIX).parse(cron));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Daily, weekly (one weekday) and monthly (one day) runs at a fixed time; null for anything else. */
    private static String simple(String[] f) {
        if (!f[0].matches("\\d{1,2}") || !f[1].matches("\\d{1,2}") || !"*".equals(f[3])) {
            return null;
        }
        int minute = Integer.parseInt(f[0]);
        int hour = Integer.parseInt(f[1]);
        if (minute > 59 || hour > 23) {
            return null;
        }
        String at = "at " + String.format("%02d:%02d", hour, minute);
        if ("*".equals(f[2]) && "*".equals(f[4])) {
            return "daily " + at;
        }
        if ("*".equals(f[2])) {
            Integer day = f[4].matches("[0-7]") ? Integer.valueOf(f[4]) : DAY_NAMES.get(f[4].toLowerCase(Locale.ROOT));
            return day == null ? null : DAYS[day] + " " + at;
        }
        if ("*".equals(f[4]) && f[2].matches("\\d{1,2}") && Integer.parseInt(f[2]) >= 1
                && Integer.parseInt(f[2]) <= 31) {
            return "monthly on day " + Integer.parseInt(f[2]) + " " + at;
        }
        return null;
    }
}
