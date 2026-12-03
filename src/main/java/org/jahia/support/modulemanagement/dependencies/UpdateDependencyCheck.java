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
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Checks the dependencies of a batch of updates before Jahia applies it, from the manifest of the
 * version each update installs. An update whose manifest cannot be read is applied unchecked, as it
 * was before the check existed: a store that MMC cannot reach, an {@code mvn:} coordinate, or a fetch
 * that does not end before the deadline.
 */
public final class UpdateDependencyCheck {

    private static final Logger logger = LoggerFactory.getLogger(UpdateDependencyCheck.class);

    private static final int MAX_PARALLEL_FETCHES = 4;
    private static final int MAX_CACHED_MANIFESTS = 512;
    private static final Duration FETCH_DEADLINE = Duration.ofMinutes(2);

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
     * @param updates      the update keys of the batch, {@code <symbolic name>/<version>}
     * @param downloadUrls the URL of the JAR each update installs, by update key
     * @param active       the active modules, by symbolic name
     * @return the reason each update to skip is skipped, by update key
     */
    public Map<String, String> check(Set<String> updates, Map<String, String> downloadUrls,
                                     Map<String, ModuleDependencies> active) {
        Map<String, String> keysByName = new HashMap<>();
        Map<String, String> urlsByName = new LinkedHashMap<>();
        for (String updateKey : updates) {
            String symbolicName = StringUtils.substringBefore(updateKey, "/");
            keysByName.put(symbolicName, updateKey);
            urlsByName.put(symbolicName, downloadUrls.get(updateKey));
        }
        Map<String, ModuleDependencies> targets = read(urlsByName);
        Set<String> unchecked = new TreeSet<>(urlsByName.keySet());
        unchecked.removeAll(targets.keySet());

        Map<String, String> skipped = new LinkedHashMap<>();
        if (!targets.isEmpty()) {
            UpdatePreflight.check(targets, active, unchecked).getSkipped()
                    .forEach((name, reason) -> skipped.put(keysByName.get(name), reason));
        }
        return skipped;
    }

    private Map<String, ModuleDependencies> read(Map<String, String> urlsByName) {
        Map<String, ModuleDependencies> targets = new HashMap<>();
        Map<String, Callable<ModuleDependencies>> fetches = new LinkedHashMap<>();
        urlsByName.forEach((name, url) -> {
            if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
                logger.warn("Applying the update of {} without a dependency check: {} is not an http(s) URL", name, url);
                return;
            }
            ModuleDependencies cached = cache.get(url);
            if (cached != null) {
                targets.put(name, cached);
            } else {
                fetches.put(name, () -> reader.read(url));
            }
        });
        if (fetches.isEmpty()) {
            return targets;
        }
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
                String url = urlsByName.get(name);
                try {
                    ModuleDependencies dependencies = results.get(i).get();
                    cache.put(url, dependencies);
                    targets.put(name, dependencies);
                } catch (CancellationException e) {
                    logger.warn("Applying the update of {} without a dependency check: reading {} took more than {} s",
                            name, url, deadline.getSeconds());
                } catch (ExecutionException e) {
                    logger.warn("Applying the update of {} without a dependency check: cannot read the manifest of {}",
                            name, url, e.getCause());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logger.warn("Applying the updates of {} without a dependency check: interrupted", fetches.keySet());
        } finally {
            executor.shutdownNow();
        }
        return targets;
    }
}
