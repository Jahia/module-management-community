package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
    /** A store index of one module, which no other index of the test holds. */
    private static final String ONE_MODULE_STORE_INDEX = "[{\"modules\": [{\"jcrprimarytype\": \"jnt:forgeModule\","
            + " \"name\": \"only-in-the-last-read\", \"groupId\": \"org.example\", \"versions\": [{\"version\": \"2.0.0\"}]}]}]";

    /**
     * A server whose settings and Maven check the test sets: Maven finds one update of a plain bundle.
     */
    private static class TestServer extends ModuleManagementCommunityServiceImpl {
        String refusal;
        int mavenChecks;
        int storeIndexReads;
        int checks;
        boolean mavenAvailable = true;
        // The store index of the module stands for the one of the store, with no network call; null: the store does not answer.
        String storeJson;

        @Override
        String fetchStoreIndexJson() throws IOException {
            storeIndexReads++;
            if (storeJson == null) {
                throw new IOException("connect timed out");
            }
            return storeJson;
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
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("modules-repository.moduleList.json")) {
            assertNotNull(in);
            service.storeJson = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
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

    @Test
    public void aForcedCallWithTheStoreUnreachableKeepsTheIndexAndTheTimeOfThePreviousCheck() throws Exception {
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        Instant checkedAt = service.getLastUpdateTime();
        assertNotNull(checkedAt);
        assertFalse(service.isStoreUnreachable());
        Thread.sleep(5);

        service.storeJson = null;
        service.listAvailableUpdates(true, null, true);
        assertEquals(2, service.storeIndexReads);
        assertEquals("the index of the last read, not the bundled one",
                Collections.singleton("only-in-the-last-read"), storeIndex().keySet());
        assertEquals(checkedAt, service.getLastUpdateTime());
        assertTrue(service.isStoreUnreachable());
    }

    @Test
    public void theCheckOfAFailedStoreReadAnswersTheNextCallsWhateverItsAge() throws Exception {
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        Instant threeHoursAgo = Instant.now().minus(Duration.ofHours(3));
        setSnapshot(Collections.emptyMap(), threeHoursAgo);

        service.storeJson = null;
        service.listAvailableUpdates(true, null, true);
        service.listAvailableUpdates(true, null, false);
        assertEquals("the call that is not forced takes the check of the failed read", threeHoursAgo, service.getLastUpdateTime());
        assertTrue(service.isStoreUnreachable());
    }

    @Test
    public void aForcedCallThatReachesTheStoreAgainChecksNow() throws Exception {
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        service.storeJson = null;
        service.listAvailableUpdates(true, null, true);
        Instant checkedAt = service.getLastUpdateTime();
        Thread.sleep(5);

        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        assertFalse(service.isStoreUnreachable());
        assertTrue(service.getLastUpdateTime().isAfter(checkedAt));
    }

    @Test
    public void aFailedStoreReadWithNoIndexYetLoadsTheBundledIndex() throws Exception {
        service.storeJson = null;
        service.refreshStoreIndex();
        assertTrue(storeIndex().size() > 1);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> storeIndex() throws Exception {
        return ((AtomicReference<Map<String, Object>>) field("storeModuleIndex").get(service)).get();
    }

    @SuppressWarnings("unchecked")
    private void setSnapshot(Map<String, String> updates, Instant checkedAt) throws Exception {
        AtomicReference<Object> reference = (AtomicReference<Object>) field("updatesSnapshot").get(service);
        Constructor<?> constructor = reference.get().getClass()
                .getDeclaredConstructor(Map.class, Instant.class, boolean.class, boolean.class);
        constructor.setAccessible(true);
        reference.set(constructor.newInstance(updates, checkedAt, false, false));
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
