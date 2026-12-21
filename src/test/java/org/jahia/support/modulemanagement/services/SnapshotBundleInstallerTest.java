package org.jahia.support.modulemanagement.services;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.osgi.framework.Version;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SnapshotBundleInstallerTest {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
    private static final String NAME = "org.example.sample";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private String root;
    private FakeOperations operations;
    private SnapshotBundleInstaller installer;

    /** Records the calls and holds the installed bundles as "symbolicName/version" keys. */
    private static final class FakeOperations implements SnapshotBundleInstaller.BundleOperations {
        private final Map<String, Map<Version, String>> installed = new HashMap<>();
        private final List<String> calls = new ArrayList<>();
        private final List<Integer> startLevels = new ArrayList<>();
        private final List<Boolean> ignoreChecks = new ArrayList<>();
        private String failingFile;

        void preinstall(String symbolicName, String version) {
            installed.computeIfAbsent(symbolicName, k -> new HashMap<>())
                    .put(Version.parseVersion(version), symbolicName + "/" + version);
        }

        @Override
        public Map<Version, String> installedVersions(String symbolicName) {
            return new HashMap<>(installed.getOrDefault(symbolicName, Collections.emptyMap()));
        }

        @Override
        public String install(Resource resource, Integer startLevel, boolean ignore) throws IOException {
            if (resource.getFilename() != null && resource.getFilename().equals(failingFile)) {
                throw new IOException("install refused");
            }
            String key = resource.getFilename();
            calls.add("install " + key);
            startLevels.add(startLevel);
            ignoreChecks.add(ignore);
            return key;
        }

        @Override
        public void start(String bundleKey) {
            calls.add("start " + bundleKey);
        }

        @Override
        public void uninstall(String bundleKey) {
            calls.add("uninstall " + bundleKey);
        }
    }

    @Before
    public void setUp() throws IOException {
        root = tmp.newFolder("module-import").toURI().toString();
        operations = new FakeOperations();
        installer = new SnapshotBundleInstaller(operations, SnapshotBundleInstaller::resolveLocation);
    }

    private static List<Map<String, Object>> parse(String yaml) throws IOException {
        return YAML.readValue(yaml, new TypeReference<List<Map<String, Object>>>() {
        });
    }

    /** Writes bundles/<name>-<version>.jar in the extraction folder and returns its location. */
    private String bundle(String symbolicName, String version) throws IOException {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Bundle-ManifestVersion", "2");
        attributes.putValue("Bundle-SymbolicName", symbolicName + ";singleton:=true");
        attributes.putValue("Bundle-Version", version);
        File jar = jarFile(symbolicName + "-" + version + ".jar");
        try (OutputStream out = new FileOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
            // the manifest is the whole bundle
        }
        return jar.toURI().toString();
    }

    private File jarFile(String fileName) throws IOException {
        File dir = new File(new File(java.net.URI.create(root)), "bundles");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        return new File(dir, fileName);
    }

    private SnapshotBundleInstaller.Result run(String yaml) throws IOException {
        return installer.install(SnapshotBundleInstaller.requests(parse(yaml)));
    }

    private static String entry(String operation, String location, String... options) {
        StringBuilder sb = new StringBuilder("- ").append(operation).append(":\n  - url: '").append(location).append("'\n");
        for (String option : options) {
            sb.append("  ").append(option).append('\n');
        }
        return sb.toString();
    }

    private void assertFails(String yaml) throws IOException {
        List<SnapshotBundleInstaller.BundleRequest> requests = SnapshotBundleInstaller.requests(parse(yaml));
        try {
            installer.install(requests);
            fail("expected the import to fail");
        } catch (IOException expected) {
            // the import answers an error
        }
    }

    @Test
    public void exportedEntryInstallsStartsAndRemovesOlderVersions() throws IOException {
        operations.preinstall(NAME, "0.9.0");
        String yaml = entry("installOrUpgradeBundle", bundle(NAME, "1.0.0"),
                "autoStart: true", "uninstallPreviousVersion: true", "ignoreChecks: false");

        SnapshotBundleInstaller.Result result = run(yaml);

        assertEquals(1, result.getDeployed());
        assertEquals(0, result.getSkipped());
        assertEquals(Arrays.asList("install " + NAME + "-1.0.0.jar", "start " + NAME + "-1.0.0.jar",
                "uninstall " + NAME + "/0.9.0"), operations.calls);
        assertEquals(Collections.singletonList(false), operations.ignoreChecks);
    }

    @Test
    public void installBundleStartsOnlyWhenAutoStartIsSet() throws IOException {
        run(entry("installBundle", bundle(NAME, "1.0.0")));
        assertEquals(Collections.singletonList("install " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void installAndStartBundleStartsTheBundle() throws IOException {
        run(entry("installAndStartBundle", bundle(NAME, "1.0.0")));
        assertEquals(Arrays.asList("install " + NAME + "-1.0.0.jar", "start " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void installBundleKeepsOlderVersionsUnlessAsked() throws IOException {
        operations.preinstall(NAME, "0.9.0");
        run(entry("installBundle", bundle(NAME, "1.0.0")));
        assertEquals(Collections.singletonList("install " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void installedReleaseVersionIsSkippedUnlessForced() throws IOException {
        operations.preinstall(NAME, "1.0.0");
        String location = bundle(NAME, "1.0.0");

        SnapshotBundleInstaller.Result skipped = run(entry("installOrUpgradeBundle", location, "autoStart: true"));
        assertEquals(0, skipped.getDeployed());
        assertEquals(1, skipped.getSkipped());
        assertTrue(operations.calls.isEmpty());

        SnapshotBundleInstaller.Result forced = run(entry("installBundle", location, "forceUpdate: true"));
        assertEquals(1, forced.getDeployed());
        assertEquals(Collections.singletonList("install " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void forcedRequestReinstallsAnInstalledReleaseOfTheArchive() throws IOException {
        operations.preinstall(NAME, "1.0.0");
        List<SnapshotBundleInstaller.BundleRequest> requests = SnapshotBundleInstaller.requests(
                parse(entry("installOrUpgradeBundle", bundle(NAME, "1.0.0"), "autoStart: true")));
        requests.replaceAll(SnapshotBundleInstaller.BundleRequest::forced);

        SnapshotBundleInstaller.Result result = installer.install(requests);

        assertEquals(1, result.getDeployed());
        assertEquals(Arrays.asList("install " + NAME + "-1.0.0.jar", "start " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void installedSnapshotVersionIsInstalledAgain() throws IOException {
        operations.preinstall(NAME, "1.0.0.SNAPSHOT");
        SnapshotBundleInstaller.Result result = run(entry("installBundle", bundle(NAME, "1.0.0.SNAPSHOT")));
        assertEquals(1, result.getDeployed());
    }

    @Test
    public void upgradeSkipsWhenAMoreRecentVersionIsInstalled() throws IOException {
        operations.preinstall(NAME, "2.0.0");
        SnapshotBundleInstaller.Result result = run(entry("installOrUpgradeBundle", bundle(NAME, "1.0.0")));
        assertEquals(0, result.getDeployed());
        assertEquals(1, result.getSkipped());
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void itemOptionsOverrideEntryOptions() throws IOException {
        String yaml = "- installBundle:\n"
                + "  - url: '" + bundle(NAME, "1.0.0") + "'\n"
                + "    startLevel: 90\n"
                + "    ignoreChecks: true\n"
                + "  - '" + bundle("org.example.other", "1.0.0") + "'\n"
                + "  startLevel: 80\n";

        run(yaml);

        assertEquals(Arrays.asList(90, 80), operations.startLevels);
        assertEquals(Arrays.asList(true, false), operations.ignoreChecks);
    }

    @Test
    public void failedInstallFailsTheImportAndStartsNothing() throws IOException {
        String first = bundle(NAME, "1.0.0");
        String second = bundle("org.example.other", "1.0.0");
        operations.failingFile = "org.example.other-1.0.0.jar";

        assertFails("- installBundle:\n  - '" + first + "'\n  - '" + second + "'\n  autoStart: true\n");

        assertEquals(Collections.singletonList("install " + NAME + "-1.0.0.jar"), operations.calls);
    }

    @Test
    public void fileWithoutBundleManifestFailsTheImport() throws IOException {
        File notABundle = jarFile("plain.jar");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(notABundle))) {
            zip.putNextEntry(new ZipEntry("readme.txt"));
            zip.write("text".getBytes());
            zip.closeEntry();
        }
        assertFails(entry("installBundle", notABundle.toURI().toString()));
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void missingFileFailsTheImport() throws IOException {
        assertFails(entry("installBundle", root + "bundles/absent-1.0.0.jar"));
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void scriptWithoutBundleFailsTheImport() throws IOException {
        assertFails("- installBundle:\n  autoStart: true\n");
    }

    @Test
    public void locationsOpenAsFileOrUrlResources() throws IOException {
        String location = bundle(NAME, "1.0.0");
        Resource file = SnapshotBundleInstaller.resolveLocation(location);
        assertTrue(file instanceof FileSystemResource);
        assertTrue(file.exists());

        Resource remote = SnapshotBundleInstaller.resolveLocation("https://store.example.com/sample-1.0.0.jar");
        assertTrue(remote instanceof UrlResource);
    }
}
