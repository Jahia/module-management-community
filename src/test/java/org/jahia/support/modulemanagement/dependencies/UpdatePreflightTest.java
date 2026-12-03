package org.jahia.support.modulemanagement.dependencies;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UpdatePreflightTest {

    /** A module as an old build of the Jahia Maven plugin leaves it: Jahia-Depends only. */
    static ModuleDependencies module(String symbolicName, String version, String jahiaDepends) {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Bundle-SymbolicName", symbolicName);
        attributes.putValue("Bundle-Version", version);
        if (jahiaDepends != null) {
            attributes.putValue("Jahia-Depends", jahiaDepends);
        }
        return ModuleDependencies.fromManifest(manifest);
    }

    private static Map<String, ModuleDependencies> modules(ModuleDependencies... modules) {
        Map<String, ModuleDependencies> map = new HashMap<>();
        for (ModuleDependencies module : modules) {
            map.put(module.getSymbolicName(), module);
        }
        return map;
    }

    @Test
    public void acceptsAnUpdateWhoseDependenciesStayProvided() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("permalink-generator", "2.0.3", "seo")),
                modules(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null),
                        module("seo", "8.2.0", null)));

        assertEquals(Collections.singleton("permalink-generator"), result.getAccepted());
        assertTrue(result.getSkipped().isEmpty());
    }

    @Test
    public void skipsAnUpdateThatRequiresAModuleNoneProvides() {
        // the case proven on Jahia 8.2.4.0-SNAPSHOT: Jahia uninstalled 1.0.4 and left 2.0.3 unstarted
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("permalink-generator", "2.0.3", "seo")),
                modules(module("permalink-generator", "1.0.4", "default"), module("default", "8.11.0", null)));

        assertTrue(result.getAccepted().isEmpty());
        String reason = result.getSkipped().get("permalink-generator");
        assertTrue(reason, reason.startsWith("permalink-generator 2.0.3 requires "));
        assertTrue(reason, reason.contains("seo"));
    }

    @Test
    public void countsADependencyThatAnotherUpdateOfTheBatchProvides() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("copy-to-other-languages", "4.0.0", "app-shell=4.0,jcontent=3.8.1"),
                        module("app-shell", "4.0.0", null)),
                modules(module("copy-to-other-languages", "3.3.0", "jcontent=3.2.0"), module("app-shell", "3.3.0", null),
                        module("jcontent", "3.8.2", null)));

        assertEquals(new TreeSet<>(Arrays.asList("app-shell", "copy-to-other-languages")), result.getAccepted());
    }

    @Test
    public void skipsAnUpdateWhoseDependencyIsLeftOutOfTheBatch() {
        // the case of the 2 Dec bench on 8.2.3.7: copy-to-other-languages 4.0.0 needs app-shell 4.0, which the batch left out
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("copy-to-other-languages", "4.0.0", "app-shell=4.0,jcontent=3.8.1")),
                modules(module("copy-to-other-languages", "3.3.0", "jcontent=3.2.0"), module("app-shell", "3.3.0", null),
                        module("jcontent", "3.8.2", null)));

        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getSkipped().get("copy-to-other-languages").contains("app-shell"));
    }

    @Test
    public void skipsInCascadeWhenASkippedUpdateWasADependency() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("copy-to-other-languages", "4.0.0", "app-shell=4.0"),
                        module("app-shell", "4.0.0", "missing-module")),
                modules(module("copy-to-other-languages", "3.3.0", null), module("app-shell", "3.3.0", null)));

        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getSkipped().get("app-shell").contains("missing-module"));
        assertTrue(result.getSkipped().get("copy-to-other-languages").contains("app-shell"));
    }

    @Test
    public void skipsInCascadeWhenTheSkippedDependencySortsAfterItsDependent() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("analytics", "2.0.0", "zz-lib=2.0"), module("zz-lib", "2.0.0", "missing-module")),
                modules(module("analytics", "1.0.0", null), module("zz-lib", "1.0.0", null)));

        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getSkipped().get("analytics").contains("zz-lib"));
    }

    @Test
    public void appliesAnUpdateThatOnlyFailedBecauseOfAnotherUpdateThatIsSkipped() {
        // aaa 2.0 needs bbb below 2, and bbb 2.0 cannot start: skipping bbb keeps bbb 1.5, which aaa 2.0 accepts
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("aaa", "2.0.0", "bbb=[1,2)"), module("bbb", "2.0.0", "missing-module")),
                modules(module("aaa", "1.0.0", null), module("bbb", "1.5.0", null)));

        assertEquals(Collections.singleton("aaa"), result.getAccepted());
        assertEquals(Collections.singleton("bbb"), result.getSkipped().keySet());
    }

    @Test
    public void findsTheOwnFailureOfAnUpdateBehindAnInducedOne() {
        // aaa 2.0 fails on bbb=[1,2) only because bbb is updated too, but missing-module fails it on its own
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("aaa", "2.0.0", "bbb=[1,2),missing-module"), module("bbb", "2.0.0", "aaa=[1,2)")),
                modules(module("aaa", "1.0.0", null), module("bbb", "1.5.0", null)));

        assertEquals(Collections.singleton("bbb"), result.getAccepted());
        assertTrue(result.getSkipped().get("aaa"), result.getSkipped().get("aaa").contains("missing-module"));
    }

    @Test
    public void appliesAgainAnUpdateSkippedEarlyInAChainOfInducedFailures() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("aaa", "2.0.0", "bbb=[1,2)"), module("bbb", "2.0.0", "ccc=[1,2)"), module("ccc", "2.0.0", null)),
                modules(module("aaa", "1.0.0", null), module("bbb", "1.5.0", null), module("ccc", "1.0.0", null)));

        assertEquals(new TreeSet<>(Arrays.asList("aaa", "ccc")), result.getAccepted());
        assertEquals(Collections.singleton("bbb"), result.getSkipped().keySet());
    }

    @Test
    public void skipsAnUpdateWhenOnlyInducedFailuresRemain() {
        // aaa 2.0 needs bbb below 2 and bbb 2.0 needs nothing: one of the two has to wait
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("aaa", "2.0.0", "bbb=[1,2)"), module("bbb", "2.0.0", null)),
                modules(module("aaa", "1.0.0", null), module("bbb", "1.5.0", null)));

        assertEquals(1, result.getAccepted().size());
        assertEquals(1, result.getSkipped().size());
    }

    @Test
    public void givesTheCauseThatKeepsAnUpdateSkippedAfterTheOthersApplyAgain() {
        // bbb 2.0 is first skipped for breaking aaa 1.0, but aaa 2.0 applies again: aaa 2.0 is what bbb 2.0 breaks
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("aaa", "2.0.0", "bbb=[1,2)"), module("bbb", "2.0.0", null)),
                modules(module("aaa", "1.0.0", "bbb=[1,2)"), module("bbb", "1.5.0", null)));

        assertEquals(Collections.singleton("aaa"), result.getAccepted());
        assertTrue(result.getSkipped().get("bbb"), result.getSkipped().get("bbb").startsWith("aaa 2.0.0 requires"));
    }

    @Test
    public void protectsAModuleThatKeepsItsVersionBecauseItsOwnUpdateIsSkipped() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("jcontent", "4.0.0", null), module("content-governance", "2.0.0", "jcontent=[4,5),missing-module")),
                modules(module("jcontent", "3.9.1", null), module("content-governance", "1.10.0", "jcontent=[3.7,4)")));

        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getSkipped().get("jcontent").contains("would break content-governance 1.10.0"));
    }

    @Test
    public void skipsAnUpdateThatWouldBreakAnActiveModule() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("jcontent", "4.0.0", null)),
                modules(module("jcontent", "3.9.1", null), module("content-governance", "1.10.0", "jcontent=[3.7,4)")));

        assertTrue(result.getAccepted().isEmpty());
        assertEquals("jcontent 4.0.0 would break content-governance 1.10.0, which requires "
                        + "(&(moduleIdentifier=jcontent)(moduleVersion>=3.7.0)(!(moduleVersion>=4.0.0)))",
                result.getSkipped().get("jcontent"));
    }

    @Test
    public void acceptsAnUpdateThatAnActiveModuleUpdatedTooKeepsWorkingWith() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("jcontent", "4.0.0", null), module("content-governance", "2.0.0", "jcontent=[4,5)")),
                modules(module("jcontent", "3.9.1", null), module("content-governance", "1.10.0", "jcontent=[3.7,4)")));

        assertEquals(new TreeSet<>(Arrays.asList("content-governance", "jcontent")), result.getAccepted());
    }

    @Test
    public void ignoresAnOptionalDependency() {
        UpdatePreflight.Result result = UpdatePreflight.check(
                modules(module("content-governance", "1.11.0", "default,robots=optional")),
                modules(module("content-governance", "1.10.0", "default"), module("default", "8.11.0", null)));

        assertEquals(Collections.singleton("content-governance"), result.getAccepted());
    }
}
