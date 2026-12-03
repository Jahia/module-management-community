package org.jahia.support.modulemanagement.dependencies;

import org.junit.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.jahia.support.modulemanagement.dependencies.UpdatePreflightTest.module;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UpdateDependencyCheckTest {

    private static final String STORE = "https://store.example/modules/";

    private static Set<String> keys(String... keys) {
        return new LinkedHashSet<>(Arrays.asList(keys));
    }

    private static Map<String, ModuleDependencies> active(ModuleDependencies... modules) {
        Map<String, ModuleDependencies> map = new HashMap<>();
        for (ModuleDependencies module : modules) {
            map.put(module.getSymbolicName(), module);
        }
        return map;
    }

    private static Map<String, String> urls(String... keysAndUrls) {
        Map<String, String> urls = new HashMap<>();
        for (int i = 0; i < keysAndUrls.length; i += 2) {
            urls.put(keysAndUrls[i], keysAndUrls[i + 1]);
        }
        return urls;
    }

    @Test
    public void skipsAnUpdateWithItsReasonByUpdateKey() {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("permalink-generator", "2.0.3", "seo"));

        Map<String, String> skipped = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null)));

        assertEquals(Collections.singleton("permalink-generator/2.0.3"), skipped.keySet());
        assertTrue(skipped.get("permalink-generator/2.0.3"), skipped.get("permalink-generator/2.0.3").contains("seo"));
    }

    @Test
    public void appliesUncheckedAnUpdateWhoseManifestCannotBeRead() {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            throw new IOException("refused by the egress policy");
        });

        Map<String, String> skipped = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", "http://store.internal/permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default")));

        assertTrue(skipped.isEmpty());
    }

    @Test
    public void countsAnUncheckedUpdateAsProvidingWhatItsModuleNames() {
        // app-shell 4.0.0 comes from a mvn: coordinate: copy-to-other-languages 4.0.0 must not be skipped for it
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("copy-to-other-languages", "4.0.0", "app-shell=4.0"));

        Map<String, String> skipped = check.check(keys("app-shell/4.0.0", "copy-to-other-languages/4.0.0"),
                urls("app-shell/4.0.0", "mvn:org.jahia.modules/app-shell/4.0.0",
                        "copy-to-other-languages/4.0.0", STORE + "copy-to-other-languages-4.0.0.jar"),
                active(module("app-shell", "3.3.0", null), module("copy-to-other-languages", "3.3.0", "app-shell=3.0")));

        assertTrue(skipped.toString(), skipped.isEmpty());
    }

    @Test
    public void doesNotProtectThePreviousVersionOfAnUncheckedUpdate() {
        // content-governance 1.10.0 is being replaced by a version that cannot be read: jcontent 4.0.0 breaks nothing known
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            if (url.contains("content-governance")) {
                throw new IOException("timeout");
            }
            return module("jcontent", "4.0.0", null);
        });

        Map<String, String> skipped = check.check(keys("content-governance/2.0.0", "jcontent/4.0.0"),
                urls("content-governance/2.0.0", STORE + "content-governance-2.0.0.jar", "jcontent/4.0.0", STORE + "jcontent-4.0.0.jar"),
                active(module("jcontent", "3.9.1", null), module("content-governance", "1.10.0", "jcontent=[3.7,4)")));

        assertTrue(skipped.toString(), skipped.isEmpty());
    }

    @Test
    public void appliesUncheckedAnUpdateWhoseManifestIsNotReadBeforeTheDeadline() {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return module("permalink-generator", "2.0.3", "seo");
        }, Duration.ofMillis(200));

        long start = System.nanoTime();
        Map<String, String> skipped = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default")));

        assertTrue(skipped.isEmpty());
        assertTrue("the check waited for the slow fetch", System.nanoTime() - start < 5_000_000_000L);
    }

    @Test
    public void readsTheManifestAtAUrlOnce() {
        AtomicInteger reads = new AtomicInteger();
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            reads.incrementAndGet();
            return module("permalink-generator", "2.0.3", "default");
        });
        Set<String> updates = keys("permalink-generator/2.0.3");
        Map<String, String> downloadUrls = urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar");
        Map<String, ModuleDependencies> active = active(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null));

        check.check(updates, downloadUrls, active);
        check.check(updates, downloadUrls, active);

        assertEquals(1, reads.get());
    }

    @Test
    public void readsAgainAManifestThatFailedToRead() {
        AtomicInteger reads = new AtomicInteger();
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            reads.incrementAndGet();
            throw new IOException("unreachable");
        });
        Set<String> updates = keys("permalink-generator/2.0.3");
        Map<String, String> downloadUrls = urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar");

        check.check(updates, downloadUrls, active());
        check.check(updates, downloadUrls, active());

        assertEquals(2, reads.get());
    }
}
