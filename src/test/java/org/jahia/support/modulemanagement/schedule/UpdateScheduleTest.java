package org.jahia.support.modulemanagement.schedule;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.time.Instant;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The cron expression typed in the administration page: checked before it is saved, as the job would check it, and
 * limited to the characters of a cron expression, as it is written in a configuration file.
 */
public class UpdateScheduleTest {

    private static final Instant MONDAY = Instant.parse("2026-12-28T12:00:00Z");

    private TimeZone originalTimeZone;

    @Before
    public void useAKnownTimeZone() {
        originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"));
    }

    @After
    public void restoreTheTimeZone() {
        TimeZone.setDefault(originalTimeZone);
    }

    @Test
    public void givesTheNextRunsInTheTimeZoneOfTheServer() {
        assertEquals(List.of("2027-01-03T03:00:00+01:00", "2027-01-10T03:00:00+01:00", "2027-01-17T03:00:00+01:00"),
                UpdateSchedule.parse("0 0 3 ? * SUN").nextRuns(3, MONDAY));
    }

    @Test
    public void givesTheRunsLeftWhenTheScheduleEnds() {
        assertEquals(List.of("2027-06-01T03:00:00+02:00"),
                UpdateSchedule.parse("0 0 3 1 6 ? 2027").nextRuns(3, MONDAY));
    }

    @Test
    public void dropsTheExtraSpaces() {
        assertEquals("0 0 3 ? * SUN", UpdateSchedule.parse("  0 0  3 ? * SUN ").getCron());
    }

    @Test
    public void refusesWhatIsNotACronExpression() {
        for (String cron : new String[]{"", "   ", null, "every sunday", "0 0 3", "0 0 3 * *", "0 0 25 * * ?", "0 0 3 * * SUN"}) {
            assertRefused(cron, "not a valid cron expression");
        }
    }

    @Test
    public void showsNoJavaExceptionToTheUser() {
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, () -> UpdateSchedule.parse("x"));
        assertEquals("This is not a valid cron expression", refusal.getMessage());
    }

    @Test
    public void refusesAScheduleWithNoDateToCome() {
        assertRefused("0 0 3 1 1 ? 2020", "no date to come");
    }

    @Test
    public void refusesTheCharactersThatCouldChangeTheConfigurationFile() {
        for (String cron : new String[]{"0 0 3 ? * SUN\nmaxModulesToUpdate = 0", "0 0 3 ? * SUN\r", "0 0 3 ? * ${env:DAY}",
                "0 0 3 ? * SUN\\", "0 0 3 ? * SUN\u2028x"}) {
            assertRefused(cron + "x", "not a valid cron expression");
        }
    }

    /** Quartz accepts these, then looks for their next date without end. */
    @Test(timeout = 5000)
    public void refusesTheWeekdayNearestToDayZero() {
        for (String day : new String[]{"0W", "00W", "0w", "1,0W", "0W,1"}) {
            assertRefused("0 0 3 " + day + " * ?", "not a valid cron expression");
        }
    }

    @Test
    public void acceptsTheWeekdayNearestToAnotherDay() {
        assertEquals("0 0 3 10W * ?", UpdateSchedule.parse("0 0 3 10W * ?").getCron());
    }

    @Test
    public void refusesAVeryLongExpression() {
        assertRefused("0 0 3 ? * " + "SUN,".repeat(100) + "SUN", "not a valid cron expression");
    }

    private static void assertRefused(String cron, String reason) {
        IllegalArgumentException refusal = assertThrows(cron, IllegalArgumentException.class, () -> UpdateSchedule.parse(cron));
        assertTrue(refusal.getMessage(), refusal.getMessage().contains(reason));
    }
}
