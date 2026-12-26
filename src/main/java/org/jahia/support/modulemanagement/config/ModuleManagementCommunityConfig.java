package org.jahia.support.modulemanagement.config;


import org.osgi.service.metatype.annotations.AttributeDefinition;
import org.osgi.service.metatype.annotations.ObjectClassDefinition;

@ObjectClassDefinition(
        name = "Module Management Community Configuration",
        description = "Configuration for the Module Management Community features")
public @interface ModuleManagementCommunityConfig {
    @AttributeDefinition(
            name = "Update on Module Startup",
            description = "Enable/Disable updates of modules on module startup. " +
                    "If enabled, the system will check for updates and apply them automatically when the module starts."
    )
    boolean updateOnModuleStartup() default true;

    @AttributeDefinition(
            name = "Excluded Modules",
            description = "List of module package names that should be excluded from automatic updates on module startup. " +
                    "Modules listed here will not be updated even if updates are available."
    )
    String excludedModules() default "";

    @AttributeDefinition(
            name = "Limit number of modules to update",
            description = "Limit the number of modules to update during a single update check. " +
                    "This helps to control the update process and avoid overwhelming the system with too many updates at once. 0 means no limit."
    )
    int maxModulesToUpdate() default 10;

    @AttributeDefinition(
            name = "Refresh Module Updates in Background Cron Expression",
            description = "Cron expression to schedule the background job for refreshing module updates. " +
                    "This job will periodically check for module updates in the background."
    )
    String refreshModuleUpdatesInBackgroundCron() default "0 0 2 * * ?"; // Default to every day at 2 AM

    @AttributeDefinition(
            name = "Update Modules in Background Cron Expression",
            description = "Cron expression to schedule the background job that installs the available updates of the " +
                    "Jahia modules, in the time zone of the server. Empty, the default, installs no update on a schedule. " +
                    "The excluded modules are not updated, and a run that finds more updates than the limit installs none."
    )
    String updateModulesInBackgroundCron() default "";

    @AttributeDefinition(
            name = "Update Modules in Background for Security Only",
            description = "When true, the background job installs only the modules with known security issues, each in the " +
                    "lowest version that fixes them. It needs the module security-updates 1.3.0 or later, and installs " +
                    "nothing without a recent security report."
    )
    boolean updateModulesInBackgroundSecurityOnly() default false;

    @AttributeDefinition(
            name = "Store Module List URL",
            description = "URL of the Jahia store module catalogue JSON used to detect available updates " +
                    "for Jahia modules without requiring Maven metadata resolution. " +
                    "Must be an https URL whose host does not resolve into a loopback, link-local, private " +
                    "or otherwise non-routable range (JAHIA-SEC-271, CWE-918); a rejected value is logged " +
                    "and replaced by the default. Set the JVM system property " +
                    "jahia.modulemanagement.storeIndex.allowInternalHosts=true to point this at an " +
                    "internal mirror."
    )
    String storeModuleListUrl() default "https://store.jahia.com/en/sites/private-app-store/contents/modules-repository.moduleList.json";

}
