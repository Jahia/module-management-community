package org.jahia.support.modulemanagement;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Result of an updateModules operation: the updates in the provisioning YAML script, the script,
 * which is null when no update goes in it, and the updates left out of the script because a
 * dependency would be unmet after the batch, with their reason.
 */
public class UpdateModulesResult {

    private final Set<String> modules;
    private final String yamlScript;
    private final Map<String, String> skipped;

    public UpdateModulesResult(Set<String> modules, String yamlScript) {
        this(modules, yamlScript, Collections.emptyMap());
    }

    public UpdateModulesResult(Set<String> modules, String yamlScript, Map<String, String> skipped) {
        this.modules = modules;
        this.yamlScript = yamlScript;
        this.skipped = skipped == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(skipped));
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
}
