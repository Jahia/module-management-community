package org.jahia.support.modulemanagement.graphql;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.Test;

import java.util.function.Predicate;

import static org.jahia.support.modulemanagement.SuperAdministratorsTest.user;
import static org.jahia.support.modulemanagement.graphql.ModuleManagementMutationResult.checkForceUpdateAll;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Only a super administrator forces the update of more modules than the limit; any user with the permission updates
 * up to it.
 */
public class ForceUpdateAllTest {

    private static final Predicate<String> ADMINISTRATORS_GROUP = "server-admin"::equals;

    private static void assertAllowed(boolean force, JahiaUser user) {
        try {
            checkForceUpdateAll(force, user, ADMINISTRATORS_GROUP);
        } catch (DataFetchingException e) {
            fail(e.getMessage());
        }
    }

    @Test
    public void rootForcesTheUpdate() {
        assertAllowed(true, user("root", true));
    }

    @Test
    public void aMemberOfTheServerAdministratorsGroupForcesTheUpdate() {
        assertAllowed(true, user("server-admin", false));
    }

    @Test
    public void anotherUserCannotForceTheUpdate() {
        try {
            checkForceUpdateAll(true, user("site-admin", false), ADMINISTRATORS_GROUP);
            fail("a user who is not a super administrator forced the update");
        } catch (DataFetchingException refusal) {
            assertEquals("Only a super administrator (root, or a member of the server group administrators) " +
                    "can force the update of more modules than the limit", refusal.getMessage());
        }
    }

    @Test
    public void noUserCannotForceTheUpdate() {
        try {
            checkForceUpdateAll(true, null, name -> true);
            fail("an update with no user was forced");
        } catch (DataFetchingException expected) {
            // refused
        }
    }

    @Test
    public void anotherUserUpdatesWithoutForce() {
        assertAllowed(false, user("site-admin", false));
    }
}
