package org.jahia.support.modulemanagement.dependencies;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Checks the dependencies of a batch of updates before Jahia applies it, from the manifest of the
 * version each update installs. An update whose manifest cannot be read is applied unchecked and
 * reported with its cause: a URL that is not http(s), such as an {@code mvn:} coordinate, a URL that
 * the egress policy refuses, a transport error, a manifest that cannot be parsed, or the deadline.
 * An update that requires the module of such an update, whose version is unknown, is reported too.
 */
public final class UpdateDependencyCheck {

    private static final Logger logger = LoggerFactory.getLogger(UpdateDependencyCheck.class);

    private static final int MAX_PARALLEL_FETCHES = 4;
    private static final int MAX_CACHED_MANIFESTS = 512;
    private static final Duration FETCH_DEADLINE = Duration.ofMinutes(2);
    private static final String NOT_CHECKED = "the dependencies of %s were not checked: ";

    /** The updates to skip and the updates applied unchecked, each with its reason, by update key. */
    public static final class Outcome {
        private final Map<String, String> skipped;
        private final Map<String, String> unchecked;

        Outcome(Map<String, String> skipped, Map<String, String> unchecked) {
            this.skipped = Collections.unmodifiableMap(skipped);
            this.unchecked = Collections.unmodifiableMap(unchecked);
        }

        public Map<String, String> getSkipped() {
            return skipped;
        }

        public Map<String, String> getUnchecked() {
            return unchecked;
        }
    }

    /** Reads the dependencies of the module JAR at a URL. */
    @FunctionalInterface
    public interface ManifestReader {
        ModuleDependencies read(String url) throws IOException;
    }

    private final ManifestReader reader;
    private final Duration deadline;
    // the JAR at a download URL never changes, so a dry run and the live run that follows read it once
    private final Map<String, ModuleDependencies> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, ModuleDependencies>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ModuleDependencies> eldest) {
                    return size() > MAX_CACHED_MANIFESTS;
                }
            });

    public UpdateDependencyCheck(ManifestReader reader) {
        this(reader, FETCH_DEADLINE);
    }

    UpdateDependencyCheck(ManifestReader reader, Duration deadline) {
        this.reader = reader;
        this.deadline = deadline;
    }

    /**
     * @param updates      the update keys of the batch, {@code <symbolic name>/<installed version> : <new version>}
     * @param downloadUrls the URL of the JAR each update installs, by update key
     * @param active       the active modules, by symbolic name
     * @return the updates to skip and the updates applied unchecked, each with its reason, by update key
     * @throws IOException           when the thread is interrupted, so that no script is built on a partial check
     * @throws IllegalStateException when reading a manifest fails with an error that is not a read error
     */
    public Outcome check(Set<String> updates, Map<String, String> downloadUrls,
                         Map<String, ModuleDependencies> active) throws IOException {
        // two installed versions of one module give two update keys of one target
        Map<String, List<String>> keysByName = new HashMap<>();
        Map<String, String> urlsByName = new LinkedHashMap<>();
        Map<String, String> versionsByName = new HashMap<>();
        for (String updateKey : updates) {
            String symbolicName = StringUtils.substringBefore(updateKey, "/");
            keysByName.computeIfAbsent(symbolicName, name -> new ArrayList<>()).add(updateKey);
            urlsByName.putIfAbsent(symbolicName, downloadUrls.get(updateKey));
            versionsByName.putIfAbsent(symbolicName, StringUtils.trimToNull(StringUtils.substringAfterLast(updateKey, " : ")));
        }
        Map<String, String> uncheckedByName = new TreeMap<>();
        Map<String, ModuleDependencies> targets = read(urlsByName, uncheckedByName);

        Map<String, String> skipped = new LinkedHashMap<>();
        if (!targets.isEmpty()) {
            Map<String, String> uncheckedVersions = new HashMap<>();
            uncheckedByName.keySet().forEach(name -> uncheckedVersions.put(name, versionsByName.get(name)));
            UpdatePreflight.Result preflight = UpdatePreflight.check(targets, active, uncheckedVersions);
            preflight.getSkipped().forEach((name, reason) -> keysByName.get(name).forEach(key -> skipped.put(key, reason)));
            uncheckedByName.putAll(preflight.getUnchecked());
        }
        uncheckedByName.forEach((name, reason) -> logger.warn("Unchecked update of {}: {}", name, reason));
        Map<String, String> unchecked = new LinkedHashMap<>();
        uncheckedByName.forEach((name, reason) -> keysByName.get(name).forEach(key -> unchecked.put(key, reason)));
        return new Outcome(skipped, unchecked);
    }

    private Map<String, ModuleDependencies> read(Map<String, String> urlsByName, Map<String, String> unchecked)
            throws IOException {
        Map<String, ModuleDependencies> targets = new HashMap<>();
        Map<String, Callable<ModuleDependencies>> fetches = new LinkedHashMap<>();
        urlsByName.forEach((name, url) -> {
            if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
                unchecked.put(name, String.format(NOT_CHECKED, name) + url + " is not an http(s) URL");
                return;
            }
            ModuleDependencies cached = cache.get(url);
            if (cached != null) {
                targets.put(name, cached);
            } else {
                fetches.put(name, () -> reader.read(url));
            }
        });
        if (!fetches.isEmpty()) {
            fetch(fetches, urlsByName, targets, unchecked);
        }
        return targets;
    }

    // not try-with-resources: ExecutorService has no close() on Java 11, and from Java 19 close() waits for a socket read that no interrupt stops; a fetch past the deadline goes on in its daemon thread until its read times out
    @SuppressWarnings("java:S2095")
    private void fetch(Map<String, Callable<ModuleDependencies>> fetches, Map<String, String> urlsByName,
                       Map<String, ModuleDependencies> targets, Map<String, String> unchecked) throws IOException {
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(MAX_PARALLEL_FETCHES, fetches.size()), task -> {
            Thread thread = new Thread(task, "module-management-community-manifest-fetch");
            thread.setDaemon(true);
            return thread;
        });
        try {
            List<String> names = new ArrayList<>(fetches.keySet());
            List<Future<ModuleDependencies>> results = executor.invokeAll(fetches.values(), deadline.toMillis(), TimeUnit.MILLISECONDS);
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                collect(name, urlsByName.get(name), results.get(i), targets, unchecked);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while checking the dependencies of " + fetches.keySet(), e);
        } finally {
            executor.shutdownNow();
        }
    }

    private void collect(String name, String url, Future<ModuleDependencies> result,
                         Map<String, ModuleDependencies> targets, Map<String, String> unchecked) throws InterruptedException {
        try {
            ModuleDependencies dependencies = result.get();
            cache.put(url, dependencies);
            targets.put(name, dependencies);
        } catch (CancellationException e) {
            unchecked.put(name, String.format(NOT_CHECKED, name) + "reading " + url
                    + " took more than " + deadline.getSeconds() + " s");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (!(cause instanceof IOException || cause instanceof IllegalArgumentException)) {
                throw new IllegalStateException("Cannot check the dependencies of " + name, cause);
            }
            logger.debug("Cannot read the manifest of {}", url, cause);
            unchecked.put(name, String.format(NOT_CHECKED, name) + "cannot read the manifest of " + url + ": " + cause);
        }
    }
}
