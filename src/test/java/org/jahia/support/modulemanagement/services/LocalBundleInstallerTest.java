package org.jahia.support.modulemanagement.services;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.osgi.framework.Version;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class LocalBundleInstallerTest {

    private static final String NAME = "org.example.uploaded";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private RecordingOperations operations;
    private LocalBundleInstaller installer;

    /** Records the calls and holds the installed bundles as "symbolicName/version" keys. */
    private static final class RecordingOperations implements SnapshotBundleInstaller.BundleOperations {
        private final Map<String, Map<Version, String>> installed = new HashMap<>();
        private final List<String> calls = new ArrayList<>();
        private final List<Boolean> ignoreChecks = new ArrayList<>();
        private boolean refuseInstall;

        void preinstall(String version) {
            installed.computeIfAbsent(NAME, k -> new HashMap<>())
                    .put(Version.parseVersion(version), NAME + "/" + version);
        }

        @Override
        public Map<Version, String> installedVersions(String symbolicName) {
            return new HashMap<>(installed.getOrDefault(symbolicName, Collections.emptyMap()));
        }

        @Override
        public String install(Resource resource, Integer startLevel, boolean ignore) throws IOException {
            if (refuseInstall) {
                throw new IOException("Submitted package is not a valid Jahia module");
            }
            calls.add("install " + resource.getFilename());
            ignoreChecks.add(ignore);
            return resource.getFilename();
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
    public void setUp() {
        operations = new RecordingOperations();
        installer = new LocalBundleInstaller(operations);
    }

    private File bundle(String version) throws IOException {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Bundle-ManifestVersion", "2");
        attributes.putValue("Bundle-SymbolicName", NAME);
        attributes.putValue("Bundle-Version", version);
        attributes.putValue("Jahia-Module-Type", "module");
        File jar = new File(tmp.getRoot(), "module-upload-" + version + ".jar");
        try (OutputStream out = new FileOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
            // the manifest is the whole bundle
        }
        return jar;
    }

    private static void assertFails(ThrowingRunnable action) {
        try {
            action.run();
            fail("expected an install error");
        } catch (IOException expected) {
            // the caller answers an error
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws IOException;
    }

    @Test
    public void uploadInstallsStartsAndRemovesOlderVersions() throws IOException {
        operations.preinstall("1.0.0");
        File jar = bundle("1.1.0");

        SnapshotBundleInstaller.Result result = installer.installUpload(jar, false);

        assertEquals(1, result.getDeployed());
        assertEquals(Arrays.asList("install " + jar.getName(), "start " + jar.getName(),
                "uninstall " + NAME + "/1.0.0"), operations.calls);
        assertEquals(Collections.singletonList(false), operations.ignoreChecks);
    }

    @Test
    public void uploadOfAnInstalledReleaseInstallsNothing() throws IOException {
        operations.preinstall("1.0.0");

        SnapshotBundleInstaller.Result result = installer.installUpload(bundle("1.0.0"), false);

        assertEquals(0, result.getDeployed());
        assertEquals(1, result.getSkipped());
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void uploadOfAnOlderVersionInstallsNothing() throws IOException {
        operations.preinstall("2.0.0");

        SnapshotBundleInstaller.Result result = installer.installUpload(bundle("1.0.0"), false);

        assertEquals(0, result.getDeployed());
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void forcedUploadOfAnInstalledReleaseReinstallsIt() throws IOException {
        operations.preinstall("1.0.0");
        File jar = bundle("1.0.0");

        SnapshotBundleInstaller.Result result = installer.installUpload(jar, true);

        assertEquals(1, result.getDeployed());
        assertEquals(0, result.getSkipped());
        assertEquals(Arrays.asList("install " + jar.getName(), "start " + jar.getName()), operations.calls);
    }

    @Test
    public void forcedUploadOfAnOlderVersionInstallsNothing() throws IOException {
        operations.preinstall("2.0.0");

        SnapshotBundleInstaller.Result result = installer.installUpload(bundle("1.0.0"), true);

        assertEquals(0, result.getDeployed());
        assertEquals(1, result.getSkipped());
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void uploadAnswersAnErrorWhenTheModuleManagerRefusesTheBundle() throws IOException {
        File jar = bundle("1.0.0");
        operations.refuseInstall = true;

        assertFails(() -> installer.installUpload(jar, false));
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void storedVersionInstallsWithChecksSkippedStartsAndKeepsOtherVersions() throws IOException {
        operations.preinstall("2.0.0");
        operations.preinstall("0.9.0");
        File jar = bundle("1.0.0");

        SnapshotBundleInstaller.Result result = installer.installStoredVersion(jar);

        assertEquals(1, result.getDeployed());
        assertEquals(Arrays.asList("install " + jar.getName(), "start " + jar.getName()), operations.calls);
        assertEquals(Collections.singletonList(true), operations.ignoreChecks);
    }

    @Test
    public void storedVersionAnswersAnErrorWhenTheModuleManagerRefusesTheBundle() throws IOException {
        File jar = bundle("1.0.0");
        operations.refuseInstall = true;

        assertFails(() -> installer.installStoredVersion(jar));
    }

    @Test
    public void missingFileAnswersAnError() {
        File absent = new File(tmp.getRoot(), "absent.jar");

        assertFails(() -> installer.installUpload(absent, false));
        assertTrue(operations.calls.isEmpty());
    }

    @Test
    public void jarFileOpensAsAFileResource() throws IOException {
        Resource resource = LocalBundleInstaller.open(bundle("1.0.0"));

        assertTrue(resource instanceof FileSystemResource);
    }

    @Test
    public void packageAnswersAnErrorWithoutTheJavascriptModulesEngine() throws IOException {
        File tgz = tmp.newFile("module-upload-1.tgz");
        // The JavaScript modules engine registers the js: scheme inside Jahia. A plain JVM has no
        // handler for it, so opening the package answers an error and nothing is installed.
        assertFails(() -> installer.installUpload(tgz, false));
        assertTrue(operations.calls.isEmpty());
    }
}
