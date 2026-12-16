package org.jahia.support.modulemanagement.services;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.junit.Test;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Update all refuses more modules than maxModulesToUpdate, unless it is forced; 0 means no limit.
 */
public class UpdateLimitTest {

    private final ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();

    @Test
    public void anUpdateAboveTheLimitIsRefused() {
        try {
            service.checkUpdateLimit(11, 10, false);
            fail("11 updates ran above the limit of 10");
        } catch (DataFetchingException refusal) {
            assertTrue(refusal.getMessage(), refusal.getMessage().contains("more than the limit of 10 (maxModulesToUpdate)"));
        }
    }

    @Test
    public void anUpdateOfAsManyModulesAsTheLimitRuns() {
        service.checkUpdateLimit(10, 10, false);
    }

    @Test
    public void aForcedUpdateAboveTheLimitRuns() {
        service.checkUpdateLimit(11, 10, true);
    }

    @Test
    public void aLimitOfZeroRefusesNothing() {
        service.checkUpdateLimit(500, 0, false);
    }
}
