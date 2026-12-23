package org.jahia.support.modulemanagement.dependencies;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Manifest;

import static org.jahia.support.modulemanagement.dependencies.UpdatePreflightTest.module;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class UpdateDependencyCheckTest {

    private static final String STORE = "https://store.example/modules/";

    // a slow read: blocks until the thread is interrupted, or for 10 s
    private static void awaitInterrupt() {
        try {
            new CountDownLatch(1).await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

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
        if (keysAndUrls.length % 2 != 0) {
            throw new IllegalArgumentException("urls takes pairs of an update key and a URL");
        }
        Map<String, String> urls = new HashMap<>();
        for (int i = 0; i < keysAndUrls.length; i += 2) {
            urls.put(keysAndUrls[i], keysAndUrls[i + 1]);
        }
        return urls;
    }

    @Test
    public void skipsAnUpdateWithItsReasonByUpdateKey() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("permalink-generator", "2.0.3", "seo"));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null)));
        Map<String, String> skipped = outcome.getSkipped();

        assertEquals(Collections.singleton("permalink-generator/2.0.3"), skipped.keySet());
        assertTrue(skipped.get("permalink-generator/2.0.3"), skipped.get("permalink-generator/2.0.3").contains("seo"));
    }

    @Test
    public void appliesUncheckedAnUpdateWhoseManifestCannotBeRead() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            throw new UnknownHostException("refused by the egress policy");
        });

        UpdateDependencyCheck.Outcome outcome = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", "http://store.internal/permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default")));
        Map<String, String> skipped = outcome.getSkipped();

        assertTrue(skipped.isEmpty());
        String reason = outcome.getUnchecked().get("permalink-generator/2.0.3");
        assertTrue(String.valueOf(reason), reason != null && reason.contains("refused by the egress policy"));
        assertTrue(reason, reason.contains("UnknownHostException"));
    }

    @Test
    public void countsAnUncheckedUpdateAsProvidingItsModuleAtTheVersionOfItsKey() throws IOException {
        // app-shell 4.0.0 comes from a mvn: coordinate: copy-to-other-languages 4.0.0 must not be skipped for it
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("copy-to-other-languages", "4.0.0", "app-shell=4.0"));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("app-shell/3.3.0 : 4.0.0", "copy-to-other-languages/3.3.0 : 4.0.0"),
                urls("app-shell/3.3.0 : 4.0.0", "mvn:org.jahia.modules/app-shell/4.0.0",
                        "copy-to-other-languages/3.3.0 : 4.0.0", STORE + "copy-to-other-languages-4.0.0.jar"),
                active(module("app-shell", "3.3.0", null), module("copy-to-other-languages", "3.3.0", "app-shell=3.0")));
        Map<String, String> skipped = outcome.getSkipped();

        assertTrue(skipped.toString(), skipped.isEmpty());
        assertTrue(outcome.getUnchecked().get("app-shell/3.3.0 : 4.0.0").contains("is not an http(s) URL"));
        assertEquals(Collections.singleton("app-shell/3.3.0 : 4.0.0"), outcome.getUnchecked().keySet());
    }

    @Test
    public void skipsAnUpdateThatRequiresAnotherVersionThanAnUncheckedUpdateInstalls() throws IOException {
        // the bench of 2 Dec: copy-to-other-languages 4.0.0 needs app-shell 4.0, and the unchecked app-shell update installs 3.4.0
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("copy-to-other-languages", "4.0.0", "app-shell=4.0"));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("app-shell/3.3.0 : 3.4.0", "copy-to-other-languages/3.3.0 : 4.0.0"),
                urls("app-shell/3.3.0 : 3.4.0", "mvn:org.jahia.modules/app-shell/3.4.0",
                        "copy-to-other-languages/3.3.0 : 4.0.0", STORE + "copy-to-other-languages-4.0.0.jar"),
                active(module("app-shell", "3.3.0", null), module("copy-to-other-languages", "3.3.0", "app-shell=3.0")));

        String reason = outcome.getSkipped().get("copy-to-other-languages/3.3.0 : 4.0.0");
        assertTrue(String.valueOf(reason), reason != null && reason.contains("app-shell"));
        assertEquals(Collections.singleton("app-shell/3.3.0 : 3.4.0"), outcome.getUnchecked().keySet());
    }

    @Test
    public void countsAnUncheckedUpdateWithNoNewVersionAsProvidingWhatItsModuleNames() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("copy-to-other-languages", "4.0.0", "app-shell=4.0"));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("app-shell/3.3.0", "copy-to-other-languages/3.3.0 : 4.0.0"),
                urls("app-shell/3.3.0", "mvn:org.jahia.modules/app-shell/4.0.0",
                        "copy-to-other-languages/3.3.0 : 4.0.0", STORE + "copy-to-other-languages-4.0.0.jar"),
                active(module("app-shell", "3.3.0", null), module("copy-to-other-languages", "3.3.0", "app-shell=3.0")));

        assertTrue(outcome.getSkipped().toString(), outcome.getSkipped().isEmpty());
        String reason = outcome.getUnchecked().get("copy-to-other-languages/3.3.0 : 4.0.0");
        assertTrue(String.valueOf(reason), reason != null && reason.contains("an update of unknown version"));
    }

    @Test
    public void reportsUncheckedAnUpdateThatRequiresAModuleWhoseNewVersionCannotBeParsed() throws IOException {
        // Jahia cleans almost any version into an OSGi one, but a component past an int fails
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("copy-to-other-languages", "4.0.0", "app-shell=4.0"));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("app-shell/3.3.0 : 4.99999999999", "copy-to-other-languages/3.3.0 : 4.0.0"),
                urls("app-shell/3.3.0 : 4.99999999999", "mvn:org.jahia.modules/app-shell/4.99999999999",
                        "copy-to-other-languages/3.3.0 : 4.0.0", STORE + "copy-to-other-languages-4.0.0.jar"),
                active(module("app-shell", "3.3.0", null), module("copy-to-other-languages", "3.3.0", "app-shell=3.0")));

        assertTrue(outcome.getSkipped().toString(), outcome.getSkipped().isEmpty());
        assertEquals(keys("app-shell/3.3.0 : 4.99999999999", "copy-to-other-languages/3.3.0 : 4.0.0"), outcome.getUnchecked().keySet());
    }

    @Test
    public void doesNotProtectThePreviousVersionOfAnUncheckedUpdate() throws IOException {
        // content-governance 1.10.0 is being replaced by a version that cannot be read: jcontent 4.0.0 breaks nothing known
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            if (url.contains("content-governance")) {
                throw new IOException("timeout");
            }
            return module("jcontent", "4.0.0", null);
        });

        UpdateDependencyCheck.Outcome outcome = check.check(keys("content-governance/2.0.0", "jcontent/4.0.0"),
                urls("content-governance/2.0.0", STORE + "content-governance-2.0.0.jar", "jcontent/4.0.0", STORE + "jcontent-4.0.0.jar"),
                active(module("jcontent", "3.9.1", null), module("content-governance", "1.10.0", "jcontent=[3.7,4)")));
        Map<String, String> skipped = outcome.getSkipped();

        assertTrue(skipped.toString(), skipped.isEmpty());
    }

    @Test
    public void appliesUncheckedAnUpdateWhoseManifestCannotBeParsed() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> ModuleDependencies.fromManifest(new Manifest(
                new ByteArrayInputStream(("Manifest-Version: 1.0\n"
                        + "Bundle-SymbolicName: permalink-generator\n"
                        + "Bundle-Version: 2.0.3\n"
                        + "Provide-Capability: com.jahia.modules.dependencies;moduleIdentifier=permalink-generator;build:Long=abc,"
                        + "com.jahia.server.version;version:Version=\"8.2\"\n"
                        + "\n").getBytes(StandardCharsets.UTF_8)))));

        UpdateDependencyCheck.Outcome outcome = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default")));

        assertTrue(outcome.getSkipped().toString(), outcome.getSkipped().isEmpty());
        String reason = outcome.getUnchecked().get("permalink-generator/2.0.3");
        assertTrue(String.valueOf(reason), reason != null && reason.contains("Cannot read the module dependencies of permalink-generator"));
    }

    @Test
    public void appliesUncheckedAnUpdateWhoseManifestIsNotReadBeforeTheDeadline() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            awaitInterrupt();
            return module("permalink-generator", "2.0.3", "seo");
        }, Duration.ofMillis(200));

        long start = System.nanoTime();
        UpdateDependencyCheck.Outcome outcome = check.check(keys("permalink-generator/2.0.3"),
                urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"),
                active(module("permalink-generator", "1.0.4", "default")));
        Map<String, String> skipped = outcome.getSkipped();

        assertTrue(skipped.isEmpty());
        assertTrue("the check waited for the slow fetch", System.nanoTime() - start < 5_000_000_000L);
        assertTrue(outcome.getUnchecked().get("permalink-generator/2.0.3").contains("took more than"));
    }

    @Test
    public void readsTheManifestAtAUrlOnce() throws IOException {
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
    public void readsAgainAManifestThatFailedToRead() throws IOException {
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

    @Test
    public void stopsOnAFailureThatIsNoReadError() {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            throw new NullPointerException("a bug of the check");
        });
        Set<String> updates = keys("permalink-generator/2.0.3");
        Map<String, String> downloadUrls = urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar");
        Map<String, ModuleDependencies> active = active();
        IllegalStateException expected = assertThrows("a bug of the check must not let the update through unchecked",
                IllegalStateException.class, () -> check.check(updates, downloadUrls, active));
        assertTrue(expected.getCause() instanceof NullPointerException);
    }

    @Test
    public void stopsWhenTheThreadIsInterrupted() {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> {
            awaitInterrupt();
            return module("permalink-generator", "2.0.3", "default");
        });
        Thread.currentThread().interrupt();
        try {
            check.check(keys("permalink-generator/2.0.3"),
                    urls("permalink-generator/2.0.3", STORE + "permalink-generator-2.0.3.jar"), active());
            fail("an interrupted check must build no script");
        } catch (IOException expected) {
            assertTrue("the interrupt flag is restored", Thread.interrupted());
        }
    }

    @Test
    public void skipsEveryUpdateKeyOfOneModule() throws IOException {
        UpdateDependencyCheck check = new UpdateDependencyCheck(url -> module("permalink-generator", "2.0.3", "seo"));
        String jar = STORE + "permalink-generator-2.0.3.jar";

        Map<String, String> skipped = check.check(keys("permalink-generator/1.0.3", "permalink-generator/1.0.4"),
                urls("permalink-generator/1.0.3", jar, "permalink-generator/1.0.4", jar),
                active(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null))).getSkipped();

        assertEquals(keys("permalink-generator/1.0.3", "permalink-generator/1.0.4"), skipped.keySet());
    }
}
