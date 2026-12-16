package org.jahia.support.modulemanagement.graphql;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.Test;

import java.lang.reflect.Proxy;

import static org.jahia.support.modulemanagement.graphql.ModuleManagementMutationResult.checkForceUpdateAll;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Only root forces the update of more modules than the limit; any user with the permission updates up to it.
 */
public class ForceUpdateAllTest {

    private static JahiaUser user(boolean root) {
        return (JahiaUser) Proxy.newProxyInstance(JahiaUser.class.getClassLoader(), new Class<?>[]{JahiaUser.class},
                (proxy, method, args) -> "isRoot".equals(method.getName()) ? root : null);
    }

    @Test
    public void rootForcesTheUpdate() {
        checkForceUpdateAll(true, user(true));
    }

    @Test
    public void anotherUserCannotForceTheUpdate() {
        try {
            checkForceUpdateAll(true, user(false));
            fail("a user who is not root forced the update");
        } catch (DataFetchingException refusal) {
            assertEquals("Only the root user can force the update of more modules than the limit", refusal.getMessage());
        }
    }

    @Test
    public void noUserCannotForceTheUpdate() {
        try {
            checkForceUpdateAll(true, null);
            fail("an update with no user was forced");
        } catch (DataFetchingException expected) {
            // refused
        }
    }

    @Test
    public void anotherUserUpdatesWithoutForce() {
        checkForceUpdateAll(false, user(false));
    }
}
