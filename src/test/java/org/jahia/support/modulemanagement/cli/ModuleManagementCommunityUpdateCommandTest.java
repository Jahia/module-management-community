package org.jahia.support.modulemanagement.cli;

import org.jahia.services.usermanager.JahiaUser;
import org.junit.Test;

import java.util.function.Function;
import java.util.function.Predicate;

import static org.jahia.support.modulemanagement.SuperAdministratorsTest.user;
import static org.jahia.support.modulemanagement.cli.ModuleManagementCommunityUpdateCommand.checkForce;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The Karaf command module-community-update --force runs for a super administrator only, and is refused when the
 * shell does not tell who runs it.
 */
public class ModuleManagementCommunityUpdateCommandTest {

    private static final Predicate<String> ADMINISTRATORS_GROUP = "server-admin"::equals;
    private static final Function<String, JahiaUser> USERS = name -> "unknown".equals(name) ? null : user(name, "root".equals(name));

    private static void assertAllowed(boolean force, String caller) {
        try {
            checkForce(force, caller, USERS, ADMINISTRATORS_GROUP);
        } catch (SecurityException e) {
            fail(e.getMessage());
        }
    }

    private static void assertRefused(String caller, String reason) {
        try {
            checkForce(true, caller, USERS, ADMINISTRATORS_GROUP);
            fail("--force ran for " + caller);
        } catch (SecurityException refusal) {
            assertTrue(refusal.getMessage(), refusal.getMessage().startsWith("--force refused: "));
            assertTrue(refusal.getMessage(), refusal.getMessage().contains(reason));
        }
    }

    @Test
    public void rootForces() {
        assertAllowed(true, "root");
    }

    @Test
    public void aMemberOfTheServerAdministratorsGroupForces() {
        assertAllowed(true, "server-admin");
    }

    @Test
    public void anotherUserCannotForce() {
        assertRefused("site-admin", "site-admin is not a super administrator");
    }

    @Test
    public void aShellUserUnknownToJahiaCannotForce() {
        assertRefused("unknown", "unknown is not a super administrator");
    }

    @Test
    public void aShellWithoutIdentityCannotForce() {
        assertRefused(null, "does not tell which user runs the command");
    }

    @Test
    public void anyoneRunsWithoutForce() {
        assertAllowed(false, null);
        assertAllowed(false, "site-admin");
    }
}
