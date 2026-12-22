package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.Dictionary;
import java.util.Hashtable;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The support status that the store gives each installed bundle, which the Support column of the page shows.
 */
public class StoreStatusTest {

    private static final String STORE_INDEX = "[{\"modules\":["
            + module("jcontent", "\"status\":\"supported\",")
            + "," + module("permalink-generator", "\"status\":\"community\",")
            + "," + module("font-awesome", "")
            + "," + module("old-module", "\"status\":\" \",")
            + "," + module("not-installed", "\"status\":\"labs\",")
            + "]}]";

    private ModuleManagementCommunityServiceImpl service;

    @Before
    public void setUp() throws Exception {
        service = new ModuleManagementCommunityServiceImpl();
        Bundle[] installed = Arrays.stream(new String[]{"jcontent", "permalink-generator", "font-awesome", "old-module", "my-custom-module"})
                .map(StoreStatusTest::bundle)
                .toArray(Bundle[]::new);
        BundleContext context = (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(),
                new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> "getBundles".equals(method.getName()) ? installed : null);
        field("bundleContext").set(service, context);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void givesTheStatusOfEachInstalledBundleThatTheStoreListsWithOne() throws Exception {
        ((AtomicReference<Object>) field("storeModuleIndex").get(service)).set(service.buildStoreIndex(STORE_INDEX));

        Map<String, String> statuses = service.getStoreStatuses();

        assertEquals("a module with no status, a blank status, a module that the store does not list and a module that is not installed have none",
                2, statuses.size());
        assertEquals("supported", statuses.get("jcontent"));
        assertEquals("community", statuses.get("permalink-generator"));
    }

    @Test
    public void givesNoStatusWhileTheStoreIndexIsEmpty() {
        assertTrue(service.getStoreStatuses().isEmpty());
    }

    private static String module(String name, String status) {
        return "{\"jcrprimarytype\":\"jnt:forgeModule\",\"groupId\":\"org.jahia.modules\",\"name\":\"" + name + "\","
                + status
                + "\"versions\":[{\"version\":\"1.0.0\",\"requiredVersion\":\"version-8.2.0.0\",\"downloadUrl\":"
                + "\"https://store.jahia.com/modules/mavenproxy/store/org/jahia/modules/" + name + "/1.0.0/" + name + "-1.0.0.jar\"}]}";
    }

    private static Bundle bundle(String symbolicName) {
        Dictionary<String, String> headers = new Hashtable<>(Collections.singletonMap("Jahia-GroupId", "org.jahia.modules"));
        return (Bundle) Proxy.newProxyInstance(Bundle.class.getClassLoader(), new Class<?>[]{Bundle.class},
                (proxy, method, args) -> {
                    if ("getHeaders".equals(method.getName())) {
                        return headers;
                    }
                    return "getSymbolicName".equals(method.getName()) ? symbolicName : null;
                });
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
