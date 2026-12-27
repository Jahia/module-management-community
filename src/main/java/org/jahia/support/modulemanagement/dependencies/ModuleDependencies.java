package org.jahia.support.modulemanagement.dependencies;

import org.apache.commons.lang3.StringUtils;
import org.apache.felix.utils.manifest.Attribute;
import org.apache.felix.utils.manifest.Clause;
import org.apache.felix.utils.manifest.Parser;
import org.jahia.services.modulemanager.models.JahiaDepends;
import org.jahia.services.modulemanager.util.ModuleUtils;
import org.osgi.framework.Bundle;
import org.osgi.framework.Filter;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.Version;
import org.osgi.framework.wiring.BundleCapability;
import org.osgi.framework.wiring.BundleRequirement;
import org.osgi.framework.wiring.BundleRevision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.jahia.services.modulemanager.Constants.ATTR_NAME_BUNDLE_NAME;
import static org.jahia.services.modulemanager.Constants.ATTR_NAME_BUNDLE_SYMBOLIC_NAME;
import static org.jahia.services.modulemanager.Constants.ATTR_NAME_BUNDLE_VERSION;
import static org.jahia.services.modulemanager.Constants.ATTR_NAME_JAHIA_DEPENDS;
import static org.jahia.services.modulemanager.Constants.ATTR_NAME_PROVIDE_CAPABILITY;
import static org.jahia.services.modulemanager.Constants.ATTR_NAME_REQUIRE_CAPABILITY;
import static org.jahia.services.modulemanager.Constants.OSGI_CAPABILITY_MODULE_DEPENDENCIES;
import static org.jahia.services.modulemanager.Constants.OSGI_CAPABILITY_MODULE_DEPENDENCIES_KEY;
import static org.jahia.services.modulemanager.Constants.OSGI_CAPABILITY_MODULE_DEPENDENCIES_VERSION_KEY;

/**
 * The module identities a module provides and the module dependencies it requires, in the
 * {@code com.jahia.modules.dependencies} namespace that Jahia resolves {@code Jahia-Depends} with.
 */
public final class ModuleDependencies {

    private static final Logger logger = LoggerFactory.getLogger(ModuleDependencies.class);

    /** Jahia drops these entries of {@code Jahia-Depends} when it installs a module. */
    private static final Collection<String> DEPENDENCIES_JAHIA_REMOVES = Collections.singletonList("jaxrs-osgi-extender");

    private static final String FILTER_DIRECTIVE = "filter";
    private static final String RESOLUTION_DIRECTIVE = "resolution";
    private static final String RESOLUTION_OPTIONAL = "optional";

    private final String symbolicName;
    private final String version;
    private final List<Map<String, Object>> capabilities;
    private final List<Requirement> requirements;

    /** One required module dependency: an OSGi filter over the attributes of a capability. */
    public static final class Requirement {
        private final String filterText;
        private final Filter filter;
        private final boolean optional;

        Requirement(String filterText, boolean optional) throws InvalidSyntaxException {
            this.filterText = filterText;
            this.filter = FrameworkUtil.createFilter(filterText);
            this.optional = optional;
        }

        public boolean isOptional() {
            return optional;
        }

        public boolean isSatisfiedBy(Map<String, Object> capability) {
            return filter.matches(capability);
        }

        /** Whether the filter asks for one of these module identifiers, whatever version it asks for. */
        public boolean namesAnyModule(Set<String> moduleIdentifiers) {
            String normalized = filter.toString();
            for (String moduleIdentifier : moduleIdentifiers) {
                if (normalized.contains("(" + OSGI_CAPABILITY_MODULE_DEPENDENCIES_KEY + "=" + escape(moduleIdentifier) + ")")) {
                    return true;
                }
            }
            return false;
        }

        // the escaping of an RFC 1960 filter value, as the framework writes it back
        private static String escape(String value) {
            StringBuilder escaped = new StringBuilder(value.length());
            for (char c : value.toCharArray()) {
                if (c == '\\' || c == '*' || c == '(' || c == ')') {
                    escaped.append('\\');
                }
                escaped.append(c);
            }
            return escaped.toString();
        }

        @Override
        public String toString() {
            return filterText;
        }
    }

    ModuleDependencies(String symbolicName, String version, List<Map<String, Object>> capabilities, List<Requirement> requirements) {
        this.symbolicName = symbolicName;
        this.version = version;
        this.capabilities = Collections.unmodifiableList(capabilities);
        this.requirements = Collections.unmodifiableList(requirements);
    }

    /**
     * Reads the dependencies of a module JAR that is not installed yet, as Jahia will see them once
     * it installs the JAR: the declared capabilities and requirements, plus those Jahia derives from
     * the symbolic name, the {@code Bundle-Name} and {@code Jahia-Depends} when
     * {@code ModuleUtils.requiresTransformation} says so, which reads {@code Provide-Capability} and
     * {@code Fragment-Host} only.
     *
     * @throws IllegalArgumentException when a header cannot be parsed
     */
    public static ModuleDependencies fromManifest(Manifest manifest) {
        Attributes attributes = manifest.getMainAttributes();
        String symbolicName = StringUtils.substringBefore(StringUtils.defaultString(attributes.getValue(ATTR_NAME_BUNDLE_SYMBOLIC_NAME)), ";").trim();
        String version = StringUtils.defaultString(attributes.getValue(ATTR_NAME_BUNDLE_VERSION)).trim();
        List<Map<String, Object>> capabilities = new ArrayList<>();
        List<Requirement> requirements = new ArrayList<>();
        try {
            for (Clause clause : clauses(attributes.getValue(ATTR_NAME_PROVIDE_CAPABILITY))) {
                if (OSGI_CAPABILITY_MODULE_DEPENDENCIES.equals(clause.getName())) {
                    capabilities.add(typedAttributes(clause));
                }
            }
            for (Clause clause : clauses(attributes.getValue(ATTR_NAME_REQUIRE_CAPABILITY))) {
                if (OSGI_CAPABILITY_MODULE_DEPENDENCIES.equals(clause.getName())) {
                    String filter = clause.getDirective(FILTER_DIRECTIVE);
                    if (filter == null) {
                        throw new IllegalArgumentException("a requirement has no filter: " + clause);
                    }
                    requirements.add(new Requirement(filter, RESOLUTION_OPTIONAL.equals(clause.getDirective(RESOLUTION_DIRECTIVE))));
                }
            }
            if (ModuleUtils.requiresTransformation(attributes)) {
                addDerivedCapabilities(symbolicName, version, attributes.getValue(ATTR_NAME_BUNDLE_NAME), capabilities);
                addDerivedRequirements(attributes.getValue(ATTR_NAME_JAHIA_DEPENDS), requirements);
            }
        } catch (InvalidSyntaxException | RuntimeException e) {
            // The parsers of Jahia and Felix fail in their own ways, such as an ArrayIndexOutOfBoundsException on Jahia-Depends: =
            throw new IllegalArgumentException("Cannot read the module dependencies of " + symbolicName + " " + version
                    + ": " + e, e);
        }
        return new ModuleDependencies(symbolicName, version, capabilities, requirements);
    }

    /**
     * The module identities that a JAR which cannot be read provides at a version, with no requirement.
     *
     * @return the identities, or null when the version cannot be read as an OSGi version
     */
    static ModuleDependencies identities(String symbolicName, String version, Collection<String> moduleIdentifiers) {
        if (StringUtils.isBlank(version)) {
            return null;
        }
        List<Map<String, Object>> capabilities = new ArrayList<>();
        try {
            for (String moduleIdentifier : moduleIdentifiers) {
                capabilities.add(capability(moduleIdentifier, version));
            }
        } catch (IllegalArgumentException e) {
            logger.warn("Cannot read the version {} that the update of {} installs, so a requirement of {} counts as met: {}",
                    version, symbolicName, symbolicName, e.getMessage());
            return null;
        }
        return new ModuleDependencies(symbolicName, version, capabilities, Collections.emptyList());
    }

    /** Reads the dependencies of an installed bundle from its revision, as the framework resolved it. */
    public static ModuleDependencies fromBundle(Bundle bundle) {
        List<Map<String, Object>> capabilities = new ArrayList<>();
        List<Requirement> requirements = new ArrayList<>();
        BundleRevision revision = bundle.adapt(BundleRevision.class);
        if (revision != null) {
            for (BundleCapability capability : revision.getDeclaredCapabilities(OSGI_CAPABILITY_MODULE_DEPENDENCIES)) {
                capabilities.add(capability.getAttributes());
            }
            for (BundleRequirement requirement : revision.getDeclaredRequirements(OSGI_CAPABILITY_MODULE_DEPENDENCIES)) {
                String filter = requirement.getDirectives().get(FILTER_DIRECTIVE);
                if (filter == null) {
                    continue;
                }
                try {
                    requirements.add(new Requirement(filter,
                            RESOLUTION_OPTIONAL.equals(requirement.getDirectives().get(RESOLUTION_DIRECTIVE))));
                } catch (InvalidSyntaxException e) {
                    // the framework resolved this bundle, so its filter parsed there: never reached
                    throw new IllegalStateException(e);
                }
            }
        }
        return new ModuleDependencies(bundle.getSymbolicName(), bundle.getVersion().toString(), capabilities, requirements);
    }

    private static Clause[] clauses(String header) {
        return StringUtils.isBlank(header) ? new Clause[0] : Parser.parseHeader(header);
    }

    // a typed attribute reads name:Type=value; a module dependency uses String and Version only
    private static Map<String, Object> typedAttributes(Clause clause) {
        Map<String, Object> typed = new LinkedHashMap<>();
        for (Attribute attribute : clause.getAttributes()) {
            String name = StringUtils.substringBefore(attribute.getName(), ":").trim();
            String type = StringUtils.substringAfter(attribute.getName(), ":").trim();
            switch (type) {
                case "Version":
                    typed.put(name, Version.parseVersion(attribute.getValue()));
                    break;
                case "Long":
                    typed.put(name, Long.valueOf(attribute.getValue().trim()));
                    break;
                case "Double":
                    typed.put(name, Double.valueOf(attribute.getValue().trim()));
                    break;
                default:
                    typed.put(name, attribute.getValue());
            }
        }
        return Collections.unmodifiableMap(typed);
    }

    private static void addDerivedCapabilities(String symbolicName, String version, String bundleName, List<Map<String, Object>> capabilities) {
        capabilities.add(capability(symbolicName, version));
        if (StringUtils.isNotEmpty(bundleName)) {
            capabilities.add(capability(bundleName, version));
        }
    }

    private static Map<String, Object> capability(String moduleIdentifier, String version) {
        Map<String, Object> capability = new HashMap<>();
        capability.put(OSGI_CAPABILITY_MODULE_DEPENDENCIES_KEY, moduleIdentifier);
        if (StringUtils.isNotEmpty(version)) {
            capability.put(OSGI_CAPABILITY_MODULE_DEPENDENCIES_VERSION_KEY, Version.parseVersion(JahiaDepends.toOsgiVersion(version)));
        }
        return Collections.unmodifiableMap(capability);
    }

    private static void addDerivedRequirements(String jahiaDepends, List<Requirement> requirements) throws InvalidSyntaxException {
        if (StringUtils.isBlank(jahiaDepends)) {
            return;
        }
        for (String dependency : ModuleUtils.toDependsArray(jahiaDepends)) {
            JahiaDepends depends = JahiaDepends.parse(dependency.trim());
            if (depends.getModuleName().isEmpty() || DEPENDENCIES_JAHIA_REMOVES.contains(depends.getModuleName())) {
                continue;
            }
            requirements.add(new Requirement(depends.toFilterString(), depends.isOptional()));
        }
    }

    public String getSymbolicName() {
        return symbolicName;
    }

    public String getVersion() {
        return version;
    }

    public List<Map<String, Object>> getCapabilities() {
        return capabilities;
    }

    public List<Requirement> getRequirements() {
        return requirements;
    }
}
