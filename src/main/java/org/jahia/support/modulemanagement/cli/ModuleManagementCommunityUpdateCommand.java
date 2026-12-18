package org.jahia.support.modulemanagement.cli;


import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.apache.karaf.shell.support.ShellUtil;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.support.modulemanagement.ModuleManagementCommunityService;
import org.jahia.support.modulemanagement.SuperAdministrators;
import org.jahia.support.modulemanagement.UpdateModulesResult;
import org.jahia.support.modulemanagement.services.ModuleManagementCommunityServiceImpl;

import java.util.function.Function;
import java.util.function.Predicate;

@Command(scope = "jahia", name = "module-community-update", description = "Update modules in the Jahia community edition")
@Service()
public class ModuleManagementCommunityUpdateCommand implements Action {

    @Reference(optional = true)
    private ModuleManagementCommunityService communityService;

    @Option(name = "--dryRun", description = "Perform a dry run without making any changes", required = false, multiValued = false)
    private boolean dryRun = false;

    @Option(name = "--force", description = "Update all modules even above the update limit maxModulesToUpdate; super administrators only: root, or a member of the server group administrators", required = false, multiValued = false)
    private boolean force = false;

    @Option(name = "--clean", description = "Autostart the new versions and ask Jahia to remove the previous ones, which Jahia removes whatever this flag says", required = false, multiValued = false)
    private boolean clean = false;

    @Option(name = "--refresh", description = "Refresh the module list before checking for updates", required = false, multiValued = false)
    private boolean refresh = false;

    @Override
    public Object execute() throws Exception {
        // The user that the JAAS realm of the SSH shell logged in; null in a shell that runs without one
        checkForce(force, ShellUtil.getCurrentUserName(), ModuleManagementCommunityUpdateCommand::lookupUser,
                SuperAdministrators::isServerAdministrator);
        if (communityService == null) {
            communityService = BundleUtils.getOsgiService(ModuleManagementCommunityServiceImpl.class, null);
            if (communityService == null) {
                throw new IllegalStateException("ModuleManagementCommunityService is not available. Please ensure the module is installed and active.");
            }
        }
        if (refresh) {
            return ((ModuleManagementCommunityServiceImpl) communityService).listAvailableUpdates(true, null, true);
        }
        UpdateModulesResult result = communityService.updateModules(true, dryRun, null, clean, clean, force, false);
        StringBuilder skipped = new StringBuilder();
        result.getSkipped().forEach((update, reason) -> skipped.append("\nSkipped ").append(update).append(": ").append(reason));
        result.getUnchecked().forEach((update, reason) -> skipped.append("\nUnchecked ").append(update).append(": ").append(reason));
        if (result.getLimitWarning() != null) {
            skipped.append('\n').append(result.getLimitWarning());
        }
        if (dryRun && result.getYamlScript() != null) {
            return "Dry run — provisioning script:\n" + result.getYamlScript() + skipped;
        }
        if (skipped.length() > 0) {
            return (dryRun ? "Would update: " : "Updated: ") + result.getModules() + skipped;
        }
        return result.getModules();
    }

    /**
     * Refuses --force to every caller but a super administrator, and to a caller whose identity the shell does not
     * give.
     *
     * @param caller the name of the user who runs the command, or null when the shell does not give it
     * @throws SecurityException when the update is forced by a caller who is not a super administrator
     */
    static void checkForce(boolean force, String caller, Function<String, JahiaUser> users, Predicate<String> serverAdministrator) {
        if (!force) {
            return;
        }
        if (caller == null) {
            throw new SecurityException("--force refused: this shell does not tell which user runs the command. " +
                    "Log in through SSH as a super administrator (" + SuperAdministrators.DESCRIPTION + ")");
        }
        if (!SuperAdministrators.isSuperAdministrator(users.apply(caller), serverAdministrator)) {
            throw new SecurityException("--force refused: " + caller + " is not a super administrator (" +
                    SuperAdministrators.DESCRIPTION + ")");
        }
    }

    private static JahiaUser lookupUser(String name) {
        JCRUserNode user = JahiaUserManagerService.getInstance().lookupUser(name);
        return user != null ? user.getJahiaUser() : null;
    }
}
