package org.jahia.support.modulemanagement;

import org.jahia.services.usermanager.JahiaGroupManagerService;
import org.jahia.services.usermanager.JahiaUser;

import java.util.function.Predicate;

/**
 * The super administrators, who alone force Update all above the update limit, through GraphQL or the Karaf
 * command: root, and the members of the server group "administrators", the same server level as root.
 */
public final class SuperAdministrators {

    public static final String DESCRIPTION = "root, or a member of the server group administrators";

    private SuperAdministrators() {
    }

    /**
     * @return true if the user is root, or a member of the server group administrators
     */
    public static boolean isSuperAdministrator(JahiaUser user) {
        return isSuperAdministrator(user, SuperAdministrators::isServerAdministrator);
    }

    /**
     * @param serverAdministrator tells whether the user of a name is a member of the server group administrators
     * @return true if the user is root, or a member of the server group administrators
     */
    public static boolean isSuperAdministrator(JahiaUser user, Predicate<String> serverAdministrator) {
        return user != null && (user.isRoot() || serverAdministrator.test(user.getUsername()));
    }

    /**
     * @return true if the global user of this name is root or a member of the server group administrators
     */
    public static boolean isServerAdministrator(String username) {
        return JahiaGroupManagerService.getInstance().isAdminMember(username, null);
    }
}
