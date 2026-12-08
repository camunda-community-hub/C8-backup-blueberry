package io.camunda.blueberry.scheduler;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CronToolboxTest {

    private final CronToolbox toolbox = new CronToolbox();

    private static long millis(String dateTime, String zone) {
        return ZonedDateTime.parse(dateTime + "[" + zone + "]").toInstant().toEpochMilli();
    }

    @Test
    void midnightUtc() {
        long next = toolbox.getNextExecution(millis("2026-12-04T15:05:00Z", "UTC"), "0 0 * * *");
        assertEquals(millis("2026-12-05T00:00:00Z", "UTC"), next);
    }

    @Test
    void midnightInTheTimeZone() {
        // 2026-12-04 15:05 UTC is 07:05 in Los Angeles (UTC-8): the next midnight there is 2026-12-05 00:00 PST = 08:00 UTC
        long next = toolbox.getNextExecution(millis("2026-12-04T15:05:00Z", "UTC"), "0 0 * * *", ZoneId.of("America/Los_Angeles"));
        assertEquals(millis("2026-12-05T08:00:00Z", "UTC"), next);
    }

    @Test
    void sixFieldsWithSeconds() {
        long next = toolbox.getNextExecution(millis("2026-12-04T15:05:00Z", "UTC"), "30 10 16 * * *");
        assertEquals(millis("2026-12-04T16:10:30Z", "UTC"), next);
    }

    @Test
    void invalidCron() {
        assertThrows(IllegalArgumentException.class, () -> toolbox.getNextExecution(0, "not a cron"));
    }
}
