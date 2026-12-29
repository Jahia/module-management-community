package org.jahia.support.modulemanagement.services;

import org.jahia.osgi.FrameworkService;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.osgi.framework.Filter;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.InvalidSyntaxException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * An update that waits for the next start of Jahia is a script with the suffix .skipped, which Jahia ignores: the
 * module starts it when it removes the suffix. The folder also keeps the scripts that already ran.
 */
public class WaitingUpdateTest {

    private static final String JCONTENT = "jcontent/3.7.0 : 3.7.1";
    private static final String SITEMAP = "sitemap/4.0.0 : 4.1.0";
    /** The name that 1.2.0 and older versions gave: a date without a time. */
    private static final String OLD_NAME = "module-management-community-2026-03-01.clusterSynchronized.yaml.skipped";
    private static final Set<String> INSTALLED = Set.of("jcontent", "sitemap");

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    private final ClusterWideUpdateOnStartup jahiaStart = new ClusterWideUpdateOnStartup();
    private Path folder;

    @Before
    public void setUp() {
        folder = temporaryFolder.getRoot().toPath();
        jahiaStart.readExcludedModules("org.apache.karaf");
    }

    @Test
    public void aWaitingUpdateStarts() throws IOException {
        waiting("2026-12-20", JCONTENT);
        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(started("2026-12-20")), scripts());
    }

    @Test
    public void aScriptThatAlreadyRanDoesNotRunAgain() throws IOException {
        String older = "module-management-community-2026-12-01-030000-000.yaml.installed";
        script(older, SITEMAP);
        waiting("2026-12-20", JCONTENT);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(older, started("2026-12-20")), scripts());
    }

    @Test
    public void aWaitingUpdateOfAModuleExcludedSinceIsDropped() throws IOException {
        jahiaStart.readExcludedModules("org.apache.karaf, jcontent");
        waiting("2026-12-20", SITEMAP, JCONTENT);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void everyWaitingUpdateStarts() throws IOException {
        waiting("2026-06-01", JCONTENT);
        waiting("2026-12-20", SITEMAP);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(started("2026-06-01"), started("2026-12-20")), scripts());
        assertEquals(scriptOf(SITEMAP), Files.readString(folder.resolve(started("2026-12-20"))));
    }

    @Test
    public void twoUpdatesOfTheSameDayBothWaitAndStart() throws IOException {
        LocalDateTime click = LocalDateTime.of(2026, 12, 20, 10, 30, 15);
        String first = ModuleManagementCommunityServiceImpl.waitingScriptFilename(click);
        String second = ModuleManagementCommunityServiceImpl.waitingScriptFilename(click.plusSeconds(2));
        script(first, JCONTENT);
        script(second, SITEMAP);
        assertEquals("Jahia ignores them until the next start", List.of(first, second), scripts());

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of("module-management-community-2026-12-20-103015-000.clusterSynchronized.yaml",
                "module-management-community-2026-12-20-103017-000.clusterSynchronized.yaml"), scripts());
    }

    @Test
    public void anUpdateThatAnOlderVersionLeftIsDropped() throws IOException {
        script(OLD_NAME, JCONTENT);
        waiting("2026-12-20", SITEMAP);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(started("2026-12-20"), OLD_NAME.replace(".skipped", ".failed")).stream().sorted().collect(Collectors.toList()), scripts());
    }

    @Test
    public void aWaitingUpdateOfAModuleRemovedSinceIsDropped() throws IOException {
        waiting("2026-06-01", JCONTENT, "legacy-default-components/1.0.0 : 1.3.0");
        waiting("2026-12-20", SITEMAP);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(dropped("2026-06-01"), started("2026-12-20")), scripts());
    }

    @Test
    public void anEntryWithAVersionExcludesThatInstalledVersion() throws IOException {
        jahiaStart.readExcludedModules("jcontent/3\\.7\\.0");
        waiting("2026-12-20", JCONTENT);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void aDroppedUpdateKeepsTheOthers() throws IOException {
        jahiaStart.readExcludedModules("jcontent");
        waiting("2026-12-19", SITEMAP);
        waiting("2026-12-20", JCONTENT);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(started("2026-12-19"), dropped("2026-12-20")), scripts());
    }

    @Test
    public void aScriptThatCannotBeReadKeepsTheOthers() throws IOException {
        Files.createDirectory(folder.resolve(waitingName("2026-12-19")));
        waiting("2026-12-20", SITEMAP);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(waitingName("2026-12-19"), started("2026-12-20")), scripts());
    }

    @Test
    public void anInvalidExcludedModuleDropsEveryWaitingUpdate() throws IOException {
        jahiaStart.readExcludedModules("*jcontent");
        waiting("2026-12-19", JCONTENT);
        waiting("2026-12-20", SITEMAP);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(dropped("2026-12-19"), dropped("2026-12-20")), scripts());
    }

    @Test
    public void aWaitingScriptThatNamesNoModuleIsDropped() throws IOException {
        Files.writeString(folder.resolve(waitingName("2026-12-20")),
                "- installOrUpgradeBundle: 'mvn:org.jahia.modules/jcontent/3.7.1'\n");
        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void nothingStartsWithoutAWaitingUpdate() throws IOException {
        jahiaStart.startWaitingUpdates(folder.resolve("missing"), INSTALLED);
        String installed = "module-management-community-2026-12-01.clusterSynchronized.yaml.installed";
        script(installed, JCONTENT);

        jahiaStart.startWaitingUpdates(folder, INSTALLED);
        assertEquals(List.of(installed), scripts());
    }

    @Test
    public void bothEndsOfStartReachTheComponent() throws InvalidSyntaxException {
        Filter filter = FrameworkUtil.createFilter(ClusterWideUpdateOnStartup.STARTS);
        assertTrue(filter.matches(Map.of("type", FrameworkService.EVENT_TYPE_CLUSTER_STARTED)));
        assertTrue(filter.matches(Map.of("type", FrameworkService.EVENT_TYPE_FINAL_START_LEVEL_REACHED)));
        assertFalse(filter.matches(Map.of("type", FrameworkService.EVENT_TYPE_SPRING_BRIDGE_STARTED)));
    }

    @Test
    public void aSingleServerStartsTheUpdateAtTheEndOfItsOwnStart() {
        assertTrue(ClusterWideUpdateOnStartup.isEndOfStart(FrameworkService.EVENT_TYPE_FINAL_START_LEVEL_REACHED, false));
        assertFalse(ClusterWideUpdateOnStartup.isEndOfStart(FrameworkService.EVENT_TYPE_CLUSTER_STARTED, false));
    }

    @Test
    public void aClusterStartsTheUpdateOnceItsNodesAreInSync() {
        assertTrue(ClusterWideUpdateOnStartup.isEndOfStart(FrameworkService.EVENT_TYPE_CLUSTER_STARTED, true));
        assertFalse("the node did not join the cluster yet",
                ClusterWideUpdateOnStartup.isEndOfStart(FrameworkService.EVENT_TYPE_FINAL_START_LEVEL_REACHED, true));
    }

    private void waiting(String date, String... updates) throws IOException {
        script(waitingName(date), updates);
    }

    private static String waitingName(String date) {
        return "module-management-community-" + date + "-103015-000.clusterSynchronized.yaml.skipped";
    }

    private static String started(String date) {
        return "module-management-community-" + date + "-103015-000.clusterSynchronized.yaml";
    }

    private static String dropped(String date) {
        return "module-management-community-" + date + "-103015-000.clusterSynchronized.yaml.failed";
    }

    private void script(String name, String... updates) throws IOException {
        Files.writeString(folder.resolve(name), scriptOf(updates), StandardCharsets.UTF_8);
    }

    /** The script that the module writes for these updates. */
    private static String scriptOf(String... updates) {
        return ModuleManagementCommunityServiceImpl.buildUpdateScript(new LinkedHashSet<>(List.of(updates)),
                Collections.emptyMap(), update -> 80, 80, true, true);
    }

    private List<String> scripts() throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }
}
