package org.jahia.support.modulemanagement.services;

import org.junit.Test;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

import java.lang.reflect.Proxy;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The job that reads the store index again exists only with a valid cron expression: the start of the module neither
 * fails nor waits without end on another one.
 */
public class RefreshModuleUpdatesInBackgroundTest {

    private static final String EVERY_DAY_AT_2 = "0 0 2 * * ?";
    private static final JobDetail JOB = new JobDetail("refresh", "group", RefreshModuleUpdatesInBackground.class);

    /** The cron expression of each job in the scheduler, by name. */
    private final Map<String, String> jobs = new LinkedHashMap<>();
    private final Scheduler scheduler = (Scheduler) Proxy.newProxyInstance(Scheduler.class.getClassLoader(),
            new Class<?>[]{Scheduler.class}, (proxy, method, args) -> {
                if (!"scheduleJob".equals(method.getName())) {
                    throw new UnsupportedOperationException(method.getName());
                }
                // As Quartz does when it stores the job
                Date firstRun = ((CronTrigger) args[1]).computeFirstFireTime(null);
                jobs.put(((JobDetail) args[0]).getName(), ((CronTrigger) args[1]).getCronExpression());
                return firstRun;
            });

    @Test
    public void aCronExpressionSchedulesTheJob() throws SchedulerException {
        RefreshModuleUpdatesInBackground.schedule(scheduler, JOB, " " + EVERY_DAY_AT_2 + " ");
        assertEquals(Map.of("refresh", EVERY_DAY_AT_2), jobs);
    }

    @Test
    public void anEmptyCronExpressionSchedulesNoJob() throws SchedulerException {
        for (String disabled : new String[]{null, "", "  "}) {
            RefreshModuleUpdatesInBackground.schedule(scheduler, JOB, disabled);
        }
        assertTrue(jobs.isEmpty());
    }

    @Test(timeout = 10000)
    public void anInvalidCronExpressionSchedulesNoJob() throws SchedulerException {
        // The second one is valid, but the 30th of February never comes; Quartz looks for the date of the third one without end
        for (String invalid : new String[]{"every day", "0 0 0 30 2 ?", "0 0 0 0W * ?"}) {
            RefreshModuleUpdatesInBackground.schedule(scheduler, JOB, invalid);
        }
        assertTrue(jobs.isEmpty());
    }
}
