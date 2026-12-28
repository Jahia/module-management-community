package org.jahia.support.modulemanagement.services;

import org.jahia.services.scheduler.BackgroundJob;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The jobs that run on a cron expression of the configuration. Jahia keeps the jobs in its database, so a server that
 * crashed finds the job of its last run.
 */
@RunWith(Parameterized.class)
public class CronBackgroundJobTest {

    private static final String SUNDAY_AT_3 = "0 0 3 ? * SUN";
    private static final String LEFTOVER = "job-of-a-crashed-server";

    private final String group;
    private final Function<String, CronBackgroundJob> jobNamed;

    /** The jobs of the group in the scheduler, by name, with the cron expression of each. */
    private final Map<String, String> jobs = new LinkedHashMap<>();
    private final Scheduler scheduler;

    public CronBackgroundJobTest(Class<? extends CronBackgroundJob> jobClass, Function<String, CronBackgroundJob> jobNamed) {
        this.group = BackgroundJob.getGroupName(jobClass);
        this.jobNamed = jobNamed;
        this.scheduler = schedulerOfTheGroup();
    }

    private Scheduler schedulerOfTheGroup() {
        return (Scheduler) Proxy.newProxyInstance(Scheduler.class.getClassLoader(),
                new Class<?>[]{Scheduler.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getJobNames":
                            assertEquals(group, args[0]);
                            return jobs.keySet().toArray(new String[0]);
                        case "deleteJob":
                            assertEquals(group, args[1]);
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
    }

    /** Each job, with the name that Jahia generates from a session: a unit test has none. */
    @Parameterized.Parameters(name = "{0}")
    public static List<Object[]> jobs() {
        Function<String, CronBackgroundJob> update = name -> new UpdateModulesInBackground() {
            @Override
            JobDetail createJob() {
                return jobOfAnAdministrator(name, UpdateModulesInBackground.class);
            }
        };
        Function<String, CronBackgroundJob> refresh = name -> new RefreshModuleUpdatesInBackground() {
            @Override
            JobDetail createJob() {
                return jobOfAnAdministrator(name, RefreshModuleUpdatesInBackground.class);
            }
        };
        return List.of(new Object[]{UpdateModulesInBackground.class, update},
                new Object[]{RefreshModuleUpdatesInBackground.class, refresh});
    }

    private static JobDetail jobOfAnAdministrator(String name, Class<? extends BackgroundJob> jobClass) {
        JobDetail job = new JobDetail(name, BackgroundJob.getGroupName(jobClass), jobClass);
        job.getJobDataMap().put(BackgroundJob.JOB_USERKEY, "/users/admin-who-installed-the-module");
        return job;
    }

    private CronBackgroundJob jobNamed(String name) {
        return jobNamed.apply(name);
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
        CronBackgroundJob oldVersion = jobNamed("old");
        oldVersion.reschedule(scheduler, SUNDAY_AT_3);
        jobNamed("new").reschedule(scheduler, SUNDAY_AT_3);

        oldVersion.unschedule(scheduler);
        assertEquals(Map.of("new", SUNDAY_AT_3), jobs);
    }

    @Test
    public void theStopRemovesTheJob() throws SchedulerException {
        CronBackgroundJob job = jobNamed("new");
        job.unschedule(scheduler);
        job.reschedule(scheduler, SUNDAY_AT_3);
        job.unschedule(scheduler);
        assertTrue(jobs.isEmpty());
    }
}
