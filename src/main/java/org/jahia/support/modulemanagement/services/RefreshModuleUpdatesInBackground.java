package org.jahia.support.modulemanagement.services;

import org.jahia.api.settings.SettingsBean;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.scheduler.SchedulerService;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.quartz.JobExecutionContext;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Reads the store index again on the schedule of {@code refreshModuleUpdatesInBackgroundCron}.
 */
@Component(service = RefreshModuleUpdatesInBackground.class, immediate = true, configurationPid = "org.jahia.support.modulemanagement.services.RefreshModuleUpdatesInBackground", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class RefreshModuleUpdatesInBackground extends CronBackgroundJob {

    private static final String CRON_SETTING = "refreshModuleUpdatesInBackgroundCron";
    private static final Logger logger = LoggerFactory.getLogger(RefreshModuleUpdatesInBackground.class);

    @Reference
    private SchedulerService schedulerService;
    @Reference
    private SettingsBean settingsBean;

    public RefreshModuleUpdatesInBackground() {
        super(RefreshModuleUpdatesInBackground.class, "Background job to refresh list of module updates available", CRON_SETTING);
    }

    @Activate
    public void activate(Map<String, String> properties) throws SchedulerException {
        if (settingsBean.isProcessingServer()) {
            reschedule(schedulerService.getScheduler(), properties.getOrDefault(CRON_SETTING, "0 0 2 * * ?"));
        }
    }

    @Deactivate
    public void stop() throws SchedulerException {
        if (settingsBean.isProcessingServer()) {
            unschedule(schedulerService.getScheduler());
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
