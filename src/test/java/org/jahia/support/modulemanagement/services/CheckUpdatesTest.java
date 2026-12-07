package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The time of the last check of the updates, which the page shows: a check that checks nothing keeps no time.
 */
public class CheckUpdatesTest {

    private ModuleManagementCommunityServiceImpl service;

    @Before
    public void setUp() throws Exception {
        service = new ModuleManagementCommunityServiceImpl();
        // A server with no bundle: the check reads the index, and finds no module to compare
        BundleContext noBundles = (BundleContext) Proxy.newProxyInstance(BundleContext.class.getClassLoader(),
                new Class<?>[]{BundleContext.class},
                (proxy, method, args) -> "getBundles".equals(method.getName()) ? new Bundle[0] : null);
        field("bundleContext").set(service, noBundles);
    }

    @Test
    public void aCheckWithAnEmptyStoreIndexKeepsNoTime() {
        assertTrue(service.checkUpdates(true).isEmpty());
        assertNull(service.getLastUpdateTime());
    }

    @Test
    public void aCheckWithAStoreIndexKeepsItsTime() {
        service.loadBundledStoreIndex();
        service.checkUpdates(true);
        assertNotNull(service.getLastUpdateTime());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aCheckThatChecksNothingDropsTheTimeOfAnEarlierCheck() throws Exception {
        service.loadBundledStoreIndex();
        service.checkUpdates(true);
        assertNotNull(service.getLastUpdateTime());

        ((AtomicReference<Object>) field("storeModuleIndex").get(service)).set(Collections.emptyMap());
        service.checkUpdates(true);
        assertNull(service.getLastUpdateTime());
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
