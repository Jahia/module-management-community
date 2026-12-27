package org.jahia.support.modulemanagement.dependencies;

import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.Version;
import org.osgi.framework.wiring.BundleCapability;
import org.osgi.framework.wiring.BundleRequirement;
import org.osgi.framework.wiring.BundleRevision;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;

import static org.jahia.services.modulemanager.Constants.OSGI_CAPABILITY_MODULE_DEPENDENCIES;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ModuleDependenciesTest {

    // The dependency headers of content-governance-1.10.0.jar from the store, as the Jahia Maven plugin writes them
    private static final String DECLARED = "Manifest-Version: 1.0\n"
            + "Bundle-Name: Content Governance\n"
            + "Bundle-SymbolicName: content-governance\n"
            + "Bundle-Version: 1.10.0\n"
            + "Jahia-Depends: default,jcontent=[3.7,4),graphql-dxm-provider,robots=optional\n"
            + "Provide-Capability: com.jahia.modules.dependencies;moduleIdentifier=content-gover\n"
            + " nance;moduleVersion:Version=\"1.10.0\",com.jahia.modules.dependencies;moduleIdenti\n"
            + " fier=\"Content Governance\";moduleVersion:Version=\"1.10.0\",com.jahia.services.co\n"
            + " ntent;nodetypes:List<String>=\"cgmix:a,cgnt:b\",com.jahia.server.version;version:V\n"
            + " ersion=\"8.2\"\n"
            + "Require-Capability: com.jahia.modules.dependencies;filter:=\"(moduleIdentifier=def\n"
            + " ault)\",com.jahia.modules.dependencies;filter:=\"(&(moduleIdentifier=jcontent)(mo\n"
            + " duleVersion>=3.7.0)(!(moduleVersion>=4.0.0)))\",com.jahia.modules.dependencies;f\n"
            + " ilter:=\"(moduleIdentifier=graphql-dxm-provider)\",com.jahia.modules.dependencies\n"
            + " ;filter:=\"(moduleIdentifier=robots)\";resolution:=optional\n"
            + "\n";

    private static Manifest manifest(String text) throws IOException {
        return new Manifest(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static Map<String, Object> capability(String moduleIdentifier, String version) {
        Map<String, Object> capability = new HashMap<>();
        capability.put("moduleIdentifier", moduleIdentifier);
        capability.put("moduleVersion", Version.parseVersion(version));
        return capability;
    }

    @Test
    public void readsTheDeclaredCapabilitiesAndRequirements() throws IOException {
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest(DECLARED));

        assertEquals("content-governance", dependencies.getSymbolicName());
        assertEquals(2, dependencies.getCapabilities().size());
        assertEquals(capability("content-governance", "1.10.0"), dependencies.getCapabilities().get(0));
        assertEquals(capability("Content Governance", "1.10.0"), dependencies.getCapabilities().get(1));

        List<ModuleDependencies.Requirement> requirements = dependencies.getRequirements();
        assertEquals(4, requirements.size());
        ModuleDependencies.Requirement jcontent = requirements.get(1);
        assertTrue(jcontent.isSatisfiedBy(capability("jcontent", "3.9.1")));
        assertFalse(jcontent.isSatisfiedBy(capability("jcontent", "3.6.2")));
        assertFalse(jcontent.isSatisfiedBy(capability("jcontent", "4.0.0")));
        assertFalse(jcontent.isSatisfiedBy(capability("jContent", "3.9.1")));
        assertTrue(requirements.get(3).isOptional());
        assertFalse(requirements.get(0).isOptional());
    }

    @Test
    public void keepsADeclaredCapabilityThatJahiaWouldNotDerive() throws IOException {
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest("Manifest-Version: 1.0\n"
                + "Bundle-Name: Content Governance\n"
                + "Bundle-SymbolicName: content-governance\n"
                + "Bundle-Version: 1.10.0\n"
                + "Provide-Capability: com.jahia.modules.dependencies;moduleIdentifier=governance;moduleVersion:Version=\"1.9.0\",\n"
                + " com.jahia.server.version;version:Version=\"8.2\"\n"
                + "\n"));

        assertEquals(Collections.singletonList(capability("governance", "1.9.0")), dependencies.getCapabilities());
    }

    @Test
    public void derivesWhatJahiaDerivesWhenTheJarDeclaresNothing() throws IOException {
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest("Manifest-Version: 1.0\n"
                + "Bundle-Name: jContent\n"
                + "Bundle-SymbolicName: jcontent;singleton:=true\n"
                + "Bundle-Version: 3.8.1.SNAPSHOT\n"
                + "Jahia-Depends: jahia-ui-root=1.10.0,app-shell=[2.7,5),jaxrs-osgi-extender,robots=optional\n"
                + "\n"));

        assertEquals("jcontent", dependencies.getSymbolicName());
        assertEquals(capability("jcontent", "3.8.1.SNAPSHOT"), dependencies.getCapabilities().get(0));
        assertEquals(capability("jContent", "3.8.1.SNAPSHOT"), dependencies.getCapabilities().get(1));

        List<ModuleDependencies.Requirement> requirements = dependencies.getRequirements();
        assertEquals("jaxrs-osgi-extender is dropped as Jahia drops it", 3, requirements.size());
        assertTrue(requirements.get(0).isSatisfiedBy(capability("jahia-ui-root", "1.12.0")));
        assertFalse(requirements.get(0).isSatisfiedBy(capability("jahia-ui-root", "1.9.0")));
        assertTrue(requirements.get(1).isSatisfiedBy(capability("app-shell", "4.1.0")));
        assertFalse(requirements.get(1).isSatisfiedBy(capability("app-shell", "5.0.0")));
        assertTrue(requirements.get(2).isOptional());
    }

    @Test
    public void anUnversionedCapabilityMeetsOnlyAnUnversionedRequirement() throws IOException {
        Map<String, Object> unversioned = new HashMap<>();
        unversioned.put("moduleIdentifier", "font-awesome");
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest("Manifest-Version: 1.0\n"
                + "Bundle-SymbolicName: x\n"
                + "Bundle-Version: 1.0.0\n"
                + "Jahia-Depends: font-awesome,font-awesome=6.1\n"
                + "\n"));

        assertTrue(dependencies.getRequirements().get(0).isSatisfiedBy(unversioned));
        assertFalse(dependencies.getRequirements().get(1).isSatisfiedBy(unversioned));
    }

    @Test(expected = IllegalArgumentException.class)
    public void refusesAnUnparsableRequirement() throws IOException {
        ModuleDependencies.fromManifest(manifest("Manifest-Version: 1.0\n"
                + "Bundle-SymbolicName: x\n"
                + "Bundle-Version: 1.0.0\n"
                + "Provide-Capability: com.jahia.modules.dependencies;moduleIdentifier=x,com.jahia.server.version;version:Version=\"8.2\"\n"
                + "Require-Capability: com.jahia.modules.dependencies;filter:=\"(moduleIdentifier=\"\n"
                + "\n"));
    }

    @Test
    public void refusesATypedAttributeThatIsNoNumber() throws IOException {
        // NumberFormatException is an IllegalArgumentException: the update then goes in unchecked
        Manifest manifest = manifest("Manifest-Version: 1.0\n"
                + "Bundle-SymbolicName: x\n"
                + "Bundle-Version: 1.0.0\n"
                + "Provide-Capability: com.jahia.modules.dependencies;moduleIdentifier=x;build:Long=abc,com.jahia.server.version;version:Version=\"8.2\"\n"
                + "\n");
        IllegalArgumentException expected = assertThrows("a typed attribute that is no number must make the manifest unreadable",
                IllegalArgumentException.class, () -> ModuleDependencies.fromManifest(manifest));
        assertTrue(expected.getMessage(), expected.getMessage().startsWith("Cannot read the module dependencies of x 1.0.0"));
    }

    @Test
    public void refusesAJahiaDependsThatJahiaCannotRead() throws IOException {
        for (String jahiaDepends : Arrays.asList("=", "a=[")) {
            Manifest manifest = manifest("Manifest-Version: 1.0\n"
                    + "Bundle-SymbolicName: x\n"
                    + "Bundle-Version: 1.0.0\n"
                    + "Jahia-Depends: " + jahiaDepends + "\n"
                    + "\n");
            IllegalArgumentException expected = assertThrows(jahiaDepends + " must not stop the other updates",
                    IllegalArgumentException.class, () -> ModuleDependencies.fromManifest(manifest));
            assertTrue(expected.getMessage(), expected.getMessage().startsWith("Cannot read the module dependencies of x 1.0.0"));
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T stub(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (!answers.containsKey(method.getName())) {
                throw new UnsupportedOperationException(method.getName());
            }
            Object answer = answers.get(method.getName());
            if (args != null && args.length == 1 && args[0] instanceof String && answer instanceof Map) {
                return ((Map<String, Object>) answer).getOrDefault(args[0], Collections.emptyList());
            }
            return answer;
        });
    }

    private static Bundle bundle(BundleRevision revision) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("adapt", revision);
        answers.put("getSymbolicName", "content-governance");
        answers.put("getVersion", Version.parseVersion("1.10.0"));
        return stub(Bundle.class, answers);
    }

    private static BundleRequirement requirement(Map<String, String> directives) {
        return stub(BundleRequirement.class, Collections.singletonMap("getDirectives", directives));
    }

    @Test
    public void readsTheResolvedDependenciesOfAnInstalledBundle() {
        Map<String, String> optional = new HashMap<>();
        optional.put("filter", "(moduleIdentifier=robots)");
        optional.put("resolution", "optional");
        BundleCapability capability = stub(BundleCapability.class,
                Collections.singletonMap("getAttributes", capability("content-governance", "1.10.0")));
        Map<String, Object> revisionAnswers = new HashMap<>();
        revisionAnswers.put("getDeclaredCapabilities",
                Collections.singletonMap(OSGI_CAPABILITY_MODULE_DEPENDENCIES, Collections.singletonList(capability)));
        revisionAnswers.put("getDeclaredRequirements", Collections.singletonMap(OSGI_CAPABILITY_MODULE_DEPENDENCIES, Arrays.asList(
                requirement(Collections.singletonMap("filter", "(&(moduleIdentifier=jcontent)(moduleVersion>=3.7.0))")),
                requirement(optional),
                requirement(Collections.emptyMap()))));

        ModuleDependencies dependencies = ModuleDependencies.fromBundle(bundle(stub(BundleRevision.class, revisionAnswers)));

        assertEquals("content-governance", dependencies.getSymbolicName());
        assertEquals("1.10.0", dependencies.getVersion());
        assertEquals(Collections.singletonList(capability("content-governance", "1.10.0")), dependencies.getCapabilities());
        assertEquals("a requirement without a filter is left out", 2, dependencies.getRequirements().size());
        assertTrue(dependencies.getRequirements().get(0).isSatisfiedBy(capability("jcontent", "3.9.1")));
        assertFalse(dependencies.getRequirements().get(0).isOptional());
        assertTrue(dependencies.getRequirements().get(1).isOptional());
    }

    @Test
    public void readsNoDependencyOfABundleWithoutRevision() {
        ModuleDependencies dependencies = ModuleDependencies.fromBundle(bundle(null));

        assertTrue(dependencies.getCapabilities().isEmpty());
        assertTrue(dependencies.getRequirements().isEmpty());
    }

    @Test
    public void namesAModuleWhateverTheVersionItAsks() throws IOException {
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest(DECLARED));

        assertTrue(dependencies.getRequirements().get(1).namesAnyModule(Collections.singleton("jcontent")));
        assertFalse(dependencies.getRequirements().get(1).namesAnyModule(Collections.singleton("jcontent-extra")));
        assertFalse(dependencies.getRequirements().get(1).namesAnyModule(Collections.singleton("content")));
    }

    @Test
    public void exposesCapabilitiesThatCannotBeChanged() throws IOException {
        ModuleDependencies dependencies = ModuleDependencies.fromManifest(manifest("Manifest-Version: 1.0\n"
                + "Bundle-SymbolicName: x\n"
                + "Bundle-Version: 1.0.0\n"
                + "\n"));
        Map<String, Object> capability = dependencies.getCapabilities().get(0);
        assertThrows("a capability must not change", UnsupportedOperationException.class,
                () -> capability.put("moduleIdentifier", "y"));
        assertEquals("x", dependencies.getCapabilities().get(0).get("moduleIdentifier"));
    }
}
