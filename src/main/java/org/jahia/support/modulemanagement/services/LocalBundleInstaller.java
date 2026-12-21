package org.jahia.support.modulemanagement.services;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;

import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Installs one bundle file of the server, an uploaded module or a version read back from the
 * module store, through the module manager.
 *
 * <p>A {@code .jar} file is installed as it is. A {@code .tgz} JavaScript module package is opened
 * through the {@code js:} URL scheme of the JavaScript modules engine, which turns the package
 * into a bundle. Any failure is reported as an {@link IOException}.</p>
 */
final class LocalBundleInstaller {

    static final String TGZ_EXTENSION = ".tgz";
    static final String JS_SCHEME_PREFIX = "js:";

    private static final String AUTO_START = "autoStart";
    private static final String IGNORE_CHECKS = "ignoreChecks";
    private static final String UNINSTALL_PREVIOUS_VERSION = "uninstallPreviousVersion";

    private final SnapshotBundleInstaller.BundleOperations operations;

    LocalBundleInstaller(SnapshotBundleInstaller.BundleOperations operations) {
        this.operations = operations;
    }

    /**
     * Installs an uploaded module as {@code installOrUpgradeBundle} does: starts it, removes its
     * older versions, and skips it when the same release or a more recent version is installed.
     * With {@code forceUpdate}, the same release is reinstalled, as the provisioning option does;
     * a more recent installed version still skips it.
     */
    SnapshotBundleInstaller.Result installUpload(File file, boolean forceUpdate) throws IOException {
        Map<String, Object> options = new HashMap<>();
        options.put(AUTO_START, Boolean.TRUE);
        options.put(UNINSTALL_PREVIOUS_VERSION, Boolean.TRUE);
        if (forceUpdate) {
            options.put(SnapshotBundleInstaller.FORCE_UPDATE, Boolean.TRUE);
        }
        return install(file, SnapshotBundleInstaller.INSTALL_OR_UPGRADE_BUNDLE, options);
    }

    /**
     * Installs a stored version as {@code installBundle} does, with the module checks skipped,
     * and starts it. The caller removes the other versions once this version is installed.
     */
    SnapshotBundleInstaller.Result installStoredVersion(File file) throws IOException {
        Map<String, Object> options = new HashMap<>();
        options.put(AUTO_START, Boolean.TRUE);
        options.put(IGNORE_CHECKS, Boolean.TRUE);
        return install(file, SnapshotBundleInstaller.INSTALL_BUNDLE, options);
    }

    private SnapshotBundleInstaller.Result install(File file, String operation, Map<String, Object> options)
            throws IOException {
        String location = file.toURI().toString();
        SnapshotBundleInstaller installer = new SnapshotBundleInstaller(operations, ignored -> open(file));
        return installer.install(Collections.singletonList(
                new SnapshotBundleInstaller.BundleRequest(location, operation, options)));
    }

    /** Opens a bundle file of the server, a {@code .tgz} package through the {@code js:} scheme. */
    static Resource open(File file) throws IOException {
        if (!file.isFile()) {
            throw new IOException("Bundle file not found: " + file.getName());
        }
        if (!file.getName().toLowerCase().endsWith(TGZ_EXTENSION)) {
            return new FileSystemResource(file);
        }
        try {
            return new UrlResource(JS_SCHEME_PREFIX + file.toURI());
        } catch (MalformedURLException e) {
            throw new IOException("JavaScript module packages need the JavaScript modules engine", e);
        }
    }
}
