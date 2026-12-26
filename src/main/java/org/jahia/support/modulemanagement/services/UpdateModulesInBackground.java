package org.jahia.support.modulemanagement.services;

import org.apache.commons.lang3.StringUtils;
import org.jahia.api.settings.SettingsBean;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.scheduler.BackgroundJob;
import org.jahia.services.scheduler.SchedulerService;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.jahia.support.modulemanagement.config.ModuleManagementCommunityConfig;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.ParseException;
import java.util.Date;

/**
 * Installs the available updates of the Jahia modules on the schedule of {@code updateModulesInBackgroundCron}, which
 * is empty by default: no job then exists. It reads the configuration of the service, so a change of the file
 * schedules the job again.
 */
@Component(service = UpdateModulesInBackground.class, immediate = true, configurationPid = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class UpdateModulesInBackground extends BackgroundJob {

    static final String GROUP = BackgroundJob.getGroupName(UpdateModulesInBackground.class);

    private static final Logger logger = LoggerFactory.getLogger(UpdateModulesInBackground.class);

    @Reference
    private SchedulerService schedulerService;
    @Reference
    private SettingsBean settingsBean;
    private JobDetail scheduledJob;

    @Activate
    public void activate(ModuleManagementCommunityConfig config) throws SchedulerException {
        if (settingsBean.isProcessingServer()) {
            reschedule(schedulerService.getScheduler(), config.updateModulesInBackgroundCron());
        }
    }

    @Deactivate
    public void stop() throws SchedulerException {
        if (settingsBean.isProcessingServer()) {
            unschedule(schedulerService.getScheduler());
        }
    }

    /**
     * Replaces every job of the group, as Jahia keeps in its database the job of a server that crashed, with its old
     * cron expression.
     *
     * @param cron the cron expression; blank or invalid, no job is left
     */
    void reschedule(Scheduler scheduler, String cron) throws SchedulerException {
        for (String name : scheduler.getJobNames(GROUP)) {
            scheduler.deleteJob(name, GROUP);
        }
        if (StringUtils.isBlank(cron)) {
            logger.info("Scheduled module updates are disabled: updateModulesInBackgroundCron is empty");
            return;
        }
        CronTrigger trigger;
        try {
            trigger = new CronTrigger("UpdateModulesInBackgroundTrigger", GROUP, cron.trim());
        } catch (ParseException e) {
            logger.error("Scheduled module updates are disabled: updateModulesInBackgroundCron is not a valid cron expression: {}", cron, e);
            return;
        }
        if (trigger.getFireTimeAfter(new Date()) == null) {
            logger.error("Scheduled module updates are disabled: updateModulesInBackgroundCron gives no date to come: {}", cron);
            return;
        }
        JobDetail job = createJob();
        // Jahia records the user who starts the module, and fails the job once that user is deleted: run as system
        job.getJobDataMap().remove(JOB_USERKEY);
        scheduler.scheduleJob(job, trigger);
        scheduledJob = job;
        logger.info("Scheduled module updates run with the cron expression: {}", trigger.getCronExpression());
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
        return BackgroundJob.createJahiaJob("Background job to install the available module updates", UpdateModulesInBackground.class);
    }

    @Override
    public void executeJahiaJob(JobExecutionContext jobExecutionContext) throws Exception {
        ModuleManagementCommunityService moduleManagementService =
                BundleUtils.getOsgiService(ModuleManagementCommunityService.class, null);
        if (moduleManagementService == null) {
            logger.warn("ModuleManagementCommunityService not available — skipping the scheduled module updates");
            return;
        }
        moduleManagementService.updateModulesOnSchedule();
    }
}
