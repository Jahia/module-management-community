package org.jahia.support.modulemanagement.store;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Decides which {@code downloadUrl} of the store catalogue the module installs from.
 *
 * <p>A download URL is accepted when it uses {@code https}, its host is the Jahia Store or a host
 * that the JVM system property {@value #ALLOWED_HOSTS_PROPERTY} names, and its path ends with the
 * folder of the group, the module and its version, then the file:</p>
 * <ul>
 * <li>{@code …/<group path>/<name>/<version>/<file>}, the form of the Maven proxy of the store;</li>
 * <li>{@code …/<group path>/<name>/<name>-<version>/<file>}, the form of the files of the store.</li>
 * </ul>
 *
 * <p>On the Jahia Store, one of {@link #STORE_ROOTS} comes before the folder of the group, and nothing else.</p>
 *
 * <p>The list of hosts is a system property and not an OSGi configuration value, so it changes only
 * where the store catalogue URL itself cannot be changed.</p>
 */
public final class StoreDownloadUrlPolicy {

    /**
     * Comma-separated hosts, added to the Jahia Store, that a download URL may use. An entry matches the host and the
     * port as the URL writes them, so a URL that writes a port, even 443, needs an entry with that port.
     */
    public static final String ALLOWED_HOSTS_PROPERTY = "jahia.modulemanagement.storeDownload.allowedHosts";

    static final String STORE_HOST = "store.jahia.com";

    /**
     * The folders of the Jahia Store that hold module files. The store serves the second one, the former name of its
     * site, from the first.
     */
    private static final List<String> STORE_ROOTS = List.of(
            "modules/mavenproxy/store/",
            "cms/mavenproxy/private-app-store/",
            "files/live/sites/store/contents/modules-repository/");

    private static final String HTTPS = "https://";

    private static final String STORE_OVER_HTTP = "http://" + STORE_HOST + "/";

    /** A module name or a version, as the store lists them. */
    private static final Pattern COORDINATE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._ -]*");

    private StoreDownloadUrlPolicy() {
    }

    /**
     * Returns {@code true} when {@code value} is a module name or a version that the provisioning
     * script can hold as it is.
     */
    public static boolean isCoordinate(String value) {
        return value != null && COORDINATE.matcher(value).matches();
    }

    /**
     * Returns the URL the module downloads from: an {@code http} URL of the Jahia Store becomes
     * {@code https}, which the store also serves.
     */
    public static String normalize(String url) {
        if (url != null && url.regionMatches(true, 0, STORE_OVER_HTTP, 0, STORE_OVER_HTTP.length())) {
            return HTTPS + url.substring("http://".length());
        }
        return url;
    }

    /**
     * Returns {@code true} when the module installs version {@code version} of {@code groupId:name} from
     * {@code url}.
     */
    public static boolean isAllowed(String url, String groupId, String name, String version) {
        if (url == null || !isCoordinate(groupId) || !url.startsWith(HTTPS) || !hasOnlyPathCharacters(url)) {
            return false;
        }
        String rest = url.substring(HTTPS.length());
        int pathStart = rest.indexOf('/');
        if (pathStart <= 0) {
            return false;
        }
        String host = rest.substring(0, pathStart).toLowerCase(Locale.ROOT);
        String path = rest.substring(pathStart + 1);
        if (!allowedHosts().contains(host)
                || Arrays.stream(path.split("/", -1)).anyMatch(s -> s.isEmpty() || ".".equals(s) || "..".equals(s))) {
            return false;
        }
        String folder = path.substring(0, path.lastIndexOf('/') + 1);
        String moduleFolder = groupId.replace('.', '/') + "/" + name + "/";
        return Stream.of(version, name + "-" + version)
                .map(versionFolder -> moduleFolder + versionFolder + "/")
                .anyMatch(expected -> STORE_HOST.equals(host)
                        ? STORE_ROOTS.stream().anyMatch(root -> folder.equals(root + expected))
                        : ("/" + folder).endsWith("/" + expected));
    }

    /** No control character, and none of the characters that end a path or escape one. */
    private static boolean hasOnlyPathCharacters(String url) {
        return url.chars().noneMatch(c -> c < 0x20 || c == 0x7f || "'\"\\?#%@".indexOf(c) >= 0);
    }

    private static Set<String> allowedHosts() {
        String extra = System.getProperty(ALLOWED_HOSTS_PROPERTY, "");
        return Stream.concat(Stream.of(STORE_HOST), Arrays.stream(extra.split(",")))
                .map(host -> host.trim().toLowerCase(Locale.ROOT))
                .filter(host -> !host.isEmpty())
                .collect(Collectors.toSet());
    }
}
