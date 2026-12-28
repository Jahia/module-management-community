package org.jahia.support.modulemanagement.schedule;

import org.apache.commons.lang3.StringUtils;
import org.quartz.CronExpression;

import java.text.ParseException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A valid Quartz cron expression for the scheduled updates, in the time zone of the server.
 */
public final class UpdateSchedule {

    private static final String INVALID = "This is not a valid cron expression";
    /** The characters of a cron expression: the value goes to a configuration file, where a line break adds a setting. */
    private static final Pattern CRON_CHARACTERS = Pattern.compile("[0-9A-Za-z*?/,#\\- ]{1,200}");

    private final String cron;
    private final CronExpression expression;

    private UpdateSchedule(String cron, CronExpression expression) {
        this.cron = cron;
        this.expression = expression;
    }

    /**
     * @throws IllegalArgumentException when the expression is not valid, or gives no date to come; its message says why
     */
    public static UpdateSchedule parse(String cron) {
        String text = StringUtils.defaultString(cron);
        if (StringUtils.isBlank(text) || !CRON_CHARACTERS.matcher(text).matches()) {
            throw new IllegalArgumentException(INVALID);
        }
        UpdateSchedule schedule = parseCron(StringUtils.normalizeSpace(text));
        if (schedule.nextRuns(1, Instant.now()).isEmpty()) {
            throw new IllegalArgumentException("This cron expression gives no date to come");
        }
        return schedule;
    }

    private static UpdateSchedule parseCron(String cron) {
        try {
            return new UpdateSchedule(cron, new CronExpression(cron));
        } catch (ParseException e) {
            throw new IllegalArgumentException(INVALID + ": " + e.getMessage(), e);
        }
    }

    public String getCron() {
        return cron;
    }

    /**
     * @return the next runs, fewer than count when the schedule ends, as ISO dates with the offset of the server
     */
    public List<String> nextRuns(int count, Instant from) {
        List<String> runs = new ArrayList<>();
        Date run = expression.getNextValidTimeAfter(Date.from(from));
        while (run != null && runs.size() < count) {
            runs.add(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(run.toInstant().atZone(ZoneId.systemDefault())));
            run = expression.getNextValidTimeAfter(run);
        }
        return runs;
    }
}
