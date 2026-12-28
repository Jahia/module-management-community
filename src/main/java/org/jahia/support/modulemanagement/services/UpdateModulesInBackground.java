package org.jahia.support.modulemanagement.services;

import org.jahia.api.settings.SettingsBean;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.scheduler.SchedulerService;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.jahia.support.modulemanagement.config.ModuleManagementCommunityConfig;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.quartz.JobExecutionContext;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Installs the available updates of the Jahia modules on the schedule of {@code updateModulesInBackgroundCron}, which
 * is empty by default: no job then exists. It reads the configuration of the service, so a change of the file
 * schedules the job again.
 */
@Component(service = UpdateModulesInBackground.class, immediate = true, configurationPid = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService", configurationPolicy = ConfigurationPolicy.REQUIRE)
public class UpdateModulesInBackground extends CronBackgroundJob {

    private static final Logger logger = LoggerFactory.getLogger(UpdateModulesInBackground.class);

    @Reference
    private SchedulerService schedulerService;
    @Reference
    private SettingsBean settingsBean;

    public UpdateModulesInBackground() {
        super(UpdateModulesInBackground.class, "Background job to install the available module updates", "updateModulesInBackgroundCron");
    }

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
