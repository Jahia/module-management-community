package org.jahia.support.modulemanagement.services;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.support.modulemanagement.UpdateModulesResult;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The scheduled update installs the updates of the Jahia modules within the limit, and only from a store that answers.
 */
public class ScheduledUpdateTest {

    /** A server whose store and settings the test sets; it records the updates instead of writing a script. */
    private static class TestServer extends ModuleManagementCommunityServiceImpl {
        final UpdateModulesResult result = new UpdateModulesResult(Collections.singleton("jcontent/3.7.0 : 3.7.1"), "script");
        final List<List<Object>> updateCalls = new ArrayList<>();
        String refusal;
        boolean storeAnswers = true;
        boolean aboveTheLimit;
        int storeIndexReads;

        @Override
        String refusalToCheck() {
            return refusal;
        }

        @Override
        String fetchStoreIndexJson() throws IOException {
            storeIndexReads++;
            if (!storeAnswers) {
                throw new IOException("connect timed out");
            }
            return "[]";
        }

        @Override
        public UpdateModulesResult updateModules(boolean jahiaOnly, boolean dryRun, List<String> filters, boolean autostart,
                                                 boolean uninstallPrevious, boolean forceUpdateAll, boolean onStartup) {
            updateCalls.add(Arrays.asList(jahiaOnly, dryRun, filters, autostart, uninstallPrevious, forceUpdateAll, onStartup));
            if (aboveTheLimit) {
                throw new DataFetchingException("Found 11 modules with updates, more than the limit of 10");
            }
            return result;
        }
    }

    private final TestServer service = new TestServer();

    @Before
    public void enableTheSchedule() {
        service.scheduledUpdatesEnabled = true;
    }

    @Test
    public void aJobThatOutlivedItsSettingInstallsNothing() throws Exception {
        // Jahia refuses to delete a job in read-only mode, so the job stays when the setting is emptied meanwhile
        service.scheduledUpdatesEnabled = false;

        assertUpdatesNothing(service.updateModulesOnSchedule());
        assertEquals(0, service.storeIndexReads);
    }

    @Test
    public void eachUpdateScriptHasItsOwnFile() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 3, 0, 0);
        assertEquals("module-management-community-2026-12-01-030000-000.yaml",
                ModuleManagementCommunityServiceImpl.updateScriptFilename(time));
        assertNotEquals("a script that provisioning has not read yet is not overwritten",
                ModuleManagementCommunityServiceImpl.updateScriptFilename(time),
                ModuleManagementCommunityServiceImpl.updateScriptFilename(time.plusSeconds(1)));
    }

    @Test
    public void aScheduledUpdateReadsTheStoreThenUpdatesTheJahiaModulesWithinTheLimit() throws Exception {
        assertSame(service.result, service.updateModulesOnSchedule());

        assertEquals(1, service.storeIndexReads);
        // jahiaOnly, no dry run, no filter, autostart, uninstallPrevious, not forced, not at the next startup
        assertEquals(Collections.singletonList(Arrays.asList(true, false, null, true, true, false, false)), service.updateCalls);
    }

    @Test
    public void aScheduledUpdateInstallsNothingWhenTheStoreDoesNotAnswer() throws Exception {
        service.storeAnswers = false;

        assertUpdatesNothing(service.updateModulesOnSchedule());
    }

    @Test
    public void aScheduledUpdateReadsNoStoreOnAServerThatChecksNoUpdate() throws Exception {
        service.refusal = "read-only mode";

        assertUpdatesNothing(service.updateModulesOnSchedule());
        assertEquals(0, service.storeIndexReads);
    }

    @Test
    public void aScheduledUpdateAboveTheLimitFailsTheJob() throws Exception {
        service.aboveTheLimit = true;
        try {
            service.updateModulesOnSchedule();
            fail("the refusal must reach the job, which Jahia then reports as failed");
        } catch (DataFetchingException refusal) {
            assertTrue(refusal.getMessage().contains("more than the limit"));
        }
    }

    @Test
    public void anInvalidExcludedModuleFailsTheJobAndInstallsNothing() throws Exception {
        // The module that the administrator wanted to protect is not known
        service.invalidExcludedModules = List.of("*jcontent");
        try {
            service.updateModulesOnSchedule();
            fail("the refusal must reach the job, which Jahia then reports as failed");
        } catch (DataFetchingException refusal) {
            assertTrue(refusal.getMessage().contains("*jcontent"));
        }
        assertTrue(service.updateCalls.isEmpty());
        assertEquals(0, service.storeIndexReads);
    }

    @Test
    public void theStartOfTheModuleUpdatesNothingWithAnInvalidExcludedModule() {
        assertTrue(service.updatesOnStartup(true));
        assertFalse(service.updatesOnStartup(false));

        service.invalidExcludedModules = List.of("*jcontent");
        assertFalse(service.updatesOnStartup(true));
    }

    private void assertUpdatesNothing(UpdateModulesResult result) {
        assertTrue(service.updateCalls.isEmpty());
        assertTrue(result.getModules().isEmpty());
        assertNull(result.getYamlScript());
    }
}
