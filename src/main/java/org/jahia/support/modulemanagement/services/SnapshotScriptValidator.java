package org.jahia.support.modulemanagement.services;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the provisioning script of a module snapshot archive before it is applied.
 *
 * <p>The check reads the parsed script, the same structure that the provisioning manager then runs.
 * A snapshot script holds bundle installation entries only, as written by the module export. Every
 * bundle location points at a bundle embedded in the archive, an {@code mvn:} coordinate or an
 * {@code https:} URL.</p>
 */
final class SnapshotScriptValidator {

    private static final String URL = "url";
    private static final String MVN_PREFIX = "mvn:";
    private static final String HTTPS_PREFIX = "https:";

    private static final Set<String> INSTALL_KEYS = unmodifiableSet(
            "installBundle", "installAndStartBundle", "installOrUpgradeBundle");
    private static final Set<String> OPTION_KEYS = unmodifiableSet(
            "autoStart", "startLevel", "ignoreChecks", "forceUpdate", "uninstallPreviousVersion");

    private SnapshotScriptValidator() {
    }

    /**
     * @param script        the parsed provisioning script
     * @param extractDirUri the {@code file:} URI of the directory the archive was extracted to, ending with "/"
     * @throws IOException if the script holds anything other than bundle installation entries
     */
    static void validate(List<Map<String, Object>> script, String extractDirUri) throws IOException {
        if (script == null || script.isEmpty()) {
            throw new IOException("Imported provisioning script is empty");
        }
        for (Object entry : script) {
            validateEntry(entry, extractDirUri);
        }
    }

    private static void validateEntry(Object entry, String extractDirUri) throws IOException {
        if (!(entry instanceof Map)) {
            throw unsupportedEntry();
        }
        for (Map.Entry<?, ?> field : ((Map<?, ?>) entry).entrySet()) {
            Object key = field.getKey();
            if (INSTALL_KEYS.contains(key)) {
                validateLocations(field.getValue(), extractDirUri);
            } else if (!OPTION_KEYS.contains(key)) {
                throw unsupportedEntry();
            }
        }
    }

    private static void validateLocations(Object value, String extractDirUri) throws IOException {
        if (value == null) {
            return;
        }
        if (value instanceof String) {
            validateLocation(value, extractDirUri);
            return;
        }
        if (!(value instanceof List)) {
            throw unsupportedEntry();
        }
        for (Object item : (List<?>) value) {
            if (item instanceof Map) {
                validateItem((Map<?, ?>) item, extractDirUri);
            } else {
                validateLocation(item, extractDirUri);
            }
        }
    }

    private static void validateItem(Map<?, ?> item, String extractDirUri) throws IOException {
        for (Object key : item.keySet()) {
            if (!URL.equals(key) && !OPTION_KEYS.contains(key)) {
                throw unsupportedEntry();
            }
        }
        validateLocation(item.get(URL), extractDirUri);
    }

    private static void validateLocation(Object value, String extractDirUri) throws IOException {
        if (!(value instanceof String)) {
            throw unsupportedEntry();
        }
        String location = (String) value;
        boolean allowed = location.startsWith(MVN_PREFIX)
                || location.startsWith(HTTPS_PREFIX)
                || isInside(location, extractDirUri);
        if (!allowed) {
            throw new IOException("Imported provisioning script references a disallowed url: it must point at an embedded bundle, an mvn: coordinate, or an https store URL");
        }
    }

    private static boolean isInside(String location, String extractDirUri) {
        if (!location.startsWith(extractDirUri)) {
            return false;
        }
        try {
            Path root = Paths.get(URI.create(extractDirUri)).normalize();
            Path target = Paths.get(URI.create(location)).normalize();
            return target.startsWith(root) && !target.equals(root);
        } catch (IllegalArgumentException | FileSystemNotFoundException e) {
            return false;
        }
    }

    private static IOException unsupportedEntry() {
        return new IOException("Imported provisioning script may only contain bundle installation entries ("
                + String.join(", ", INSTALL_KEYS) + ") with their url, " + String.join(", ", OPTION_KEYS) + " options");
    }

    private static Set<String> unmodifiableSet(String... values) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(values)));
    }
}
