package org.jahia.support.modulemanagement.services;

import org.jahia.services.scheduler.BackgroundJob;
import org.junit.Test;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The job of the scheduled updates exists only with a valid cron expression, and once: Jahia keeps its jobs in the
 * database, so a server that crashed finds the job of its last run.
 */
public class UpdateModulesInBackgroundTest {

    private static final String SUNDAY_AT_3 = "0 0 3 ? * SUN";
    private static final String LEFTOVER = "job-of-a-crashed-server";

    /** The jobs of the group in the scheduler, by name, with the cron expression of each. */
    private final Map<String, String> jobs = new LinkedHashMap<>();
    private final Scheduler scheduler = (Scheduler) Proxy.newProxyInstance(Scheduler.class.getClassLoader(),
            new Class<?>[]{Scheduler.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getJobNames":
                        assertEquals(UpdateModulesInBackground.GROUP, args[0]);
                        return jobs.keySet().toArray(new String[0]);
                    case "deleteJob":
                        assertEquals(UpdateModulesInBackground.GROUP, args[1]);
                        return jobs.remove(args[0]) != null;
                    case "scheduleJob":
                        assertNull("Jahia fails a job whose user was deleted: the job runs as system",
                                ((JobDetail) args[0]).getJobDataMap().get(BackgroundJob.JOB_USERKEY));
                        jobs.put(((JobDetail) args[0]).getName(), ((CronTrigger) args[1]).getCronExpression());
                        return null;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });

    /** A job with the given name: Jahia generates a unique one, from a session that a unit test does not have. */
    private static UpdateModulesInBackground jobNamed(String name) {
        return new UpdateModulesInBackground() {
            @Override
            JobDetail createJob() {
                JobDetail job = new JobDetail(name, GROUP, UpdateModulesInBackground.class);
                job.getJobDataMap().put(BackgroundJob.JOB_USERKEY, "/users/admin-who-installed-the-module");
                return job;
            }
        };
    }

    @Test
    public void aCronExpressionSchedulesTheJob() throws SchedulerException {
        jobNamed("new").reschedule(scheduler, SUNDAY_AT_3);
        assertEquals(Map.of("new", SUNDAY_AT_3), jobs);
    }

    @Test
    public void aNewCronExpressionReplacesTheJobThatACrashLeft() throws SchedulerException {
        jobs.put(LEFTOVER, "0 0 1 * * ?");
        jobNamed("new").reschedule(scheduler, " " + SUNDAY_AT_3 + " ");
        assertEquals(Map.of("new", SUNDAY_AT_3), jobs);
    }

    @Test
    public void noCronExpressionLeavesNoJob() throws SchedulerException {
        for (String disabled : new String[]{null, "", "  "}) {
            jobs.put(LEFTOVER, SUNDAY_AT_3);
            jobNamed("new").reschedule(scheduler, disabled);
            assertTrue(jobs.isEmpty());
        }
    }

    @Test(timeout = 10000)
    public void anInvalidCronExpressionLeavesNoJob() throws SchedulerException {
        // The second one is valid, but the 30th of February never comes; Quartz looks for the date of the third one without end
        for (String invalid : new String[]{"every sunday", "0 0 0 30 2 ?", "0 0 0 0W * ?"}) {
            jobs.put(LEFTOVER, SUNDAY_AT_3);
            jobNamed("new").reschedule(scheduler, invalid);
            assertTrue(jobs.isEmpty());
        }
    }

    @Test
    public void theStopOfAnOldVersionKeepsTheJobOfTheNewOne() throws SchedulerException {
        UpdateModulesInBackground oldVersion = jobNamed("old");
        oldVersion.reschedule(scheduler, SUNDAY_AT_3);
        jobNamed("new").reschedule(scheduler, SUNDAY_AT_3);

        oldVersion.unschedule(scheduler);
        assertEquals(Map.of("new", SUNDAY_AT_3), jobs);
    }

    @Test
    public void theStopRemovesTheJob() throws SchedulerException {
        UpdateModulesInBackground job = jobNamed("new");
        job.unschedule(scheduler);
        job.reschedule(scheduler, SUNDAY_AT_3);
        job.unschedule(scheduler);
        assertTrue(jobs.isEmpty());
    }
}
