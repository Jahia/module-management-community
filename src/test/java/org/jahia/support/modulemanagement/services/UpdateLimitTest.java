package org.jahia.support.modulemanagement.services;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.junit.Test;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Update all refuses more modules than maxModulesToUpdate, unless it is forced; 0 means no limit. A dry run above the
 * limit runs, and warns that the real run will be refused.
 */
public class UpdateLimitTest {

    private final ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();

    @Test
    public void anUpdateAboveTheLimitIsRefused() {
        try {
            service.checkUpdateLimit(11, 10, false, false);
            fail("11 updates ran above the limit of 10");
        } catch (DataFetchingException refusal) {
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("more than the limit of 10 (maxModulesToUpdate)"));
        }
    }

    @Test
    public void aDryRunAboveTheLimitRunsWithAWarning() {
        String warning = service.checkUpdateLimit(11, 10, false, true);
        assertTrue(warning, warning.startsWith("Warning: the real run will be refused."));
        assertTrue(warning, warning.contains("Found 11 modules with updates, more than the limit of 10 (maxModulesToUpdate)"));
        assertTrue(warning, warning.contains("raise the limit"));
    }

    @Test
    public void anUpdateOfAsManyModulesAsTheLimitRuns() {
        assertNull(service.checkUpdateLimit(10, 10, false, false));
        assertNull(service.checkUpdateLimit(10, 10, false, true));
    }

    @Test
    public void aForcedUpdateAboveTheLimitRunsWithoutWarning() {
        assertNull(service.checkUpdateLimit(11, 10, true, false));
        assertNull(service.checkUpdateLimit(11, 10, true, true));
    }

    @Test
    public void aLimitOfZeroRefusesNothing() {
        assertNull(service.checkUpdateLimit(500, 0, false, false));
    }
}
