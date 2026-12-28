package org.jahia.support.modulemanagement.schedule;

import org.apache.commons.lang3.StringUtils;
import org.jahia.api.settings.SettingsBean;
import org.jahia.services.modulemanager.spi.Config;
import org.jahia.services.modulemanager.spi.ConfigService;
import org.jahia.services.modulemanager.util.PropertiesValues;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Objects;

/**
 * Reads and saves the settings of the scheduled updates in the configuration file of the module, whose other settings
 * and comments stay. A component of its own, with no configuration: a save restarts the components that have this one.
 */
@Component(service = ScheduledUpdateSettings.class)
public class ScheduledUpdateSettings {

    private static final String PID = "org.jahia.support.modulemanagement.services.ModuleManagementCommunityService";
    private static final String CRON = "updateModulesInBackgroundCron";
    private static final String SECURITY_ONLY = "updateModulesInBackgroundSecurityOnly";
    private static final String UPDATE_ON_STARTUP = "updateOnModuleStartup";
    private static final Logger logger = LoggerFactory.getLogger(ScheduledUpdateSettings.class);

    @Reference
    private ConfigService configService;
    @Reference
    private SettingsBean settingsBean;

    /** Used by Declarative Services, which then sets the references. */
    public ScheduledUpdateSettings() {
    }

    ScheduledUpdateSettings(ConfigService configService, SettingsBean settingsBean) {
        this.configService = configService;
        this.settingsBean = settingsBean;
    }

    /**
     * @return the saved settings; a missing one has the default of ModuleManagementCommunityConfig
     */
    public ScheduledUpdates read() throws IOException {
        return toScheduledUpdates(configService.getConfig(PID).getValues());
    }

    /**
     * Saves the settings when one of them changes. The change restarts the service, which schedules the job again, and
     * which installs every update when updateOnModuleStartup is true.
     *
     * @param cron the cron expression; blank for no schedule
     * @param user the name of the user, for the log
     * @throws IllegalArgumentException when the cron expression is not valid
     * @throws IllegalStateException    in read-only mode, where Jahia refuses to change its jobs
     */
    public synchronized ScheduledUpdates save(String cron, boolean securityOnly, String user) throws IOException {
        if (settingsBean.isReadOnlyMode() || settingsBean.isFullReadOnlyMode()) {
            throw new IllegalStateException("The schedule cannot change while Jahia is in read-only mode");
        }
        String newCron = StringUtils.isBlank(cron) ? "" : UpdateSchedule.parse(cron.trim()).getCron();
        Config config = configService.getConfig(PID);
        PropertiesValues values = config.getValues();
        ScheduledUpdates current = toScheduledUpdates(values);
        if (current.getCron().equals(newCron) && current.isSecurityOnly() == securityOnly) {
            return current;
        }
        values.setProperty(CRON, newCron);
        values.setProperty(SECURITY_ONLY, String.valueOf(securityOnly));
        configService.storeConfig(config);
        logger.info("Scheduled module updates changed by {}: {} from \"{}\" to \"{}\", {} from {} to {}", user,
                CRON, current.getCron(), newCron, SECURITY_ONLY, current.isSecurityOnly(), securityOnly);
        return new ScheduledUpdates(newCron, securityOnly, current.isUpdateOnModuleStartup());
    }

    private static ScheduledUpdates toScheduledUpdates(PropertiesValues values) {
        return new ScheduledUpdates(StringUtils.defaultString(StringUtils.normalizeSpace(values.getProperty(CRON))),
                Boolean.parseBoolean(values.getProperty(SECURITY_ONLY)),
                Boolean.parseBoolean(Objects.requireNonNullElse(values.getProperty(UPDATE_ON_STARTUP), "true")));
    }
}
