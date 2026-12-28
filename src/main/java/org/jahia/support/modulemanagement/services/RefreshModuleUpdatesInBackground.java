package org.jahia.support.modulemanagement.services;

import org.apache.commons.lang3.StringUtils;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.scheduler.BackgroundJob;
import org.jahia.services.scheduler.SchedulerService;
import org.jahia.api.settings.SettingsBean;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.jahia.support.modulemanagement.schedule.UpdateSchedule;
import org.osgi.service.component.annotations.*;
import org.quartz.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.text.ParseException;
import java.util.Map;

@Component(service = RefreshModuleUpdatesInBackground.class, immediate = true, configurationPid = "org.jahia.support.modulemanagement.services.RefreshModuleUpdatesInBackground", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class RefreshModuleUpdatesInBackground extends BackgroundJob {

    private static final Logger logger = LoggerFactory.getLogger(RefreshModuleUpdatesInBackground.class);

    @Reference
    private SchedulerService schedulerService;
    @Reference
    private SettingsBean settingsBean;
    private JobDetail jobDetail;

    @Activate
    public void activate(Map<String, String> properties) throws SchedulerException {
        jobDetail = BackgroundJob.createJahiaJob("Background job to refresh list of module updates available", RefreshModuleUpdatesInBackground.class);
        if (schedulerService.getAllJobs(jobDetail.getGroup()).isEmpty() && settingsBean.isProcessingServer()) {
            schedule(schedulerService.getScheduler(), jobDetail, properties.getOrDefault("refreshModuleUpdatesInBackgroundCron", "0 0 2 * * ?"));
        }
    }

    /**
     * @param cron the cron expression; blank or invalid, no job is scheduled and the module starts all the same
     */
    static void schedule(Scheduler scheduler, JobDetail job, String cron) throws SchedulerException {
        if (StringUtils.isBlank(cron)) {
            logger.info("The scheduled refresh of the module updates is disabled: refreshModuleUpdatesInBackgroundCron is empty");
            return;
        }
        CronTrigger trigger;
        try {
            trigger = new CronTrigger("RefreshModuleUpdatesInBackgroundTrigger", job.getGroup(), UpdateSchedule.parse(cron).getCron());
        } catch (IllegalArgumentException | ParseException e) {
            logger.error("The scheduled refresh of the module updates is disabled, the value of refreshModuleUpdatesInBackgroundCron is refused: {}", cron, e);
            return;
        }
        scheduler.scheduleJob(job, trigger);
        logger.info("Scheduled background job to refresh module updates with cron expression: {}", trigger.getCronExpression());
    }

    @Deactivate
    public void stop() throws SchedulerException {
        if (!schedulerService.getAllJobs(jobDetail.getGroup()).isEmpty() && settingsBean.isProcessingServer()) {
            schedulerService.getScheduler().deleteJob(jobDetail.getName(), jobDetail.getGroup());
        }
    }

    @Override
    public void executeJahiaJob(JobExecutionContext jobExecutionContext) throws Exception {
        ModuleManagementCommunityService moduleManagementService =
                BundleUtils.getOsgiService(ModuleManagementCommunityService.class, null);
        if (moduleManagementService == null) {
            logger.warn("ModuleManagementCommunityService not available — skipping store index refresh");
            return;
        }
        logger.info("Starting background job: refreshing store module index");
        moduleManagementService.refreshStoreIndex();
        logger.info("Finished background job: store module index refreshed");
    }
}
