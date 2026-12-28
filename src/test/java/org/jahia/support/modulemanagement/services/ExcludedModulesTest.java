package org.jahia.support.modulemanagement.services;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * An entry of excludedModules excludes the module of that name, and the modules whose name starts with it and a dot.
 */
public class ExcludedModulesTest {

    @Test
    public void anEntryExcludesTheModuleOfThatName() {
        assertTrue(isExcluded("jcontent", "jcontent/"));
        assertTrue(isExcluded("org.apache.karaf, jcontent", "jcontent/3.7.0"));
    }

    @Test
    public void anEntryExcludesTheModulesUnderItsPrefix() {
        assertTrue(isExcluded("org.apache.karaf", "org.apache.karaf.shell.core/"));
        assertTrue(isExcluded("org.apache.karaf", "org.apache.karaf.shell.core/4.4.6"));
    }

    @Test
    public void anEntryKeepsTheModulesWhoseNameOnlyStartsLikeIt() {
        assertFalse(isExcluded("jcontent", "jcontent-extras/"));
        assertFalse(isExcluded("jcontent", "my-jcontent/1.0.0"));
    }

    @Test
    public void noEntryExcludesNothing() {
        for (String none : new String[]{null, "", " , "}) {
            assertFalse(isExcluded(none, "jcontent/"));
        }
    }

    @Test
    public void anEntryThatIsNoValidPatternIsReportedAndKeepsTheOthers() {
        String excludedModules = "*jcontent, org.apache.karaf, jcontent(";
        assertEquals(List.of("*jcontent", "jcontent("), ModuleManagementCommunityServiceImpl.entriesWithInvalidPattern(excludedModules));
        assertTrue(isExcluded(excludedModules, "org.apache.karaf.shell.core/"));
        assertFalse(isExcluded(excludedModules, "jcontent/"));
    }

    @Test
    public void noValidEntryIsReported() {
        for (String valid : new String[]{null, "", " , ", "org.apache.karaf, org.jahia.*"}) {
            assertTrue(ModuleManagementCommunityServiceImpl.entriesWithInvalidPattern(valid).isEmpty());
        }
    }

    @Test
    public void anEntryThatIsAPatternStillExcludesWhatItMatches() {
        assertTrue(isExcluded("org.jahia.*", "org.jahia.support/1.0.0"));
    }

    private static boolean isExcluded(String excludedModules, String bundleKey) {
        return ModuleManagementCommunityServiceImpl.excludedModulePatterns(excludedModules).stream()
                .anyMatch(pattern -> pattern.matcher(bundleKey).matches());
    }
}
