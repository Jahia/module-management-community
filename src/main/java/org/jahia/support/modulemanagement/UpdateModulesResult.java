package org.jahia.support.modulemanagement;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Result of an updateModules operation, containing both the list of affected modules
 * and the generated provisioning YAML script (always populated, both in dry-run and live modes),
 * and the updates skipped because their module could not start after the update.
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
        this.skipped = skipped;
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
