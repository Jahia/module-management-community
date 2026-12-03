package org.jahia.support.modulemanagement.dependencies;

import org.junit.Test;
import org.osgi.framework.Version;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Manifest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
}
