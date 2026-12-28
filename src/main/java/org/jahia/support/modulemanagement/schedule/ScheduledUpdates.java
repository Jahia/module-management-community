package org.jahia.support.modulemanagement.schedule;

/** The settings of the scheduled updates, and the one that a change of them triggers. */
public final class ScheduledUpdates {

    private final String cron;
    private final boolean securityOnly;
    private final boolean updateOnModuleStartup;

    ScheduledUpdates(String cron, boolean securityOnly, boolean updateOnModuleStartup) {
        this.cron = cron;
        this.securityOnly = securityOnly;
        this.updateOnModuleStartup = updateOnModuleStartup;
    }

    /** @return the cron expression, valid or not when the file was edited by hand; empty when there is no schedule */
    public String getCron() {
        return cron;
    }

    public boolean isSecurityOnly() {
        return securityOnly;
    }

    /** @return true when a change of the configuration, which restarts the service, also installs every update */
    public boolean isUpdateOnModuleStartup() {
        return updateOnModuleStartup;
    }
}
