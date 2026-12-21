package org.jahia.support.modulemanagement;

import org.jahia.services.usermanager.JahiaUser;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.function.Predicate;

import static org.jahia.support.modulemanagement.SuperAdministrators.isSuperAdministrator;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A super administrator is root, or a member of the server group administrators.
 */
public class SuperAdministratorsTest {

    private static final Predicate<String> ADMINISTRATORS_GROUP = "server-admin"::equals;

    public static JahiaUser user(String name, boolean root) {
        return (JahiaUser) Proxy.newProxyInstance(JahiaUser.class.getClassLoader(), new Class<?>[]{JahiaUser.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isRoot":
                            return root;
                        case "getUsername":
                        case "getName":
                            return name;
                        default:
                            return null;
                    }
                });
    }

    @Test
    public void rootIsASuperAdministrator() {
        assertTrue(isSuperAdministrator(user("root", true), name -> false));
    }

    @Test
    public void aMemberOfTheServerAdministratorsGroupIsASuperAdministrator() {
        assertTrue(isSuperAdministrator(user("server-admin", false), ADMINISTRATORS_GROUP));
    }

    @Test
    public void anotherUserIsNotASuperAdministrator() {
        assertFalse(isSuperAdministrator(user("site-admin", false), ADMINISTRATORS_GROUP));
    }

    @Test
    public void noUserIsNotASuperAdministrator() {
        assertFalse(isSuperAdministrator(null, name -> true));
    }
}
