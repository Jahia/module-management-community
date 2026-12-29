package org.jahia.support.modulemanagement.services;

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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;

/**
 * The store check proposes no update of the active version of a module when a version as high as the update, or
 * higher, is installed next to it, as a version installed and not started is.
 */
public class HigherVersionInstalledTest {

    private static final String MODULE = "legacy-default-components";
    private static final String STORE_INDEX = "{\"modules\": [{\"jcrprimarytype\": \"jnt:forgeModule\", \"name\": \"" + MODULE + "\"," +
            " \"groupId\": \"org.jahia.modules\", \"versions\": [" + version("1.0.0") + ", " + version("1.2.0") + "]}]}";

    private final ModuleManagementCommunityServiceImpl service = new ModuleManagementCommunityServiceImpl();
    private final List<Bundle> bundles = new ArrayList<>();

    private static String version(String version) {
        return "{\"version\": \"" + version + "\", \"downloadUrl\": \"https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/" + MODULE + "/" + version + "/"
                + MODULE + "-" + version + ".jar\"}";
    }

    private static Bundle module(String version, int state) {
        return module("org.jahia.modules", version, state);
    }

    private static Bundle module(String groupId, String version, int state) {
        Hashtable<String, String> headers = new Hashtable<>();
        headers.put("Jahia-Module-Type", "module");
        headers.put("Jahia-GroupId", groupId);
        return (Bundle) Proxy.newProxyInstance(Bundle.class.getClassLoader(), new Class<?>[]{Bundle.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getSymbolicName":
                            return MODULE;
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

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() throws Exception {
        BundleContext context = (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(),
                new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> "getBundles".equals(method.getName()) ? bundles.toArray(new Bundle[0]) : null);
        field("bundleContext").set(service, context);
        field("excludeModules").set(service, Collections.emptySet());
        ((AtomicReference<Object>) field("storeModuleIndex").get(service)).set(service.buildStoreIndex(STORE_INDEX));
        bundles.add(module("1.0.0", Bundle.ACTIVE));
    }

    @Test
    public void theActiveVersionAloneGetsTheUpdate() {
        assertEquals(Collections.singleton(MODULE + "/1.0.0 : 1.2.0"), service.checkUpdates(true).keySet());
    }

    @Test
    public void aHigherVersionInstalledNextToTheActiveOneLeavesNoUpdate() {
        bundles.add(module("1.3.0", Bundle.RESOLVED));
        assertEquals(Collections.emptyMap(), service.checkUpdates(true));
    }

    @Test
    public void theVersionOfTheUpdateInstalledNextToTheActiveOneLeavesNoUpdate() {
        bundles.add(module("1.2.0", Bundle.INSTALLED));
        assertEquals(Collections.emptyMap(), service.checkUpdates(true));
    }

    @Test
    public void aLowerVersionInstalledNextToTheActiveOneKeepsTheUpdate() {
        bundles.add(module("0.9.0", Bundle.RESOLVED));
        Map<String, String> updates = service.checkUpdates(true);
        assertEquals(Collections.singleton(MODULE + "/1.0.0 : 1.2.0"), updates.keySet());
    }

    @Test
    public void theModuleOfAnotherGroupThatHasTheSameNameGetsNoUpdate() {
        bundles.set(0, module("org.example", "1.0.0", Bundle.ACTIVE));
        assertEquals(Collections.emptyMap(), service.checkUpdates(true));
    }

    @Test
    public void anExcludedEntryWithAVersionLeavesNoUpdateOfThatInstalledVersion() throws Exception {
        field("excludeModules").set(service, ModuleManagementCommunityServiceImpl.excludedModulePatterns(MODULE + "/1\\.0\\.0"));
        assertEquals(Collections.emptyMap(), service.checkUpdates(true));

        field("excludeModules").set(service, ModuleManagementCommunityServiceImpl.excludedModulePatterns(MODULE + "/0\\.9\\.0"));
        assertEquals("another version keeps the update", Collections.singleton(MODULE + "/1.0.0 : 1.2.0"), service.checkUpdates(true).keySet());
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
