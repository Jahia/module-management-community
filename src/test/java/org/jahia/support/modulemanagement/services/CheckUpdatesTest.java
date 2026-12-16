package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The time of the last check of the updates, which the page shows: a check that checks nothing keeps no time.
 */
public class CheckUpdatesTest {

    private static final String PLAIN_BUNDLE_UPDATE = "org.example.plain/1.0.0 : 1.1.0";

    /**
     * A server whose settings and Maven check the test sets: Maven finds one update of a plain bundle.
     */
    private static class TestServer extends ModuleManagementCommunityServiceImpl {
        String refusal;
        int mavenChecks;
        int storeIndexReads;
        int checks;
        boolean mavenAvailable = true;

        // The store index of the module stands for the one of the store, with no network call.
        @Override
        public void refreshStoreIndex() {
            storeIndexReads++;
            loadBundledStoreIndex();
        }

        @Override
        Map<String, String> checkUpdates(boolean jahiaOnly) {
            checks++;
            return super.checkUpdates(jahiaOnly);
        }

        @Override
        String refusalToCheck() {
            return refusal;
        }

        @Override
        boolean checkMaven(Map<String, String> updates) {
            mavenChecks++;
            if (mavenAvailable) {
                updates.put(PLAIN_BUNDLE_UPDATE, "1.1.0");
            }
            return mavenAvailable;
        }

        @Override
        boolean isJahiaModuleUpdate(String update) {
            return !PLAIN_BUNDLE_UPDATE.equals(update);
        }
    }

    private TestServer service;

    @Before
    public void setUp() throws Exception {
        service = new TestServer();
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

    @Test
    public void aMavenCheckWithAnEmptyStoreIndexKeepsNoTime() throws Exception {
        assertTrue(service.listAvailableUpdates(false, null, false).contains(PLAIN_BUNDLE_UPDATE));
        assertNull(service.getLastUpdateTime());
        // updateModules reads the updates it plans from the cache
        assertTrue(cachedUpdates().containsKey(PLAIN_BUNDLE_UPDATE));

        service.listAvailableUpdates(false, null, false);
        assertEquals("a check with no time answers no call", 2, service.mavenChecks);
    }

    @Test
    public void aServerThatChecksNothingDropsTheTimeOfAnEarlierCheck() throws Exception {
        service.loadBundledStoreIndex();
        service.listAvailableUpdates(true, null, true);
        assertNotNull(service.getLastUpdateTime());

        service.refusal = "read-only mode";
        assertTrue(service.listAvailableUpdates(true, null, true).isEmpty());
        assertNull(service.getLastUpdateTime());
    }

    @Test
    public void aCheckOfTheJahiaModulesAloneDoesNotAnswerACallForThePlainBundles() throws Exception {
        service.loadBundledStoreIndex();
        service.listAvailableUpdates(true, null, false);
        assertEquals(0, service.mavenChecks);

        Set<String> updates = service.listAvailableUpdates(false, null, false);
        assertEquals(1, service.mavenChecks);
        assertTrue(updates.contains(PLAIN_BUNDLE_UPDATE));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aCachedCheckOfThePlainBundlesAnswersACallForTheJahiaModulesWithoutThem() throws Exception {
        service.loadBundledStoreIndex();
        assertTrue(service.listAvailableUpdates(false, null, false).contains(PLAIN_BUNDLE_UPDATE));
        Instant checkedAt = service.getLastUpdateTime();
        assertNotNull(checkedAt);

        // A fresh check would find an empty index and keep no time, so only the cache keeps the time of the first check
        ((AtomicReference<Object>) field("storeModuleIndex").get(service)).set(Collections.emptyMap());
        Set<String> updates = service.listAvailableUpdates(true, null, false);
        assertEquals(checkedAt, service.getLastUpdateTime());
        assertFalse(updates.contains(PLAIN_BUNDLE_UPDATE));
    }

    @Test
    public void aCheckWithNoMavenDoesNotAnswerACallForThePlainBundles() throws Exception {
        service.loadBundledStoreIndex();
        service.mavenAvailable = false;
        service.listAvailableUpdates(false, null, false);
        assertEquals(1, service.mavenChecks);
        // With no time, the cache answers no call, whatever the check covered
        assertNotNull(service.getLastUpdateTime());

        service.mavenAvailable = true;
        Set<String> updates = service.listAvailableUpdates(false, null, false);
        assertEquals(2, service.mavenChecks);
        assertTrue(updates.contains(PLAIN_BUNDLE_UPDATE));
    }

    @Test
    public void aCallThatIsNotForcedTakesTheCheckOfTheLastTwoHours() throws Exception {
        service.loadBundledStoreIndex();
        service.listAvailableUpdates(true, null, false);
        Instant checkedAt = service.getLastUpdateTime();

        service.listAvailableUpdates(true, null, false);
        assertEquals(1, service.checks);
        assertEquals(0, service.storeIndexReads);
        assertEquals(checkedAt, service.getLastUpdateTime());
    }

    @Test
    public void aForcedCallReadsTheStoreIndexAgainAndChecksDespiteTheCache() throws Exception {
        service.loadBundledStoreIndex();
        service.listAvailableUpdates(true, null, false);
        Instant checkedAt = service.getLastUpdateTime();

        service.listAvailableUpdates(true, null, true);
        assertEquals(2, service.checks);
        assertEquals(1, service.storeIndexReads);
        assertFalse(service.getLastUpdateTime().isBefore(checkedAt));
    }

    @Test
    public void aForcedCallOnAServerThatChecksNothingReadsNoStoreIndex() throws Exception {
        service.refusal = "read-only mode";
        assertTrue(service.listAvailableUpdates(true, null, true).isEmpty());
        assertEquals(0, service.storeIndexReads);
        assertEquals(0, service.checks);
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> cachedUpdates() throws Exception {
        Object snapshot = ((AtomicReference<Object>) field("updatesSnapshot").get(service)).get();
        Field updates = snapshot.getClass().getDeclaredField("updates");
        updates.setAccessible(true);
        return (Map<String, String>) updates.get(snapshot);
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = ModuleManagementCommunityServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
