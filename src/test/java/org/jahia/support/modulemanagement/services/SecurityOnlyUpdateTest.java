package org.jahia.support.modulemanagement.services;

import org.jahia.modules.graphql.provider.dxm.DataFetchingException;
import org.jahia.support.modulemanagement.UpdateModulesResult;
import org.jahia.support.modulemanagement.security.SecurityFix;
import org.jahia.support.modulemanagement.security.SecurityFixesUnavailableException;
import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * With updateModulesInBackgroundSecurityOnly, a scheduled update installs the version that fixes the known security
 * issues of a module, and not the latest one. It leaves out a module whose fix cannot be installed.
 */
public class SecurityOnlyUpdateTest {

    /** A server that records the updates to install, and reads the store and the fixes that the test sets. */
    private static class TestServer extends ModuleManagementCommunityServiceImpl {
        final List<SecurityFix> fixes = new ArrayList<>();
        final Map<String, String> installed = new TreeMap<>();
        String unavailable;
        boolean storeAnswers = true;
        int allUpdates;

        @Override
        String refusalToCheck() {
            return null;
        }

        @Override
        public boolean refreshStoreIndex() {
            return storeAnswers;
        }

        @Override
        List<SecurityFix> readSecurityFixes() throws SecurityFixesUnavailableException {
            if (unavailable != null) {
                throw new SecurityFixesUnavailableException(unavailable);
            }
            return fixes;
        }

        @Override
        UpdateModulesResult installUpdates(java.util.Set<String> updates, Map<String, String> downloadUrls, UpdateOptions options) {
            updates.forEach(update -> installed.put(update, downloadUrls.get(update)));
            return new UpdateModulesResult(updates, "script");
        }

        @Override
        public UpdateModulesResult updateModules(boolean jahiaOnly, boolean dryRun, List<String> filters, boolean autostart,
                                                 boolean uninstallPrevious, boolean forceUpdateAll, boolean onStartup) {
            allUpdates++;
            return new UpdateModulesResult(Collections.emptySet(), null);
        }
    }

    private final TestServer service = new TestServer();
    private final List<Bundle> bundles = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        BundleContext context = (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(),
                new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> "getBundles".equals(method.getName()) ? bundles.toArray(new Bundle[0]) : null);
        set("bundleContext", context);
        set("excludeModules", Collections.emptySet());
        set("jahiaVersion", new Version("8.2.3.11"));
        set("maxModulesToUpdate", 10);
        service.scheduledUpdatesEnabled = true;
        service.securityUpdatesOnly = true;
        storeOffers("jcontent", "3.4.0", "3.5.0", "3.6.0", "4.0.0");
        bundles.add(module("jcontent", "3.4.0", Bundle.ACTIVE));
    }

    @Test
    public void installsTheVersionThatFixesTheIssueAndNotTheLatest() throws Exception {
        service.fixes.add(fix("jcontent", "3.4.0", "3.5.0"));

        UpdateModulesResult result = service.updateModulesOnSchedule();

        assertEquals(Collections.singletonMap("jcontent/3.4.0 : 3.5.0", url("jcontent", "3.5.0")), service.installed);
        assertEquals(Collections.singleton("jcontent/3.4.0 : 3.5.0"), result.getModules());
        assertEquals("no other update is installed", 0, service.allUpdates);
    }

    @Test
    public void installsNothingWhenNoModuleHasAnIssue() throws Exception {
        assertInstallsNothing();
    }

    @Test
    public void installsNothingWhenTheReportIsMissing() throws Exception {
        service.fixes.add(fix("jcontent", "3.4.0", "3.5.0"));
        service.unavailable = "security-updates is not running";

        assertInstallsNothing();
    }

    @Test
    public void installsNothingWhenTheStoreDoesNotAnswer() throws Exception {
        service.fixes.add(fix("jcontent", "3.4.0", "3.5.0"));
        service.storeAnswers = false;

        assertInstallsNothing();
    }

    @Test
    public void installsEveryUpdateWithoutTheOption() throws Exception {
        service.securityUpdatesOnly = false;

        service.updateModulesOnSchedule();

        assertEquals(1, service.allUpdates);
        assertTrue(service.installed.isEmpty());
    }

    @Test
    public void leavesOutAModuleWhoseFixCannotBeInstalled() throws Exception {
        assertSkipped(fix("jcontent", "3.4.0", "3.5.1"), "does not offer 3.5.1");
        assertSkipped(fix("jcontent", "3.3.0", "3.5.0"), "3.3.0");
        assertSkipped(fix("calendar", "3.4.0", "3.5.0"), "not active");
    }

    @Test
    public void installsTheSameVersionThatTheStoreWritesInAnotherWay() throws Exception {
        service.fixes.add(fix("jcontent", "3.4.0", "3.5"));

        service.updateModulesOnSchedule();

        assertEquals(Collections.singletonMap("jcontent/3.4.0 : 3.5", url("jcontent", "3.5.0")), service.installed);
    }

    @Test
    public void leavesOutAModuleThatTheStoreListsForAnotherGroup() throws Exception {
        bundles.clear();
        bundles.add(module("org.jahia.modules", "jcontent", "3.3.0", Bundle.RESOLVED));
        bundles.add(module("org.example", "jcontent", "3.4.0", Bundle.ACTIVE));

        assertSkipped(fix("jcontent", "3.4.0", "3.5.0"), "does not offer the module");
    }

    @Test
    public void leavesOutAFixThatNeedsAnotherJahia() throws Exception {
        set("jahiaVersion", new Version("8.1.0.0"));

        assertSkipped(fix("jcontent", "3.4.0", "3.5.0"), "8.2.0.0");
    }

    @Test
    public void leavesOutAnExcludedModule() throws Exception {
        set("excludeModules", ModuleManagementCommunityServiceImpl.excludedModulePatterns("jcontent"));

        assertSkipped(fix("jcontent", "3.4.0", "3.5.0"), "excludedModules");
    }

    @Test
    public void leavesOutAnExcludedVersionOfAModule() throws Exception {
        set("excludeModules", ModuleManagementCommunityServiceImpl.excludedModulePatterns("jcontent/3\\.4\\.0"));

        assertSkipped(fix("jcontent", "3.4.0", "3.5.0"), "excludedModules");
    }

    @Test
    public void leavesOutAModuleWithAVersionAsHighInstalledNextToIt() throws Exception {
        bundles.add(module("jcontent", "3.6.0", Bundle.RESOLVED));

        assertSkipped(fix("jcontent", "3.4.0", "3.5.0"), "installed next to");
    }

    @Test
    public void theLimitCountsTheSecurityUpdatesAlone() throws Exception {
        service.fixes.add(fix("jcontent", "3.4.0", "3.5.0"));
        set("maxModulesToUpdate", 1);
        service.updateModulesOnSchedule();
        assertEquals("one security update is within the limit", 1, service.installed.size());

        service.installed.clear();
        storeOffers("calendar", "3.4.0", "3.5.0");
        bundles.add(module("calendar", "3.4.0", Bundle.ACTIVE));
        service.fixes.add(fix("calendar", "3.4.0", "3.5.0"));
        try {
            service.updateModulesOnSchedule();
            fail("the refusal must reach the job, which Jahia then reports as failed");
        } catch (DataFetchingException refusal) {
            assertTrue(refusal.getMessage().contains("Found 2 modules with updates, more than the limit of 1"));
        }
        assertTrue(service.installed.isEmpty());
    }

    private void assertInstallsNothing() throws Exception {
        assertTrue(service.updateModulesOnSchedule().getModules().isEmpty());
        assertTrue(service.installed.isEmpty());
        assertEquals("it does not fall back to every update", 0, service.allUpdates);
    }

    private void assertSkipped(SecurityFix fix, String reason) throws Exception {
        service.fixes.clear();
        service.fixes.add(fix);

        UpdateModulesResult result = service.updateModulesOnSchedule();

        assertTrue(service.installed.isEmpty());
        assertTrue(result.getModules().isEmpty());
        assertNull(result.getYamlScript());
        String key = fix.getModuleName() + "/" + fix.getInstalledVersion() + " : " + fix.getFixedVersion();
        assertTrue(result.getSkipped().toString(), result.getSkipped().get(key).contains(reason));
    }

    private final StringBuilder storeModules = new StringBuilder();

    @SuppressWarnings("unchecked")
    private void storeOffers(String module, String... versions) throws Exception {
        StringBuilder offered = new StringBuilder();
        for (String version : versions) {
            offered.append(offered.length() == 0 ? "" : ",").append("{\"version\": \"").append(version).append("\", \"requiredVersion\": \"version-8.2.0.0\", \"downloadUrl\": \"")
                    .append(url(module, version)).append("\"}");
        }
        storeModules.append(storeModules.length() == 0 ? "" : ",").append("{\"jcrprimarytype\": \"jnt:forgeModule\", \"name\": \"").append(module)
                .append("\", \"groupId\": \"org.jahia.modules\", \"versions\": [").append(offered).append("]}");
        ((java.util.concurrent.atomic.AtomicReference<Object>) field("storeModuleIndex").get(service))
                .set(service.buildStoreIndex("{\"modules\": [" + storeModules + "]}"));
    }

    private static String url(String module, String version) {
        return "https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/" + module + "/" + version + "/" + module + "-" + version + ".jar";
    }

    private static SecurityFix fix(String module, String installed, String fixed) {
        return new SecurityFix(module, installed, fixed, Collections.singletonList("JSA-2026-0020"));
    }

    private static Bundle module(String name, String version, int state) {
        return module("org.jahia.modules", name, version, state);
    }

    private static Bundle module(String groupId, String name, String version, int state) {
        Hashtable<String, String> headers = new Hashtable<>();
        headers.put("Jahia-Module-Type", "module");
        headers.put("Jahia-GroupId", groupId);
        return (Bundle) Proxy.newProxyInstance(Bundle.class.getClassLoader(), new Class<?>[]{Bundle.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getSymbolicName":
                            return name;
                        case "getVersion":
                            return new Version(version);
                        case "getState":
                            return state;
                        case "getHeaders":
                            return headers;
                        default:
                            return null;
                    }
                });
    }

    private void set(String name, Object value) throws Exception {
        field(name).set(service, value);
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
