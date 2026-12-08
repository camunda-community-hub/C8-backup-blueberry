package io.camunda.blueberry.scheduler;

import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

public class CronToolbox {

    /**
     * Spring wants the seconds: a crontab expression of 5 fields gets "0" seconds
     */
    static CronExpression parse(String cronExpression) {
        String cron = cronExpression == null ? "" : cronExpression.trim();
        if (cron.split("\\s+").length == 5) {
            cron = "0 " + cron;
        }
        return CronExpression.parse(cron);
    }

    /**
     * Use the base time, and calculate according the cron, the next occurrence (in UTC)
     *
     * @param bastTime       the base time, in milliseconds (UTC)
     * @param cronExpression the cron
     * @return the next execution after the base time, in milliseconds (UTC)
     */
    public long getNextExecution(long bastTime, String cronExpression) {
        return getNextExecution(bastTime, cronExpression, ZoneOffset.UTC);
    }

    /**
     * Use the base time, and calculate according the cron, the next occurrence. The cron is read in the time zone given: "0 0 * * *" is
     * midnight in this zone.
     * The cron has 5 fields (minute hour day-of-month month day-of-week), like the crontab, or 6 with the seconds in front.
     *
     * @param bastTime       the base time, in milliseconds (UTC)
     * @param cronExpression the cron
     * @param zone           the time zone of the cron
     * @return the next execution after the base time, in milliseconds (UTC)
     * @throws IllegalArgumentException if the cron is not valid
     */
    public long getNextExecution(long bastTime, String cronExpression, ZoneId zone) {
        ZonedDateTime base = Instant.ofEpochMilli(bastTime).atZone(zone);
        ZonedDateTime next = parse(cronExpression).next(base);
        if (next == null) {
            throw new IllegalArgumentException("The cron [" + cronExpression + "] has no next execution");
        }
        return next.toInstant().toEpochMilli();
    }
}
