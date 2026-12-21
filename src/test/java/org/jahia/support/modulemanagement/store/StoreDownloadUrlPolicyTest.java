package org.jahia.support.modulemanagement.store;

import org.junit.After;
import org.junit.Test;

import static org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy.ALLOWED_HOSTS_PROPERTY;
import static org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy.isAllowed;
import static org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy.isCoordinate;
import static org.jahia.support.modulemanagement.store.StoreDownloadUrlPolicy.normalize;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The download URLs of the store catalogue that the module installs from.
 */
public class StoreDownloadUrlPolicyTest {

    private static final String MAVEN = "https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/";
    private static final String FILES = "https://store.jahia.com/files/live/sites/store/contents/modules-repository/";

    @After
    public void clearProperty() {
        System.clearProperty(ALLOWED_HOSTS_PROPERTY);
    }

    @Test
    public void acceptsTheMavenProxyAndTheFilesOfTheStore() {
        assertTrue(isAllowed(MAVEN + "font-awesome/6.5.0/font-awesome-6.5.0.jar", "font-awesome", "6.5.0"));
        assertTrue(isAllowed(FILES + "org/jahia/modules/javascript/luxe-jahia-demo/luxe-jahia-demo-1.0.0/luxe_jahia_demo_1.0.0.tgz",
                "luxe-jahia-demo", "1.0.0"));
        assertTrue(isAllowed(FILES + "packages/Augmented Search/Augmented Search-3.1.1/augmented_search_package_3.1.1.jar",
                "Augmented Search", "3.1.1"));
        assertTrue(isAllowed("https://STORE.jahia.com/modules/font-awesome/6.5.0/f.jar", "font-awesome", "6.5.0"));
    }

    @Test
    public void refusesAnotherHostUnlessTheJvmPropertyNamesIt() {
        String mirror = "https://store.example.com/repo/font-awesome/6.5.0/font-awesome-6.5.0.jar";
        assertFalse(isAllowed(mirror, "font-awesome", "6.5.0"));

        System.setProperty(ALLOWED_HOSTS_PROPERTY, " other.example.com , Store.Example.com");
        assertTrue(isAllowed(mirror, "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.example.com:8443/repo/font-awesome/6.5.0/f.jar", "font-awesome", "6.5.0"));
    }

    @Test
    public void refusesAUrlThatDoesNotEndInTheFolderOfTheModuleAndItsVersion() {
        assertFalse(isAllowed(MAVEN + "tools/6.5.0/tools-6.5.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "font-awesome/6.4.0/font-awesome-6.4.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "font-awesome/6.5.0/extra/font-awesome-6.5.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "font-awesome/6.5.0/../../tools/2.0.0/tools-2.0.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "font-awesome/6.5.0//font-awesome-6.5.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "./font-awesome/6.5.0/font-awesome-6.5.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/font-awesome-6.5.0.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com", "font-awesome", "6.5.0"));
    }

    @Test
    public void refusesAUrlThatIsNotAPlainHttpsPath() {
        String path = "/modules/font-awesome/6.5.0/font-awesome-6.5.0.jar";
        assertFalse(isAllowed("http://store.jahia.com" + path, "font-awesome", "6.5.0"));
        assertFalse(isAllowed("http://xstore.jahia.com" + path, "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://user@store.jahia.com" + path, "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com.example.com" + path, "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com" + path + "?v=1", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/font%2Dawesome.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/it's.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/a.jar\nnext", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(MAVEN + "tools/2.0.0/tools-2.0.0.jar#/font-awesome/6.5.0/f.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/a\\b.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/a\"b.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed("https://store.jahia.com/modules/font-awesome/6.5.0/a\u007fb.jar", "font-awesome", "6.5.0"));
        assertFalse(isAllowed(null, "font-awesome", "6.5.0"));
    }

    @Test
    public void movesAnHttpUrlOfTheStoreToHttpsAndNoOtherUrl() {
        assertEquals("https://store.jahia.com/a/b.jar", normalize("http://store.jahia.com/a/b.jar"));
        assertEquals("https://Store.Jahia.com/a/b.jar", normalize("http://Store.Jahia.com/a/b.jar"));
        assertEquals("http://store.jahia.com.example.com/a/b.jar", normalize("http://store.jahia.com.example.com/a/b.jar"));
        assertEquals("http://other.example.com/a/b.jar", normalize("http://other.example.com/a/b.jar"));
        assertNull(normalize(null));
    }

    @Test
    public void acceptsTheNamesAndVersionsThatTheStoreLists() {
        assertTrue(isCoordinate("org.jahia.modules"));
        assertTrue(isCoordinate("Augmented Search"));
        assertTrue(isCoordinate("3.1.1-SNAPSHOT"));
        assertTrue(isCoordinate("user_password-ui"));
        assertFalse(isCoordinate(null));
        assertFalse(isCoordinate(""));
        assertFalse(isCoordinate(" leading"));
        assertFalse(isCoordinate("a'b"));
        assertFalse(isCoordinate("a/b"));
        assertFalse(isCoordinate("a\nb"));
    }
}
