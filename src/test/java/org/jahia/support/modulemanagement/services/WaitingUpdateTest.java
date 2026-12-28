package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;

/**
 * An update that waits for the start of the cluster is a script with the suffix .skipped, which Jahia ignores: the
 * module starts it when it removes the suffix. The folder also keeps the scripts that already ran.
 */
public class WaitingUpdateTest {

    private static final String JCONTENT = "jcontent/3.7.0 : 3.7.1";
    private static final String SITEMAP = "sitemap/4.0.0 : 4.1.0";
    private static final String STARTED = "module-management-community-" + LocalDate.now() + ".clusterSynchronized.yaml";

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    private final ClusterWideUpdateOnStartup clusterStart = new ClusterWideUpdateOnStartup();
    private Path folder;

    @Before
    public void setUp() {
        folder = temporaryFolder.getRoot().toPath();
        clusterStart.readExcludedModules("org.apache.karaf");
    }

    @Test
    public void aWaitingUpdateStarts() throws IOException {
        waiting("2026-12-20", JCONTENT);
        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(STARTED), scripts());
    }

    @Test
    public void aScriptThatAlreadyRanDoesNotRunAgain() throws IOException {
        String older = "module-management-community-2026-12-01-030000-000.yaml.installed";
        script(older, SITEMAP);
        waiting("2026-12-20", JCONTENT);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(older, STARTED), scripts());
        assertEquals("the waiting script runs", scriptOf(JCONTENT), Files.readString(folder.resolve(STARTED)));
    }

    @Test
    public void aWaitingUpdateOfAModuleExcludedSinceIsDropped() throws IOException {
        clusterStart.readExcludedModules("org.apache.karaf, jcontent");
        waiting("2026-12-20", SITEMAP, JCONTENT);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void theMostRecentWaitingUpdateStartsAndTheOthersWait() throws IOException {
        waiting("2026-06-01", JCONTENT);
        waiting("2026-12-20", SITEMAP);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(waitingName("2026-06-01"), STARTED), scripts());
        assertEquals(scriptOf(SITEMAP), Files.readString(folder.resolve(STARTED)));
    }

    @Test
    public void anEntryWithAVersionExcludesThatInstalledVersion() throws IOException {
        clusterStart.readExcludedModules("jcontent/3\\.7\\.0");
        waiting("2026-12-20", JCONTENT);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void theNextWaitingUpdateStartsWhenTheFirstOneIsDropped() throws IOException {
        clusterStart.readExcludedModules("jcontent");
        waiting("2026-12-19", SITEMAP);
        waiting("2026-12-20", JCONTENT);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(dropped("2026-12-20"), STARTED), scripts());
        assertEquals(scriptOf(SITEMAP), Files.readString(folder.resolve(STARTED)));
    }

    @Test
    public void anInvalidExcludedModuleDropsEveryWaitingUpdate() throws IOException {
        clusterStart.readExcludedModules("*jcontent");
        waiting("2026-12-19", JCONTENT);
        waiting("2026-12-20", SITEMAP);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(dropped("2026-12-19"), dropped("2026-12-20")), scripts());
    }

    @Test
    public void aWaitingScriptThatNamesNoModuleIsDropped() throws IOException {
        Files.writeString(folder.resolve("module-management-community-2026-12-20.clusterSynchronized.yaml.skipped"),
                "- installOrUpgradeBundle: 'mvn:org.jahia.modules/jcontent/3.7.1'\n");
        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(dropped("2026-12-20")), scripts());
    }

    @Test
    public void nothingStartsWithoutAWaitingUpdate() throws IOException {
        clusterStart.startWaitingUpdate(folder.resolve("missing"));
        String installed = "module-management-community-2026-12-01.clusterSynchronized.yaml.installed";
        script(installed, JCONTENT);

        clusterStart.startWaitingUpdate(folder);
        assertEquals(List.of(installed), scripts());
    }

    private void waiting(String date, String... updates) throws IOException {
        script(waitingName(date), updates);
    }

    private static String waitingName(String date) {
        return "module-management-community-" + date + ".clusterSynchronized.yaml.skipped";
    }

    private static String dropped(String date) {
        return "module-management-community-" + date + ".clusterSynchronized.yaml.failed";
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
