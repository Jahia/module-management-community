package org.jahia.support.modulemanagement.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import graphql.annotations.annotationTypes.GraphQLNonNull;
import org.jahia.support.modulemanagement.schedule.ScheduledUpdates;

import java.util.TimeZone;

@GraphQLName("ScheduledModuleUpdates")
@GraphQLDescription("The settings of the scheduled updates of the Jahia modules")
public class GqlScheduledUpdates {

    private final ScheduledUpdates settings;
    private final boolean securityUpdatesRunning;

    public GqlScheduledUpdates(ScheduledUpdates settings, boolean securityUpdatesRunning) {
        this.settings = settings;
        this.securityUpdatesRunning = securityUpdatesRunning;
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("cron")
    @GraphQLDescription("The Quartz cron expression, the setting updateModulesInBackgroundCron; empty when no update is scheduled")
    public String getCron() {
        return settings.getCron();
    }

    @GraphQLField
    @GraphQLName("securityOnly")
    @GraphQLDescription("Return true when a scheduled run installs only the updates that fix known security issues, the setting updateModulesInBackgroundSecurityOnly")
    public boolean isSecurityOnly() {
        return settings.isSecurityOnly();
    }

    @GraphQLField
    @GraphQLNonNull
    @GraphQLName("timeZone")
    @GraphQLDescription("The time zone of the server, in which the cron expression is read")
    public String getTimeZone() {
        return TimeZone.getDefault().getID();
    }

    @GraphQLField
    @GraphQLName("securityUpdatesRunning")
    @GraphQLDescription("Return true when the module security-updates 1.3.0 or later runs on this server: without it, a run with securityOnly installs nothing")
    public boolean isSecurityUpdatesRunning() {
        return securityUpdatesRunning;
    }

    @GraphQLField
    @GraphQLName("updateOnModuleStartup")
    @GraphQLDescription("Return the setting updateOnModuleStartup: when true, a change of these settings also installs every update at once")
    public boolean isUpdateOnModuleStartup() {
        return settings.isUpdateOnModuleStartup();
    }
}
