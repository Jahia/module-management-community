package org.jahia.support.modulemanagement.services;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.support.modulemanagement.dependencies.ModuleDependencies;
import org.jahia.support.modulemanagement.dependencies.UpdateDependencyCheck;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.jahia.support.modulemanagement.services.ModuleManagementCommunityServiceImpl.buildUpdateScript;
import static org.jahia.support.modulemanagement.services.ModuleManagementCommunityServiceImpl.planUpdates;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class UpdatePlanTest {

    private static final String STORE = "https://store.example/modules/";
    private static final String PERMALINK = "permalink-generator/1.0.4 : 2.0.3";
    private static final String FONT_AWESOME = "font-awesome/6.1.4 : 6.1.5";
    private static final int MODULE_START_LEVEL = 80;

    private static ModuleDependencies module(String symbolicName, String version, String jahiaDepends) {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Bundle-SymbolicName", symbolicName);
        attributes.putValue("Bundle-Version", version);
        if (jahiaDepends != null) {
            attributes.putValue("Jahia-Depends", jahiaDepends);
        }
        return ModuleDependencies.fromManifest(manifest);
    }

    private static Map<String, ModuleDependencies> active() {
        Map<String, ModuleDependencies> active = new HashMap<>();
        for (ModuleDependencies module : Arrays.asList(module("permalink-generator", "1.0.4", "default"),
                module("default", "8.11.0", null), module("font-awesome", "6.1.4", null))) {
            active.put(module.getSymbolicName(), module);
        }
        return active;
    }

    private static Map<String, String> downloadUrls() {
        Map<String, String> urls = new HashMap<>();
        urls.put(PERMALINK, STORE + "permalink-generator-2.0.3.jar");
        urls.put(FONT_AWESOME, STORE + "font-awesome-6.1.5.jar");
        return urls;
    }

    // the bench of 2 Dec: permalink-generator 2.0.3 requires seo, which is not installed
    private static UpdateDependencyCheck check() {
        return new UpdateDependencyCheck(url -> url.contains("permalink-generator")
                ? module("permalink-generator", "2.0.3", "seo")
                : module("font-awesome", "6.1.5", null));
    }

    @Test
    public void leavesASkippedUpdateOutOfTheBatchAndTheScript() throws IOException {
        Set<String> updates = new LinkedHashSet<>(Arrays.asList(PERMALINK, FONT_AWESOME));

        ModuleManagementCommunityServiceImpl.UpdatePlan plan = planUpdates(updates, downloadUrls(), check(), active());
        String script = buildUpdateScript(plan.updates, downloadUrls(), key -> MODULE_START_LEVEL, MODULE_START_LEVEL, true, false);

        assertEquals(Collections.singleton(FONT_AWESOME), plan.updates);
        assertEquals(Collections.singleton(PERMALINK), plan.dependencies.getSkipped().keySet());
        assertFalse(script, script.contains("permalink-generator"));
        assertTrue(script, script.contains("  - url: '" + STORE + "font-awesome-6.1.5.jar'\n"));
        assertFalse("the start level of a module is left out", script.contains("startLevel"));
    }

    @Test
    public void writesTheStartLevelOfABundleThatIsNotAModuleStartLevel() {
        String script = buildUpdateScript(Collections.singleton(FONT_AWESOME), downloadUrls(), key -> 90, MODULE_START_LEVEL, true, true);

        assertTrue(script, script.contains("font-awesome-6.1.5.jar'\n    startLevel: 90\n"));
        assertTrue(script, script.contains("  uninstallPreviousVersion: true\n"));
    }

    @Test
    public void stopsWhenTheListOfAvailableUpdatesWasCleared() {
        Set<String> updates = Collections.singleton(FONT_AWESOME);
        UpdateDependencyCheck check = check();
        Map<String, ModuleDependencies> active = active();
        DataFetchingException expected = assertThrows("no script must be built from a cleared list", DataFetchingException.class,
                () -> planUpdates(updates, null, check, active));
        assertTrue(expected.getMessage(), expected.getMessage().contains("cleared"));
    }

    @Test
    public void stopsWhenAnUpdateLeftTheListOfAvailableUpdates() {
        Map<String, String> urls = downloadUrls();
        urls.remove(PERMALINK);
        Set<String> updates = new LinkedHashSet<>(Arrays.asList(PERMALINK, FONT_AWESOME));
        UpdateDependencyCheck check = check();
        Map<String, ModuleDependencies> active = active();
        DataFetchingException expected = assertThrows("no script must be built with an update that has no URL",
                DataFetchingException.class, () -> planUpdates(updates, urls, check, active));
        assertTrue(expected.getMessage(), expected.getMessage().contains(PERMALINK));
    }
}
