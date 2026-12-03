package org.jahia.support.modulemanagement.dependencies;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Decides which updates of a batch can start once the batch is applied. Jahia applies the batch with
 * {@code installOrUpgradeBundle}, which uninstalls the previous version of each updated module even
 * when the new version cannot start, so an update is skipped when, after the batch:
 * <ul>
 *     <li>no active module provides a dependency that its new version requires, or</li>
 *     <li>an active module that stays requires a dependency that only its previous version provided.</li>
 * </ul>
 * A skipped update keeps its module on its current version, which can in turn skip another update.
 */
public final class UpdatePreflight {

    private UpdatePreflight() {
        // utility class
    }

    /** The updates that can be applied, and the reason each other update is skipped. */
    public static final class Result {
        private final Set<String> accepted;
        private final Map<String, String> skipped;

        Result(Set<String> accepted, Map<String, String> skipped) {
            this.accepted = Collections.unmodifiableSet(accepted);
            this.skipped = Collections.unmodifiableMap(skipped);
        }

        /** The symbolic names of the modules whose update can be applied, sorted. */
        public Set<String> getAccepted() {
            return accepted;
        }

        /** The reason each skipped update is skipped, by symbolic name. */
        public Map<String, String> getSkipped() {
            return skipped;
        }
    }

    /**
     * @param targets the version each update would install, by symbolic name
     * @param active  the active modules before the batch, by symbolic name
     * @return the updates to apply and the updates to skip
     */
    public static Result check(Map<String, ModuleDependencies> targets, Map<String, ModuleDependencies> active) {
        Map<String, ModuleDependencies> sortedTargets = new TreeMap<>(targets);
        Map<String, ModuleDependencies> sortedActive = new TreeMap<>(active);
        Map<String, String> skipped = new LinkedHashMap<>();
        String reason;
        do {
            reason = null;
            Map<String, ModuleDependencies> after = stateAfter(sortedTargets, sortedActive, skipped);
            for (Map.Entry<String, ModuleDependencies> target : sortedTargets.entrySet()) {
                if (skipped.containsKey(target.getKey())) {
                    continue;
                }
                reason = unmetDependency(target.getValue(), after);
                if (reason == null) {
                    reason = brokenDependent(target.getKey(), target.getValue(), sortedTargets, sortedActive, skipped, after);
                }
                if (reason != null) {
                    skipped.put(target.getKey(), reason);
                    break;
                }
            }
        } while (reason != null);

        Set<String> accepted = new TreeSet<>(sortedTargets.keySet());
        accepted.removeAll(skipped.keySet());
        return new Result(accepted, skipped);
    }

    private static Map<String, ModuleDependencies> stateAfter(Map<String, ModuleDependencies> targets,
                                                              Map<String, ModuleDependencies> active,
                                                              Map<String, String> skipped) {
        Map<String, ModuleDependencies> after = new HashMap<>(active);
        targets.forEach((name, target) -> {
            if (!skipped.containsKey(name)) {
                after.put(name, target);
            }
        });
        return after;
    }

    private static String unmetDependency(ModuleDependencies target, Map<String, ModuleDependencies> after) {
        for (ModuleDependencies.Requirement requirement : target.getRequirements()) {
            if (!requirement.isOptional() && !isProvided(requirement, after.values())) {
                return String.format("%s %s requires %s, which no active module provides after the update",
                        target.getSymbolicName(), target.getVersion(), requirement);
            }
        }
        return null;
    }

    private static String brokenDependent(String name, ModuleDependencies target,
                                          Map<String, ModuleDependencies> targets,
                                          Map<String, ModuleDependencies> active,
                                          Map<String, String> skipped,
                                          Map<String, ModuleDependencies> after) {
        ModuleDependencies previous = active.get(name);
        if (previous == null) {
            return null;
        }
        for (ModuleDependencies dependent : active.values()) {
            String dependentName = dependent.getSymbolicName();
            boolean staysAsIs = !targets.containsKey(dependentName) || skipped.containsKey(dependentName);
            if (!staysAsIs) {
                continue;
            }
            for (ModuleDependencies.Requirement requirement : dependent.getRequirements()) {
                if (!requirement.isOptional()
                        && !isProvided(requirement, after.values())
                        && isProvided(requirement, Collections.singleton(previous))) {
                    return String.format("%s %s would break %s %s, which requires %s",
                            name, target.getVersion(), dependentName, dependent.getVersion(), requirement);
                }
            }
        }
        return null;
    }

    private static boolean isProvided(ModuleDependencies.Requirement requirement, Iterable<ModuleDependencies> modules) {
        for (ModuleDependencies module : modules) {
            for (Map<String, Object> capability : module.getCapabilities()) {
                if (requirement.isSatisfiedBy(capability)) {
                    return true;
                }
            }
        }
        return false;
    }
}
