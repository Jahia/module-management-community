package org.jahia.support.modulemanagement.services;

import org.apache.commons.lang3.StringUtils;
import org.jahia.services.scheduler.BackgroundJob;
import org.jahia.support.modulemanagement.schedule.UpdateSchedule;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.ParseException;

/**
 * A job that runs on a cron expression of the configuration, as the system user. Its group in the scheduler holds one
 * job at most.
 */
abstract class CronBackgroundJob extends BackgroundJob {

    private static final Logger logger = LoggerFactory.getLogger(CronBackgroundJob.class);

    private final Class<? extends CronBackgroundJob> jobClass;
    private final String description;
    private final String setting;
    private JobDetail scheduledJob;

    /**
     * @param jobClass    the class that Jahia creates for each run
     * @param description the description of the job, for the list of the jobs of Jahia and for the log
     * @param setting     the setting that holds the cron expression, for the log
     */
    CronBackgroundJob(Class<? extends CronBackgroundJob> jobClass, String description, String setting) {
        this.jobClass = jobClass;
        this.description = description;
        this.setting = setting;
    }

    /**
     * Replaces every job of the group, as Jahia keeps in its database the job of a server that crashed, with its old
     * cron expression.
     *
     * @param cron the cron expression; blank or invalid, no job is left
     */
    void reschedule(Scheduler scheduler, String cron) throws SchedulerException {
        String group = getGroupName(jobClass);
        for (String name : scheduler.getJobNames(group)) {
            scheduler.deleteJob(name, group);
        }
        if (StringUtils.isBlank(cron)) {
            logger.info("{}: disabled, {} is empty", description, setting);
            return;
        }
        CronTrigger trigger;
        try {
            trigger = new CronTrigger(group + "Trigger", group, UpdateSchedule.parse(cron).getCron());
        } catch (IllegalArgumentException | ParseException e) {
            logger.error("{}: disabled, the value of {} is refused: {}", description, setting, cron, e);
            return;
        }
        JobDetail job = createJob();
        // Jahia records the user who starts the module, and fails the job once that user is deleted: run as system
        job.getJobDataMap().remove(JOB_USERKEY);
        scheduler.scheduleJob(job, trigger);
        scheduledJob = job;
        logger.info("{}: scheduled with the cron expression {}", description, trigger.getCronExpression());
    }

    /**
     * Removes the job of this instance alone: during an update of this module, the new version can schedule its own job
     * before the old version stops.
     */
    void unschedule(Scheduler scheduler) throws SchedulerException {
        if (scheduledJob != null) {
            scheduler.deleteJob(scheduledJob.getName(), scheduledJob.getGroup());
            scheduledJob = null;
        }
    }

    JobDetail createJob() {
        return createJahiaJob(description, jobClass);
    }
}
