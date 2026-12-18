package org.jahia.support.modulemanagement;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Result of an updateModules operation: the updates in the provisioning YAML script, the script,
 * which is null when no update goes in it, and the updates left out of the script because a
 * dependency would be unmet after the batch, and the updates in the script whose dependencies could
 * not be checked, each with its reason, and the warning of a dry run above the update limit.
 */
public class UpdateModulesResult {

    private final Set<String> modules;
    private final String yamlScript;
    private final Map<String, String> skipped;
    private final Map<String, String> unchecked;
    private final String limitWarning;

    public UpdateModulesResult(Set<String> modules, String yamlScript) {
        this(modules, yamlScript, Collections.emptyMap());
    }

    public UpdateModulesResult(Set<String> modules, String yamlScript, Map<String, String> skipped) {
        this(modules, yamlScript, skipped, Collections.emptyMap());
    }

    public UpdateModulesResult(Set<String> modules, String yamlScript, Map<String, String> skipped, Map<String, String> unchecked) {
        this(modules, yamlScript, skipped, unchecked, null);
    }

    public UpdateModulesResult(Set<String> modules, String yamlScript, Map<String, String> skipped, Map<String, String> unchecked, String limitWarning) {
        this.modules = modules;
        this.yamlScript = yamlScript;
        this.skipped = copy(skipped);
        this.unchecked = copy(unchecked);
        this.limitWarning = limitWarning;
    }

    private static Map<String, String> copy(Map<String, String> reasons) {
        return reasons == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(reasons));
    }

    public Set<String> getModules() {
        return modules;
    }

    public String getYamlScript() {
        return yamlScript;
    }

    /** The reason each skipped update is skipped, by update key. */
    public Map<String, String> getSkipped() {
        return skipped;
    }

    /** The reason the dependencies of each update in the script were not all checked, by update key. */
    public Map<String, String> getUnchecked() {
        return unchecked;
    }

    /** Set when a dry run found more modules to update than the limit: the real run would be refused. */
    public String getLimitWarning() {
        return limitWarning;
    }
}
