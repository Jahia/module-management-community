package org.jahia.support.modulemanagement.services;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The paths that the restore of a stored version accepts: a node of the bundle store, named by plain names.
 */
public class StoredBundlePathTest {

    @Test
    public void acceptsAVersionOfTheBundleStore() {
        assertTrue(ModuleManagementCommunityServiceImpl.isStoredBundlePath(
                "/module-management/bundles/org/jahia/modules/jcontent/3.5.0/jcontent-3.5.0.jar"));
        assertTrue(ModuleManagementCommunityServiceImpl.isStoredBundlePath(
                "/module-management/bundles/org/my-module/1.0.0/my-module.jar"));
    }

    @Test
    public void acceptsOnlyPlainNamesUnderTheBundleStore() {
        String[] paths = {
                null,
                "",
                "/module-management/bundles",
                "/module-management/bundles-old/org/my-module/1.0.0/my-module.jar",
                "/sites/mySite/files/my-module/1.0.0/my-module.jar",
                "/module-management/bundles/org/../my-module/1.0.0/my-module.jar",
                "/module-management/bundles/../../sites/mySite/files/my-module/1.0.0/my-module.jar",
                "/module-management/bundles/./org/my-module/1.0.0/my-module.jar",
                "/module-management/bundles//org/my-module/1.0.0/my-module.jar",
                "/module-management/bundles/org/my-module/1.0.0/my-module.jar/",
                "/module-management/bundles/org/my-module/1.0.0[1]/my-module.jar",
                "/module-management/bundles/org/{my}module/1.0.0/my-module.jar",
        };
        for (String path : paths) {
            assertFalse(path, ModuleManagementCommunityServiceImpl.isStoredBundlePath(path));
        }
    }

    @Test
    public void restoreRefusesAPathOutsideTheBundleStore() {
        ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();

        IOException e = assertThrows(IOException.class, () -> service.installBundleVersionFromJcr(
                "/module-management/bundles/../../sites/mySite/files/my-module/1.0.0/my-module.jar"));

        assertEquals("Invalid JCR bundle path: must be located under /module-management/bundles", e.getMessage());
    }
}
