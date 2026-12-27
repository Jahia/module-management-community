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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

    private static final Instant CHECK_TIME = Instant.parse("2026-12-01T10:00:00Z");
    private static final String PLAIN_BUNDLE_UPDATE = "org.example.plain/1.0.0 : 1.1.0";
    /** An update that only the result of an earlier check holds. */
    private static final String KEPT_UPDATE = "org.example.kept/1.0.0 : 2.0.0";
    /** A store index of one module, which no other index of the test holds. */
    private static final String ONE_MODULE_STORE_INDEX = "[{\"modules\": [{\"jcrprimarytype\": \"jnt:forgeModule\","
            + " \"name\": \"only-in-the-last-read\", \"groupId\": \"org.example\", \"versions\": [{\"version\": \"2.0.0\","
            + " \"downloadUrl\": \"https://store.jahia.com/modules/mavenproxy/store/org/example/only-in-the-last-read/2.0.0/only-in-the-last-read-2.0.0.jar\"}]}]}]";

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
        Clock checkClock = Clock.fixed(CHECK_TIME, ZoneOffset.UTC);
        service.clock = checkClock;
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        Instant checkedAt = service.getLastUpdateTime();
        assertNotNull(checkedAt);
        assertFalse(service.isStoreUnreachable());
        service.clock = Clock.offset(checkClock, Duration.ofMinutes(1));

        service.storeJson = null;
        service.listAvailableUpdates(true, null, true);
        assertEquals(2, service.storeIndexReads);
        assertEquals("the index of the last read, not the bundled one",
                Collections.singleton("org.example:only-in-the-last-read"), storeIndex().keySet());
        assertEquals(checkedAt, service.getLastUpdateTime());
        assertTrue(service.isStoreUnreachable());
    }

    @Test
    public void theCheckOfAFailedStoreReadAnswersTheNextCallsPastTheTwoHours() throws Exception {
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
        Clock checkClock = Clock.fixed(CHECK_TIME, ZoneOffset.UTC);
        service.clock = checkClock;
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.listAvailableUpdates(true, null, true);
        service.storeJson = null;
        service.listAvailableUpdates(true, null, true);
        Instant checkedAt = service.getLastUpdateTime();
        service.clock = Clock.offset(checkClock, Duration.ofMinutes(1));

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

    @Test
    public void aServerThatNeverReadTheStoreKeepsCheckingWithTheBundledIndex() throws Exception {
        service.storeJson = null;
        service.clock = Clock.fixed(CHECK_TIME, ZoneOffset.UTC);
        assertFalse(service.refreshStoreIndex());
        service.listAvailableUpdates(true, null, false);

        Instant threeDaysLater = CHECK_TIME.plus(Duration.ofDays(3));
        service.clock = Clock.fixed(threeDaysLater, ZoneOffset.UTC);
        service.listAvailableUpdates(true, null, false);

        assertFalse("the updates of the bundled index still show", service.isStoreUnreachableTooLong());
        assertEquals(threeDaysLater, service.getLastUpdateTime());
        assertEquals("no page load waits for the store", 1, service.storeIndexReads);
    }

    @Test
    public void aResultOfAnUnreachableStoreYoungerThanADayAnswersWithoutReadingTheStore() throws Exception {
        Instant checkedAt = CHECK_TIME;
        readOneModuleIndex();
        setSnapshot(Collections.singletonMap(KEPT_UPDATE, "url"), checkedAt, true);
        service.storeJson = null;
        service.clock = Clock.fixed(checkedAt.plus(Duration.ofHours(23)), ZoneOffset.UTC);

        assertEquals(Collections.singleton(KEPT_UPDATE), service.listAvailableUpdates(true, null, false));
        assertEquals(0, service.storeIndexReads);
        assertTrue(service.isStoreUnreachable());
        assertFalse(service.isStoreUnreachableTooLong());
        assertEquals(checkedAt, service.getLastUpdateTime());
    }

    @Test
    public void aForcedCallWithTheStoreUnreachableAndNoEarlierCheckChecksWithTheKeptIndexNow() throws Exception {
        // A read of the store that works empties the cache: no earlier check has a time
        readOneModuleIndex();
        service.storeJson = null;
        Instant now = CHECK_TIME;
        service.clock = Clock.fixed(now, ZoneOffset.UTC);

        service.listAvailableUpdates(true, null, true);
        assertTrue(service.isStoreUnreachable());
        assertFalse("the store may have been down for a few seconds", service.isStoreUnreachableTooLong());
        assertEquals(now, service.getLastUpdateTime());

        service.clock = Clock.fixed(now.plus(Duration.ofMinutes(1)), ZoneOffset.UTC);
        service.listAvailableUpdates(true, null, true);
        assertFalse(service.isStoreUnreachableTooLong());
        assertEquals("the next failed read keeps the time of this check", now, service.getLastUpdateTime());
    }

    @Test
    public void aResultOfAnUnreachableStoreOlderThanADayShowsNoUpdateWhileTheStoreIsDown() throws Exception {
        Instant checkedAt = CHECK_TIME;
        readOneModuleIndex();
        setSnapshot(Collections.singletonMap(KEPT_UPDATE, "url"), checkedAt, true);
        service.storeJson = null;
        service.clock = Clock.fixed(checkedAt.plus(Duration.ofHours(25)), ZoneOffset.UTC);

        assertTrue(service.listAvailableUpdates(true, null, false).isEmpty());
        assertEquals("the call tries the store again", 1, service.storeIndexReads);
        assertTrue(service.isStoreUnreachable());
        assertTrue(service.isStoreUnreachableTooLong());

        assertTrue(service.listAvailableUpdates(true, null, false).isEmpty());
        assertTrue(service.listAvailableUpdates(true, null, true).isEmpty());
        assertTrue(service.isStoreUnreachableTooLong());
    }

    @Test
    public void aResultOfAnUnreachableStoreOlderThanADayGivesWayToAFreshCheckWhenTheStoreIsBack() throws Exception {
        Instant checkedAt = CHECK_TIME;
        readOneModuleIndex();
        setSnapshot(Collections.singletonMap(KEPT_UPDATE, "url"), checkedAt, true);
        service.storeJson = ONE_MODULE_STORE_INDEX;
        Instant now = checkedAt.plus(Duration.ofHours(25));
        service.clock = Clock.fixed(now, ZoneOffset.UTC);

        assertFalse(service.listAvailableUpdates(true, null, false).contains(KEPT_UPDATE));
        assertEquals(1, service.storeIndexReads);
        assertFalse(service.isStoreUnreachable());
        assertFalse(service.isStoreUnreachableTooLong());
        assertEquals(now, service.getLastUpdateTime());
    }

    @Test
    public void theBackgroundRefreshAgesTheResultLikeAForcedCall() throws Exception {
        Instant checkedAt = CHECK_TIME;
        readOneModuleIndex();
        setSnapshot(Collections.singletonMap(KEPT_UPDATE, "url"), checkedAt, false);
        service.storeJson = null;
        service.clock = Clock.fixed(checkedAt.plus(Duration.ofHours(3)), ZoneOffset.UTC);
        service.refreshStoreIndex();
        assertTrue(service.isStoreUnreachable());
        assertEquals(Collections.singleton(KEPT_UPDATE), service.listAvailableUpdates(true, null, false));

        service.clock = Clock.fixed(checkedAt.plus(Duration.ofHours(25)), ZoneOffset.UTC);
        service.refreshStoreIndex();
        assertTrue(service.isStoreUnreachableTooLong());
        assertTrue(service.listAvailableUpdates(true, null, false).isEmpty());
    }

    /** A first read of the store, as at the start of the server: the bundled index then plays no part. */
    private void readOneModuleIndex() {
        service.storeJson = ONE_MODULE_STORE_INDEX;
        service.refreshStoreIndex();
        service.storeIndexReads = 0;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> storeIndex() throws Exception {
        return ((AtomicReference<Map<String, Object>>) field("storeModuleIndex").get(service)).get();
    }

    private void setSnapshot(Map<String, String> updates, Instant checkedAt) throws Exception {
        setSnapshot(updates, checkedAt, false);
    }

    @SuppressWarnings("unchecked")
    private void setSnapshot(Map<String, String> updates, Instant checkedAt, boolean storeUnreachable) throws Exception {
        AtomicReference<Object> reference = (AtomicReference<Object>) field("updatesSnapshot").get(service);
        Constructor<?> constructor = reference.get().getClass()
                .getDeclaredConstructor(Map.class, Instant.class, boolean.class, boolean.class);
        constructor.setAccessible(true);
        reference.set(constructor.newInstance(updates, checkedAt, false, storeUnreachable));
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
