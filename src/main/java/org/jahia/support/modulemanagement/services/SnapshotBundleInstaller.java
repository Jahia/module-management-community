package org.jahia.support.modulemanagement.services;

import org.osgi.framework.Version;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarInputStream;
import java.util.jar.Manifest;

/**
 * Installs the bundles of a checked snapshot script through the module manager.
 *
 * <p>Follows the provisioning semantics of the three install entries: a bundle whose version is
 * already installed is skipped unless {@code forceUpdate} is set; {@code installOrUpgradeBundle}
 * skips a bundle when a more recent version is installed and removes the older versions;
 * {@code autoStart} (implied by {@code installAndStartBundle}) starts the bundle once every bundle
 * of the script is installed. Any install failure is reported as an {@link IOException}.</p>
 */
final class SnapshotBundleInstaller {

    static final String INSTALL_BUNDLE = "installBundle";
    static final String INSTALL_AND_START_BUNDLE = "installAndStartBundle";
    static final String INSTALL_OR_UPGRADE_BUNDLE = "installOrUpgradeBundle";
    static final String FORCE_UPDATE = "forceUpdate";

    private static final String URL = "url";
    private static final String AUTO_START = "autoStart";
    private static final String START_LEVEL = "startLevel";
    private static final String IGNORE_CHECKS = "ignoreChecks";
    private static final String UNINSTALL_PREVIOUS_VERSION = "uninstallPreviousVersion";
    private static final String MVN_PREFIX = "mvn:";
    private static final String HTTPS_PREFIX = "https:";
    private static final String SNAPSHOT = "SNAPSHOT";

    /** The bundle operations the installer needs from the platform. */
    interface BundleOperations {
        /** Installed versions of {@code symbolicName}, each mapped to its bundle key. */
        Map<Version, String> installedVersions(String symbolicName);

        /** Installs without starting and returns the key of the installed bundle. */
        String install(Resource resource, Integer startLevel, boolean ignoreChecks) throws IOException;

        void start(String bundleKey) throws IOException;

        void uninstall(String bundleKey) throws IOException;
    }

    /** Opens the bundle that a script location names. */
    interface ResourceResolver {
        Resource resolve(String location) throws IOException;
    }

    /** One bundle of the script, with the options that apply to it. */
    static final class BundleRequest {
        private final String location;
        private final String operation;
        private final Map<String, Object> options;

        BundleRequest(String location, String operation, Map<String, Object> options) {
            this.location = location;
            this.operation = operation;
            this.options = Collections.unmodifiableMap(new HashMap<>(options));
        }

        String getLocation() {
            return location;
        }

        String getOperation() {
            return operation;
        }

        boolean isSet(String option) {
            return Boolean.TRUE.equals(options.get(option));
        }

        Integer getStartLevel() {
            Object value = options.get(START_LEVEL);
            return value instanceof Number ? ((Number) value).intValue() : null;
        }

        boolean isUpgrade() {
            return INSTALL_OR_UPGRADE_BUNDLE.equals(operation);
        }

        boolean isStartRequested() {
            return INSTALL_AND_START_BUNDLE.equals(operation) || isSet(AUTO_START);
        }

        boolean isUninstallPreviousRequested() {
            return isUpgrade() || isSet(UNINSTALL_PREVIOUS_VERSION);
        }

        /** This request with {@code forceUpdate} set. */
        BundleRequest forced() {
            Map<String, Object> forcedOptions = new HashMap<>(options);
            forcedOptions.put(FORCE_UPDATE, Boolean.TRUE);
            return new BundleRequest(location, operation, forcedOptions);
        }
    }

    /** Counts of one import. */
    static final class Result {
        private final int deployed;
        private final int skipped;

        Result(int deployed, int skipped) {
            this.deployed = deployed;
            this.skipped = skipped;
        }

        int getDeployed() {
            return deployed;
        }

        int getSkipped() {
            return skipped;
        }
    }

    private static final class BundleId {
        private final String symbolicName;
        private final Version version;

        private BundleId(String symbolicName, Version version) {
            this.symbolicName = symbolicName;
            this.version = version;
        }
    }

    private final BundleOperations operations;
    private final ResourceResolver resolver;

    SnapshotBundleInstaller(BundleOperations operations, ResourceResolver resolver) {
        this.operations = operations;
        this.resolver = resolver;
    }

    /**
     * Lists the bundles of a script that {@link SnapshotScriptValidator} accepted, in script order.
     * Options of an item override the options of its entry.
     */
    static List<BundleRequest> requests(List<Map<String, Object>> script) {
        List<BundleRequest> requests = new ArrayList<>();
        for (Map<String, Object> entry : script) {
            Map<String, Object> entryOptions = new HashMap<>(entry);
            entryOptions.keySet().removeAll(List.of(INSTALL_BUNDLE, INSTALL_AND_START_BUNDLE, INSTALL_OR_UPGRADE_BUNDLE));
            for (String operation : List.of(INSTALL_BUNDLE, INSTALL_AND_START_BUNDLE, INSTALL_OR_UPGRADE_BUNDLE)) {
                addRequests(requests, operation, entry.get(operation), entryOptions);
            }
        }
        return requests;
    }

    private static void addRequests(List<BundleRequest> requests, String operation, Object value,
                                    Map<String, Object> entryOptions) {
        if (value instanceof String) {
            requests.add(new BundleRequest((String) value, operation, entryOptions));
        } else if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item instanceof Map) {
                    Map<String, Object> options = new HashMap<>(entryOptions);
                    ((Map<?, ?>) item).forEach((key, option) -> options.put(String.valueOf(key), option));
                    requests.add(new BundleRequest(String.valueOf(options.remove(URL)), operation, options));
                } else {
                    requests.add(new BundleRequest(String.valueOf(item), operation, entryOptions));
                }
            }
        }
    }

    /**
     * Opens a location accepted by {@link SnapshotScriptValidator}: an {@code mvn:} coordinate, an
     * {@code https:} URL, or a {@code file:} URI inside the extraction directory.
     */
    static Resource resolveLocation(String location) throws IOException {
        if (location.startsWith(MVN_PREFIX) || location.startsWith(HTTPS_PREFIX)) {
            return new UrlResource(location);
        }
        try {
            return new FileSystemResource(new java.io.File(URI.create(location)));
        } catch (IllegalArgumentException e) {
            throw new IOException("Cannot read bundle location " + location, e);
        }
    }

    /** Installs every bundle, then starts the requested ones, then removes the replaced versions. */
    Result install(List<BundleRequest> requests) throws IOException {
        if (requests.isEmpty()) {
            throw new IOException("Imported provisioning script does not name any bundle");
        }
        Map<String, BundleRequest> toStart = new LinkedHashMap<>();
        List<String> toUninstall = new ArrayList<>();
        int deployed = 0;
        int skipped = 0;
        for (BundleRequest request : requests) {
            Resource resource = resolver.resolve(request.getLocation());
            BundleId id = readBundleId(resource, request.getLocation());
            Map<Version, String> installed = operations.installedVersions(id.symbolicName);
            if (isSkipped(request, id, installed)) {
                skipped++;
                continue;
            }
            String key = operations.install(resource, request.getStartLevel(), request.isSet(IGNORE_CHECKS));
            deployed++;
            if (request.isStartRequested()) {
                toStart.put(key, request);
            }
            if (request.isUninstallPreviousRequested()) {
                installed.forEach((version, oldKey) -> {
                    if (version.compareTo(id.version) < 0) {
                        toUninstall.add(oldKey);
                    }
                });
            }
        }
        for (String key : toStart.keySet()) {
            operations.start(key);
        }
        for (String key : toUninstall) {
            operations.uninstall(key);
        }
        return new Result(deployed, skipped);
    }

    private static boolean isSkipped(BundleRequest request, BundleId id, Map<Version, String> installed) {
        boolean releaseAlreadyInstalled = installed.containsKey(id.version)
                && !id.version.getQualifier().endsWith(SNAPSHOT);
        if (!request.isSet(FORCE_UPDATE) && releaseAlreadyInstalled) {
            return true;
        }
        return request.isUpgrade() && installed.keySet().stream().anyMatch(v -> v.compareTo(id.version) > 0);
    }

    private static BundleId readBundleId(Resource resource, String location) throws IOException {
        Manifest manifest;
        try (InputStream in = resource.getInputStream(); JarInputStream jar = new JarInputStream(in)) {
            manifest = jar.getManifest();
        }
        Attributes attributes = manifest != null ? manifest.getMainAttributes() : null;
        String symbolicName = attributes != null ? attributes.getValue("Bundle-SymbolicName") : null;
        if (symbolicName == null || symbolicName.isBlank()) {
            throw new IOException("Not an OSGi bundle: " + location);
        }
        String version = attributes.getValue("Bundle-Version");
        try {
            return new BundleId(symbolicName.split(";", 2)[0].trim(),
                    Version.parseVersion(version != null ? version.trim() : null));
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid bundle version in " + location, e);
        }
    }
}
